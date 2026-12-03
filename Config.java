package com.speedrun.manhunt;

import java.util.LinkedHashMap;
import java.util.Map;

/** Все настройки. Менять в игре: /manhunt config <ключ> <значение> */
public class Config {
    public static final Map<String, Integer> VALUES = new LinkedHashMap<>();

    static {
        VALUES.put("countdown", 10);       // сек: общий отсчёт, все заморожены
        VALUES.put("hunterRelease", 30);   // сек: через сколько после старта бегуна освобождаются охотники
        VALUES.put("compassDelay", 30);    // сек: через сколько после освобождения охотников работает компас
        VALUES.put("skewUses", 2);         // сколько раз спидраннер может сбить компас
        VALUES.put("jamUses", 2);          // сколько раз может отключить компас
        VALUES.put("skewDuration", 60);    // сек: длительность сбива
        VALUES.put("jamDuration", 60);     // сек: длительность отключения
        VALUES.put("skewMaxAngle", 35);
        VALUES.put("locator", 1);          // 1 = охотники видят друг друга на полоске опыта, 0 = выкл
        VALUES.put("hudAlways", 0);        // 1 = спидраннер всегда видит компас охотника, 0 = только при «Сбить курс»    // градусы: макс. отклонение (мин. = половина)
    }

    public static int get(String key) {
        return VALUES.get(key);
    }
}
