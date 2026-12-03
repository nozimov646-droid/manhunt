package com.speedrun.manhunt;

import net.minecraft.util.Identifier;

/** Канал сервер -> спидраннер: точка, на которую сейчас показывает компас ближайшего охотника (3 int). */
public class CompassPayload {
    public static final Identifier CHANNEL = new Identifier("manhunt_speedrunner", "hunter_compass");
}
