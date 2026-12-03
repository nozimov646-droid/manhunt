package com.speedrun.manhunt;

import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public class ModItems {
    public static final String ID = "manhunt_speedrunner";

    public static final Item SKEW = register("skew_item", new PerkItem(new Item.Settings().maxCount(16), false));
    public static final Item JAM = register("jam_item", new PerkItem(new Item.Settings().maxCount(16), true));

    private static Item register(String name, Item item) {
        return Registry.register(Registries.ITEM, new Identifier(ID, name), item);
    }

    public static void init() {
        // загрузка класса регистрирует предметы
    }
}
