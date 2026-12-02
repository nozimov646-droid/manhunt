package com.speedrun.manhunt;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;

public class ManhuntMod implements ModInitializer {

    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(Game::tick);
        UseItemCallback.EVENT.register(Game::onUse);
        UseBlockCallback.EVENT.register((p, w, h, hit) -> Game.isFrozen(p) ? ActionResult.FAIL : ActionResult.PASS);
        AttackBlockCallback.EVENT.register((p, w, h, pos, dir) -> Game.isFrozen(p) ? ActionResult.FAIL : ActionResult.PASS);
        AttackEntityCallback.EVENT.register((p, w, h, e, hit) -> Game.isFrozen(p) ? ActionResult.FAIL : ActionResult.PASS);
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity.getServer() != null) Game.onDeath(entity.getServer(), entity);
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldP, newP, alive) -> Game.onRespawn(newP));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            LiteralArgumentBuilder<ServerCommandSource> root = CommandManager.literal("manhunt");

            root.then(CommandManager.literal("runner").requires(s -> s.hasPermissionLevel(2))
                    .then(CommandManager.argument("player", EntityArgumentType.player()).executes(ctx -> {
                        ServerPlayerEntity p = EntityArgumentType.getPlayer(ctx, "player");
                        Game.runner = p.getUuid();
                        Game.hunters.remove(p.getUuid());
                        ctx.getSource().sendFeedback(() -> Text.literal("Спидраннер: " + p.getName().getString()), true);
                        return 1;
                    })));

            root.then(CommandManager.literal("hunter").requires(s -> s.hasPermissionLevel(2))
                    .then(CommandManager.argument("player", EntityArgumentType.player()).executes(ctx -> {
                        ServerPlayerEntity p = EntityArgumentType.getPlayer(ctx, "player");
                        if (p.getUuid().equals(Game.runner)) Game.runner = null;
                        Game.hunters.add(p.getUuid());
                        ctx.getSource().sendFeedback(() -> Text.literal("Охотник добавлен: " + p.getName().getString()), true);
                        return 1;
                    })));

            root.then(CommandManager.literal("clear").requires(s -> s.hasPermissionLevel(2)).executes(ctx -> {
                Game.runner = null;
                Game.hunters.clear();
                ctx.getSource().sendFeedback(() -> Text.literal("Роли сброшены"), true);
                return 1;
            }));

            root.then(CommandManager.literal("start").requires(s -> s.hasPermissionLevel(2)).executes(ctx -> {
                String err = Game.start(ctx.getSource().getServer());
                if (err != null) ctx.getSource().sendError(Text.literal(err));
                return err == null ? 1 : 0;
            }));

            root.then(CommandManager.literal("stop").requires(s -> s.hasPermissionLevel(2)).executes(ctx -> {
                if (!Game.running) {
                    ctx.getSource().sendError(Text.literal("Игра не идёт"));
                    return 0;
                }
                Game.end(ctx.getSource().getServer(), Text.literal("Игра остановлена"));
                return 1;
            }));

            // способности спидраннера
            root.then(CommandManager.literal("skew").executes(ctx -> {
                String err = Game.useSkew(ctx.getSource().getPlayerOrThrow());
                if (err != null) ctx.getSource().sendError(Text.literal(err));
                return err == null ? 1 : 0;
            }));
            root.then(CommandManager.literal("jam").executes(ctx -> {
                String err = Game.useJam(ctx.getSource().getPlayerOrThrow());
                if (err != null) ctx.getSource().sendError(Text.literal(err));
                return err == null ? 1 : 0;
            }));

            // настройки: /manhunt config <ключ> [значение]
            LiteralArgumentBuilder<ServerCommandSource> cfg = CommandManager.literal("config")
                    .requires(s -> s.hasPermissionLevel(2));
            for (String key : Config.VALUES.keySet()) {
                cfg.then(CommandManager.literal(key)
                        .executes(ctx -> {
                            ctx.getSource().sendFeedback(() -> Text.literal(key + " = " + Config.get(key)), false);
                            return 1;
                        })
                        .then(CommandManager.argument("value", IntegerArgumentType.integer(0, 3600)).executes(ctx -> {
                            int v = IntegerArgumentType.getInteger(ctx, "value");
                            Config.VALUES.put(key, v);
                            ctx.getSource().sendFeedback(() -> Text.literal(key + " = " + v), true);
                            return 1;
                        })));
            }
            root.then(cfg);

            dispatcher.register(root);
        });
    }
}
