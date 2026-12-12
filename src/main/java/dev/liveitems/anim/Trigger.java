package dev.liveitems.anim;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/** Things an item model can react to. Later constants interrupt earlier ones. */
public enum Trigger {
    IDLE,
    EQUIP,
    SWING,
    USE,
    HURT,
    TOTEM_POP;

    public static Trigger byName(String name) {
        for (Trigger t : values()) if (t.name().toLowerCase(Locale.ROOT).equals(name)) return t;
        return null;
    }

    public static String names() {
        return Arrays.stream(values()).map(t -> t.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(", "));
    }
}
