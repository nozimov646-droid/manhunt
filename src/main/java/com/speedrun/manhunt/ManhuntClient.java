package com.speedrun.manhunt;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** Рисует сверху экрана компас, показывающий, где охотники «видят» спидраннера. */
public class ManhuntClient implements ClientModInitializer {
    private static volatile BlockPos target = null;
    private static volatile long lastReceived = 0;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(CompassPayload.CHANNEL, (client, handler, buf, sender) -> {
            int x = buf.readInt(), y = buf.readInt(), z = buf.readInt();
            target = new BlockPos(x, y, z);
            lastReceived = System.currentTimeMillis();
        });
        HudRenderCallback.EVENT.register(ManhuntClient::render);
    }

    private static void render(DrawContext ctx, float tickDelta) {
        BlockPos t = target;
        // сервер шлёт данные каждые 0.25 сек; если они перестали приходить, прячем компас
        if (t == null || System.currentTimeMillis() - lastReceived > 1000) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) return;

        ItemStack compass = new ItemStack(Items.COMPASS);
        Game.setTracker(compass, mc.world.getRegistryKey(), t);

        int cx = ctx.getScaledWindowWidth() / 2;
        ctx.getMatrices().push();
        ctx.getMatrices().translate(cx, 6, 0);
        ctx.getMatrices().scale(2.0f, 2.0f, 1.0f);
        ctx.drawItem(compass, -8, 0);
        ctx.getMatrices().pop();

        double dist = Math.sqrt(mc.player.squaredDistanceTo(t.getX() + 0.5, t.getY() + 0.5, t.getZ() + 0.5));
        ctx.drawCenteredTextWithShadow(mc.textRenderer,
                Text.literal("Охотники думают, что ты здесь (" + (int) dist + " м)"), cx, 42, 0xFFFF5555);
    }
}
