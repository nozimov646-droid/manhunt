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
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Клиентская часть: компас охотника у спидраннера и локатор охотников на полоске опыта. */
public class ManhuntClient implements ClientModInitializer {
    // ---- компас охотника (для спидраннера)
    private static volatile BlockPos target = null;
    private static volatile long lastReceived = 0;

    // ---- локатор (для охотников)
    record Mark(String name, int color, double x, double y, double z) {}
    private static volatile List<Mark> marks = List.of();
    private static volatile long marksTime = 0;
    private static final int[] PALETTE = {
            0xFF5555, 0x55FF55, 0x5599FF, 0xFFFF55, 0xFF55FF, 0x55FFFF, 0xFFAA00, 0xFFFFFF
    };

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(CompassPayload.CHANNEL, (client, handler, buf, sender) -> {
            int x = buf.readInt(), y = buf.readInt(), z = buf.readInt();
            target = new BlockPos(x, y, z);
            lastReceived = System.currentTimeMillis();
        });
        ClientPlayNetworking.registerGlobalReceiver(CompassPayload.LOCATOR, (client, handler, buf, sender) -> {
            int n = buf.readInt();
            List<Mark> list = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                String name = buf.readString();
                int ci = buf.readInt();
                double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
                list.add(new Mark(name, PALETTE[Math.floorMod(ci, PALETTE.length)], x, y, z));
            }
            marks = list;
            marksTime = System.currentTimeMillis();
        });
        HudRenderCallback.EVENT.register((ctx, tickDelta) -> {
            renderCompass(ctx);
            renderLocator(ctx);
        });
    }

    // ------------------------------------------------------------------ компас спидраннера
    private static void renderCompass(DrawContext ctx) {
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

    // ------------------------------------------------------------------ локатор охотников
    private static double dist(Mark m, MinecraftClient mc) {
        return Math.sqrt(mc.player.squaredDistanceTo(m.x(), m.y(), m.z()));
    }

    private static void renderLocator(DrawContext ctx) {
        List<Mark> list = marks;
        if (list.isEmpty() || System.currentTimeMillis() - marksTime > 1000) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) return;

        int cx = ctx.getScaledWindowWidth() / 2;
        int barY = ctx.getScaledWindowHeight() - 32 + 3; // верх полоски опыта (высота 5)
        int midY = barY + 2;

        List<Mark> sorted = new ArrayList<>(list);
        sorted.sort(Comparator.comparingDouble((Mark m) -> -dist(m, mc))); // дальние рисуем первыми

        for (Mark m : sorted) {
            double dx = m.x() - mc.player.getX();
            double dz = m.z() - mc.player.getZ();
            double dy = m.y() - mc.player.getY();
            double d = dist(m, mc);

            // угол до цели относительно взгляда: отрицательный = слева, положительный = справа
            float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float rel = MathHelper.wrapDegrees(targetYaw - mc.player.getYaw());

            // размер: ближе = крупнее (7 px), дальше = мельче (3 px)
            int size = (int) Math.max(3, Math.min(7, 7 - d / 25.0)) | 1;
            int half = size / 2;

            boolean inView = Math.abs(rel) <= 60f;
            int px = (int) (MathHelper.clamp(rel / 60f, -1f, 1f) * (91 - half - 1));
            int x0 = cx + px - half;
            int y0 = midY - half;

            int alpha = inView ? 0xFF000000 : 0x99000000; // за пределами обзора — полупрозрачный у края
            ctx.fill(x0 - 1, y0 - 1, x0 + size + 1, y0 + size + 1, alpha);
            ctx.fill(x0, y0, x0 + size, y0 + size, (alpha & 0xFF000000) | m.color());

            // метка высоты: цель выше/ниже
            if (dy > 5) ctx.fill(cx + px - 1, y0 - 4, cx + px + 2, y0 - 3, 0xFFFFFFFF);
            if (dy < -5) ctx.fill(cx + px - 1, y0 + size + 3, cx + px + 2, y0 + size + 4, 0xFFFFFFFF);

            // подпись, когда смотришь почти точно на напарника
            if (Math.abs(rel) < 8f) {
                ctx.drawCenteredTextWithShadow(mc.textRenderer,
                        Text.literal(m.name() + " (" + (int) d + " м)"), cx + px, barY - 20, 0xFF000000 | m.color());
            }
        }
    }
}
