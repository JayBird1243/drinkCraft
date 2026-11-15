package com.drinkcraft;

import java.util.Locale;

/**
 * One task in the pool.
 *
 * @param tier   rarity tier
 * @param type   what kind of task
 * @param target normalised id like "diamond", "*_log" or "any" (may be null)
 * @param amount how many (for REACH_Y_* this holds the Y level)
 * @param name   display name
 */
public record Task(Tier tier, TaskType type, String target, int amount, String name) {

    /** Normalise a config id: lowercase, strip "minecraft:". */
    public static String normalise(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) s = s.substring("minecraft:".length());
        return s;
    }

    /** Does this task's target match the given block/item/entity id? */
    public boolean matches(String id) {
        if (target == null || target.equals("any")) return true;
        if (id == null) return false;
        if (target.startsWith("*")) return id.endsWith(target.substring(1));
        if (target.endsWith("*")) return id.startsWith(target.substring(0, target.length() - 1));
        return id.equals(target);
    }
}
