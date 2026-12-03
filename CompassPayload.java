package com.speedrun.manhunt;

import net.minecraft.util.Identifier;

/** Сетевые каналы сервер -> клиент. */
public class CompassPayload {
    /** Компас охотника для спидраннера: 3 int (x, y, z). */
    public static final Identifier CHANNEL = new Identifier("manhunt_speedrunner", "hunter_compass");
    /** Локатор: охотники видят друг друга. int n, затем n раз: имя, int цвет, double x, y, z. */
    public static final Identifier LOCATOR = new Identifier("manhunt_speedrunner", "locator");
}
