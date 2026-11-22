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
 * @param lastOne chance (0-1) this task is played as "everyone does it, LAST ONE drinks"
 * @param time   "night" = only rolls close to/at night (e.g. sleeping), or null for any time
 */
public record Task(Tier tier, TaskType type, String target, int amount, String name, double lastOne, String time) {

    /** Can this task be rolled right now? (Overworld time of day.) */
    public boolean availableNow() {
        if (time == null) return true;
        org.bukkit.World w = org.bukkit.Bukkit.getWorlds().get(0);
        long t = w.getTime();
        boolean nightish = (t >= 11000 && t <= 23000) || w.isThundering(); // ~1 min before sunset until dawn
        return switch (time) {
            case "night" -> nightish;
            case "day" -> !nightish;
            default -> true;
        };
    }

    /** Normalise a config id: lowercase, strip "minecraft:". */
    public static String normalise(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) s = s.substring("minecraft:".length());
        return s;
    }

    /** Does this task's target match the given block/item/entity id? */
    public boolean matches(String id) {
        return matchPattern(target, id);
    }

    /** "diamond", "*_log" (ends with), "cooked_*" (starts with) or "any". */
    public static boolean matchPattern(String pattern, String id) {
        if (pattern == null || pattern.equals("any")) return true;
        if (id == null) return false;
        if (pattern.startsWith("*")) return id.endsWith(pattern.substring(1));
        if (pattern.endsWith("*")) return id.startsWith(pattern.substring(0, pattern.length() - 1));
        return id.equals(pattern);
    }
}
