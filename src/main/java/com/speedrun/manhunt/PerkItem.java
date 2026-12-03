package com.speedrun.manhunt;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

/** ПКМ с предметом активирует способность спидраннера и тратит 1 штуку. */
public class PerkItem extends Item {
    private final boolean jam;

    public PerkItem(Settings settings, boolean jam) {
        super(settings);
        this.jam = jam;
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        ItemStack stack = player.getStackInHand(hand);
        if (world.isClient || !(player instanceof ServerPlayerEntity sp)) return TypedActionResult.pass(stack);

        String err = jam ? Game.useJam(sp) : Game.useSkew(sp);
        if (err != null) {
            sp.sendMessage(Text.literal(err).formatted(Formatting.RED), true);
            return TypedActionResult.fail(stack);
        }
        stack.decrement(1);
        return TypedActionResult.success(stack);
    }
}
