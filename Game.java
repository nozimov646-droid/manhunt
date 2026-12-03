package com.speedrun.manhunt;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;

public class Game {
    public static boolean running = false;
    public static UUID runner;
    public static final Set<UUID> hunters = new LinkedHashSet<>();

    static final Map<UUID, Vec3d> frozen = new HashMap<>();
    static final Map<RegistryKey<World>, BlockPos> runnerPos = new HashMap<>();
    // куда сейчас показывает компас каждого охотника (последний ПКМ)
    record Target(RegistryKey<World> dim, BlockPos pos) {}
    static final Map<UUID, Target> hunterTarget = new HashMap<>();
    // несуществующее измерение -> компас крутится
    static final RegistryKey<World> JAMMED_DIM = RegistryKey.of(RegistryKeys.WORLD, new Identifier("manhunt", "void"));

    static int tick;
    static int runnerReleaseAt, hunterReleaseAt, compassAt;
    static int skewUntil, jamUntil;
    static double skewAngle;

    public static boolean isFrozen(PlayerEntity p) {
        return !p.getWorld().isClient && frozen.containsKey(p.getUuid());
    }

    // ---------------------------------------------------------------- старт / конец

    /** @return текст ошибки или null, если всё ок */
    public static String start(MinecraftServer s) {
        if (running) return "Игра уже идёт";
        if (runner == null) return "Не назначен спидраннер: /manhunt runner <игрок>";
        ServerPlayerEntity r = s.getPlayerManager().getPlayer(runner);
        if (r == null) return "Спидраннер не в сети";
        List<ServerPlayerEntity> hs = onlineHunters(s);
        if (hs.isEmpty()) return "Нет охотников в сети: /manhunt hunter <игрок>";

        tick = 0;
        runnerReleaseAt = Config.get("countdown") * 20;
        hunterReleaseAt = runnerReleaseAt + Config.get("hunterRelease") * 20;
        compassAt = hunterReleaseAt + Config.get("compassDelay") * 20;
        skewUntil = 0;
        jamUntil = 0;
        frozen.clear();
        runnerPos.clear();
        hunterTarget.clear();
        runnerPos.put(r.getWorld().getRegistryKey(), r.getBlockPos());

        frozen.put(r.getUuid(), r.getPos());
        for (ServerPlayerEntity h : hs) {
            frozen.put(h.getUuid(), h.getPos());
            h.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, hunterReleaseAt + 20, 0, false, false, false));
            giveCompass(h);
        }
        giveRunnerItems(r);
        running = true;
        s.getPlayerManager().broadcast(Text.literal("Охота началась! Отсчёт: " + Config.get("countdown") + " сек.")
                .formatted(Formatting.GOLD), false);
        return null;
    }

    public static void end(MinecraftServer s, Text msg) {
        running = false;
        for (ServerPlayerEntity p : participants(s)) {
            p.removeStatusEffect(StatusEffects.BLINDNESS);
        }
        frozen.clear();
        hunterTarget.clear();
        s.getPlayerManager().broadcast(msg, false);
    }

    public static void onDeath(MinecraftServer s, LivingEntity e) {
        if (!running) return;
        if (e.getUuid().equals(runner)) {
            end(s, Text.literal("Спидраннер погиб — охотники победили!").formatted(Formatting.RED));
        } else if (e instanceof EnderDragonEntity) {
            end(s, Text.literal("Дракон убит — спидраннер победил!").formatted(Formatting.GREEN));
        }
    }

    public static void onRespawn(ServerPlayerEntity p) {
        if (running && hunters.contains(p.getUuid())) giveCompass(p);
    }

    // ---------------------------------------------------------------- тик

    public static void tick(MinecraftServer s) {
        if (!running) return;
        var pm = s.getPlayerManager();

        ServerPlayerEntity r = pm.getPlayer(runner);
        if (r != null) runnerPos.put(r.getWorld().getRegistryKey(), r.getBlockPos());

        // удерживаем замороженных на месте
        for (Map.Entry<UUID, Vec3d> e : frozen.entrySet()) {
            ServerPlayerEntity p = pm.getPlayer(e.getKey());
            if (p == null) continue;
            Vec3d f = e.getValue();
            double dx = p.getX() - f.x, dz = p.getZ() - f.z;
            if (dx * dx + dz * dz > 0.01 || p.getY() > f.y + 0.01) {
                p.networkHandler.requestTeleport(f.x, f.y, f.z, p.getYaw(), p.getPitch());
            }
        }

        // общий отсчёт
        if (tick < runnerReleaseAt && tick % 20 == 0) {
            String sec = String.valueOf((runnerReleaseAt - tick) / 20);
            for (ServerPlayerEntity p : participants(s)) title(p, Text.literal(sec).formatted(Formatting.YELLOW), null);
        }
        // старт спидраннера
        if (tick == runnerReleaseAt) {
            frozen.remove(runner);
            if (r != null) title(r, Text.literal("БЕГИ!").formatted(Formatting.GREEN),
                    Text.literal("Охотники выйдут через " + Config.get("hunterRelease") + " сек."));
            for (ServerPlayerEntity h : onlineHunters(s)) title(h, Text.literal("Ожидание...").formatted(Formatting.GRAY),
                    Text.literal("Спидраннер убегает"));
        }
        // ожидание охотников
        if (tick > runnerReleaseAt && tick < hunterReleaseAt && tick % 20 == 0) {
            int left = (hunterReleaseAt - tick) / 20;
            for (ServerPlayerEntity h : onlineHunters(s))
                h.sendMessage(Text.literal("Ожидание: " + left + " сек.").formatted(Formatting.GRAY), true);
        }
        // освобождение охотников
        if (tick == hunterReleaseAt) {
            for (ServerPlayerEntity h : onlineHunters(s)) {
                frozen.remove(h.getUuid());
                h.removeStatusEffect(StatusEffects.BLINDNESS);
                title(h, Text.literal("ВПЕРЁД!").formatted(Formatting.RED),
                        Text.literal("Компас заработает через " + Config.get("compassDelay") + " сек."));
            }
        }
        // активация компасов
        if (tick == compassAt) {
            s.getPlayerManager().broadcast(Text.literal("Компасы охотников активны!").formatted(Formatting.GOLD), false);
        }
        // HUD спидраннера: компас охотника (куда он сейчас показывает)
        if (r != null && tick >= runnerReleaseAt && tick % 5 == 0
                && (tick < skewUntil || Config.get("hudAlways") == 1)) {
            Target best = null;
            double bestDist = Double.MAX_VALUE;
            for (ServerPlayerEntity h : onlineHunters(s)) {
                Target t = hunterTarget.get(h.getUuid());
                if (t == null || !t.dim().equals(r.getWorld().getRegistryKey())) continue;
                if (!h.getWorld().getRegistryKey().equals(r.getWorld().getRegistryKey())) continue;
                double d = h.squaredDistanceTo(r);
                if (d < bestDist) {
                    bestDist = d;
                    best = t;
                }
            }
            if (best != null) {
                PacketByteBuf buf = PacketByteBufs.create();
                buf.writeInt(best.pos().getX());
                buf.writeInt(best.pos().getY());
                buf.writeInt(best.pos().getZ());
                ServerPlayNetworking.send(r, CompassPayload.CHANNEL, buf);
            }
        }
        // локатор: охотники видят друг друга на полоске опыта
        if (tick >= hunterReleaseAt && tick % 4 == 0 && Config.get("locator") == 1) {
            List<ServerPlayerEntity> hs = onlineHunters(s);
            if (hs.size() > 1) {
                List<UUID> order = new ArrayList<>(hunters);
                for (ServerPlayerEntity to : hs) {
                    List<ServerPlayerEntity> others = new ArrayList<>();
                    for (ServerPlayerEntity o : hs) {
                        if (o != to && o.getWorld().getRegistryKey().equals(to.getWorld().getRegistryKey())) others.add(o);
                    }
                    if (others.isEmpty()) continue;
                    PacketByteBuf lb = PacketByteBufs.create();
                    lb.writeInt(others.size());
                    for (ServerPlayerEntity o : others) {
                        lb.writeString(o.getName().getString());
                        lb.writeInt(Math.max(0, order.indexOf(o.getUuid())) % 8);
                        lb.writeDouble(o.getX());
                        lb.writeDouble(o.getY());
                        lb.writeDouble(o.getZ());
                    }
                    ServerPlayNetworking.send(to, CompassPayload.LOCATOR, lb);
                }
            }
        }
        tick++;
    }

    // ---------------------------------------------------------------- компас

    public static TypedActionResult<ItemStack> onUse(PlayerEntity p, World w, Hand h) {
        ItemStack st = p.getStackInHand(h);
        if (w.isClient || !(p instanceof ServerPlayerEntity sp) || !running) return TypedActionResult.pass(st);
        if (frozen.containsKey(sp.getUuid())) return TypedActionResult.fail(st);
        if (!hunters.contains(sp.getUuid()) || !st.isOf(Items.COMPASS)) return TypedActionResult.pass(st);

        if (tick < compassAt) {
            sp.sendMessage(Text.literal("Компас ещё не активен: " + ((compassAt - tick) / 20 + 1) + " сек.")
                    .formatted(Formatting.RED), true);
            return TypedActionResult.fail(st);
        }
        if (tick < jamUntil) {
            sp.sendMessage(Text.literal("Компас не отвечает...").formatted(Formatting.RED), true);
            return TypedActionResult.fail(st);
        }
        BlockPos target = runnerPos.get(w.getRegistryKey());
        if (target == null) {
            sp.sendMessage(Text.literal("В этом измерении следов спидраннера нет").formatted(Formatting.RED), true);
            return TypedActionResult.fail(st);
        }

        if (tick < skewUntil) {
            // поворачиваем вектор «охотник -> цель» на небольшой угол
            double dx = target.getX() - sp.getX(), dz = target.getZ() - sp.getZ();
            double cos = Math.cos(skewAngle), sin = Math.sin(skewAngle);
            double rx = dx * cos - dz * sin, rz = dx * sin + dz * cos;
            target = new BlockPos((int) Math.round(sp.getX() + rx), target.getY(), (int) Math.round(sp.getZ() + rz));
        }
        setTracker(st, w.getRegistryKey(), target);
        hunterTarget.put(sp.getUuid(), new Target(w.getRegistryKey(), target));
        sp.sendMessage(Text.literal("Компас обновлён").formatted(Formatting.GREEN), true);
        return TypedActionResult.success(st);
    }

    static void setTracker(ItemStack st, RegistryKey<World> dim, BlockPos pos) {
        NbtCompound nbt = st.getOrCreateNbt();
        nbt.put("LodestonePos", NbtHelper.fromBlockPos(pos));
        nbt.putString("LodestoneDimension", dim.getValue().toString());
        nbt.putBoolean("LodestoneTracked", false);
    }

    static void giveCompass(ServerPlayerEntity p) {
        ItemStack c = new ItemStack(Items.COMPASS);
        c.setCustomName(Text.literal("Трекер").formatted(Formatting.RED));
        setTracker(c, JAMMED_DIM, BlockPos.ORIGIN);
        p.giveItemStack(c);
    }

    // ---------------------------------------------------------------- способности спидраннера (предметы)

    static void giveRunnerItems(ServerPlayerEntity r) {
        int a = Config.get("skewUses"), b = Config.get("jamUses");
        if (a > 0) r.giveItemStack(new ItemStack(ModItems.SKEW, a));
        if (b > 0) r.giveItemStack(new ItemStack(ModItems.JAM, b));
    }

    private static String perkCheck(ServerPlayerEntity p) {
        if (!running) return "Игра не идёт";
        if (!p.getUuid().equals(runner)) return "Это доступно только спидраннеру";
        if (tick < runnerReleaseAt) return "Дождись конца отсчёта";
        return null;
    }

    /** @return текст ошибки или null (тогда предмет тратится) */
    public static String useSkew(ServerPlayerEntity p) {
        String err = perkCheck(p);
        if (err != null) return err;
        if (tick < skewUntil) return "«Сбить курс» уже активно";
        skewUntil = tick + Config.get("skewDuration") * 20;
        double max = Config.get("skewMaxAngle");
        double a = max / 2 + Math.random() * (max / 2);
        skewAngle = Math.toRadians(Math.random() < 0.5 ? a : -a);
        p.sendMessage(Text.literal("Компасы охотников врут " + Config.get("skewDuration") + " сек.")
                .formatted(Formatting.AQUA), true);
        return null;
    }

    public static String useJam(ServerPlayerEntity p) {
        String err = perkCheck(p);
        if (err != null) return err;
        if (tick < jamUntil) return "Компасы уже отключены";
        jamUntil = tick + Config.get("jamDuration") * 20;
        hunterTarget.clear();
        for (ServerPlayerEntity h : onlineHunters(p.getServer())) {
            for (int i = 0; i < h.getInventory().size(); i++) {
                ItemStack st = h.getInventory().getStack(i);
                if (st.isOf(Items.COMPASS)) setTracker(st, JAMMED_DIM, BlockPos.ORIGIN);
            }
            h.sendMessage(Text.literal("Компас потерял сигнал!").formatted(Formatting.RED), true);
        }
        p.sendMessage(Text.literal("Компасы отключены на " + Config.get("jamDuration") + " сек.")
                .formatted(Formatting.AQUA), true);
        return null;
    }

    // ---------------------------------------------------------------- утилиты

    private static void title(ServerPlayerEntity p, Text main, Text sub) {
        p.networkHandler.sendPacket(new TitleFadeS2CPacket(0, 25, 5));
        if (sub != null) p.networkHandler.sendPacket(new net.minecraft.network.packet.s2c.play.SubtitleS2CPacket(sub));
        p.networkHandler.sendPacket(new TitleS2CPacket(main));
    }

    static List<ServerPlayerEntity> onlineHunters(MinecraftServer s) {
        List<ServerPlayerEntity> l = new ArrayList<>();
        for (UUID id : hunters) {
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(id);
            if (p != null) l.add(p);
        }
        return l;
    }

    static List<ServerPlayerEntity> participants(MinecraftServer s) {
        List<ServerPlayerEntity> l = onlineHunters(s);
        if (runner != null) {
            ServerPlayerEntity r = s.getPlayerManager().getPlayer(runner);
            if (r != null) l.add(r);
        }
        return l;
    }
}
