package com.drinkcraft;

import net.kyori.adventure.text.format.NamedTextColor;

import java.util.Locale;

/** Task rarity. Colours and climb pitch are fixed; weights/drinks/time come from config. */
public enum Tier {
    COMMON("Common", NamedTextColor.GRAY, NamedTextColor.WHITE, 0.6f),
    UNCOMMON("Uncommon", NamedTextColor.GREEN, NamedTextColor.DARK_GREEN, 0.8f),
    RARE("Rare", NamedTextColor.AQUA, NamedTextColor.BLUE, 1.0f),
    EPIC("Epic", NamedTextColor.LIGHT_PURPLE, NamedTextColor.DARK_PURPLE, 1.3f),
    LEGENDARY("Legendary", NamedTextColor.GOLD, NamedTextColor.YELLOW, 1.7f);

    private final String display;
    private final NamedTextColor color;
    private final NamedTextColor altColor;
    private final float pitch;

    Tier(String display, NamedTextColor color, NamedTextColor altColor, float pitch) {
        this.display = display;
        this.color = color;
        this.altColor = altColor;
        this.pitch = pitch;
    }

    public String display() { return display; }
    public NamedTextColor color() { return color; }
    public NamedTextColor altColor() { return altColor; }
    public float pitch() { return pitch; }
    public String upper() { return display.toUpperCase(Locale.ROOT); }

    public static Tier parse(String s) {
        return valueOf(s.trim().toUpperCase(Locale.ROOT));
    }

    /** Per-tier settings loaded from config. */
    public record Settings(int weight, int roundSeconds, String punishment, int sips) {}
}
