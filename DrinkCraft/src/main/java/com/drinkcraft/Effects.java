package com.drinkcraft;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.List;

/** All the titles, sounds and particles. Animations are built as lists of timed steps. */
public final class Effects {

    private Effects() {}

    /** One step of an animation: wait {@code delay} ticks after the previous step, then run. */
    public record Step(long delay, Runnable action) {}

    // ------------------------------------------------------------- primitives

    public static void title(Component main, Component sub, int fadeIn, int stay, int fadeOut) {
        Title t = Title.title(main, sub, Title.Times.times(
                ticks(fadeIn), ticks(stay), ticks(fadeOut)));
        for (Player p : Bukkit.getOnlinePlayers()) p.showTitle(t);
    }

    public static void sound(Sound sound, float pitch) {
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), sound, 1f, pitch);
    }

    public static void sound(Player p, Sound sound, float pitch) {
        p.playSound(p.getLocation(), sound, 1f, pitch);
    }

    public static void particles(Particle particle, int count, double spread, double speed) {
        for (Player p : Bukkit.getOnlinePlayers()) particles(p, particle, count, spread, speed);
    }

    public static void particles(Player p, Particle particle, int count, double spread, double speed) {
        try {
            Location loc = p.getLocation().add(0, 1, 0);
            p.getWorld().spawnParticle(particle, loc, count, spread, spread, spread, speed);
        } catch (IllegalArgumentException ignored) {
            // particle needs extra data on this version - just skip it
        }
    }

    private static Duration ticks(int t) {
        return Duration.ofMillis(t * 50L);
    }

    private static Component bold(String s, TextColor c) {
        return Component.text(s, c, TextDecoration.BOLD);
    }

    private static Component losers(Tier tier, Tier.Settings s) {
        return Component.text("Losers: ", NamedTextColor.WHITE)
                .append(Component.text(s.punishment(), tier.color()));
    }

    // --------------------------------------------------- rarity roll / climb

    /** Fast flicker of random tiers, then a slowing climb from Common up to the chosen tier. */
    public static void addRarityRoll(List<Step> steps, Tier chosen, java.util.Random random) {
        Tier[] all = Tier.values();
        for (int i = 0; i < 10; i++) {
            steps.add(new Step(i == 0 ? 0 : 2, () -> {
                Tier t = all[random.nextInt(all.length)];
                title(bold(t.upper(), t.color()), Component.text("Rolling rarity...", NamedTextColor.DARK_GRAY), 0, 10, 0);
                sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1.4f);
            }));
        }
        for (int i = 0; i <= chosen.ordinal(); i++) {
            Tier t = all[i];
            boolean last = i == chosen.ordinal();
            long delay = 8 + i * 5L;                      // each step up takes longer = suspense
            if (chosen == Tier.LEGENDARY && last) delay += 10;
            steps.add(new Step(delay, () -> {
                title(bold(t.upper(), t.color()),
                        Component.text(last ? "" : "...", NamedTextColor.DARK_GRAY), 0, 30, 0);
                sound(Sound.BLOCK_NOTE_BLOCK_PLING, t.pitch());
            }));
        }
    }

    // ----------------------------------------------------- tier reveals

    /** Adds the reveal animation for a tier. */
    public static void addTierReveal(List<Step> steps, Tier tier, Tier.Settings s) {
        switch (tier) {
            case COMMON -> {
                steps.add(new Step(6, () -> {
                    title(bold("COMMON", tier.color()), losers(tier, s), 0, 30, 5);
                    sound(Sound.BLOCK_NOTE_BLOCK_BASS, 1f);
                }));
                steps.add(new Step(28, () -> {}));
            }
            case UNCOMMON -> {
                steps.add(new Step(6, () -> {
                    title(bold("UNCOMMON", tier.color()), losers(tier, s), 0, 35, 5);
                    sound(Sound.BLOCK_NOTE_BLOCK_CHIME, 1.0f);
                    particles(Particle.HAPPY_VILLAGER, 25, 0.8, 0);
                }));
                steps.add(new Step(5, () -> sound(Sound.BLOCK_NOTE_BLOCK_CHIME, 1.5f)));
                steps.add(new Step(30, () -> {}));
            }
            case RARE -> {
                Component main = bold("✦ RARE ✦", tier.color());
                steps.add(new Step(6, () -> {
                    title(main, losers(tier, s), 0, 40, 5);
                    sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f);
                    particles(Particle.END_ROD, 40, 1.0, 0.05);
                }));
                steps.add(new Step(5, () -> sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.3f)));
                steps.add(new Step(5, () -> {
                    sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.6f);
                    sound(Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.2f);
                }));
                steps.add(new Step(32, () -> {}));
            }
            case EPIC -> {
                steps.add(new Step(6, () -> {
                    title(bold("✦✦ EPIC ✦✦", tier.altColor()), losers(tier, s), 0, 50, 5);
                    sound(Sound.BLOCK_BEACON_ACTIVATE, 1.0f);
                    sound(Sound.BLOCK_END_PORTAL_FRAME_FILL, 0.8f);
                    particles(Particle.WITCH, 50, 1.0, 0.1);
                }));
                // Flicker between the two purples
                for (int i = 0; i < 5; i++) {
                    NamedTextColor c = i % 2 == 0 ? tier.color() : tier.altColor();
                    float pitch = 1.0f + i * 0.15f;
                    steps.add(new Step(4, () -> {
                        title(bold("✦✦ EPIC ✦✦", c), losers(tier, s), 0, 40, 5);
                        sound(Sound.BLOCK_NOTE_BLOCK_BELL, pitch);
                        particles(Particle.ENCHANT, 40, 1.2, 0.5);
                    }));
                }
                steps.add(new Step(1, () -> Bukkit.broadcast(
                        bold("✦✦ An EPIC task has been rolled! ✦✦", tier.color()))));
                steps.add(new Step(35, () -> {}));
            }
            case LEGENDARY -> {
                // Lights go out, heartbeat speeds up...
                steps.add(new Step(6, () -> {
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0, false, false, false));
                    }
                    title(Component.text("...", NamedTextColor.DARK_GRAY), Component.text("something's coming", NamedTextColor.DARK_GRAY), 5, 60, 0);
                    sound(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.6f);
                }));
                long[] beats = {14, 11, 9, 7, 5, 4};
                for (long b : beats) {
                    steps.add(new Step(b, () -> sound(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.6f)));
                }
                // ...BOOM
                steps.add(new Step(8, () -> {
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        p.removePotionEffect(PotionEffectType.DARKNESS);
                        p.getWorld().strikeLightningEffect(p.getLocation()); // visual only, no damage/fire
                    }
                    title(bold("★ LEGENDARY ★", tier.color()), losers(tier, s), 0, 60, 10);
                    sound(Sound.ENTITY_ENDER_DRAGON_GROWL, 1.0f);
                    sound(Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.0f);
                    particles(Particle.TOTEM_OF_UNDYING, 120, 1.5, 0.5);
                }));
                NamedTextColor[] flash = {NamedTextColor.YELLOW, NamedTextColor.WHITE, NamedTextColor.GOLD,
                        NamedTextColor.YELLOW, NamedTextColor.WHITE, NamedTextColor.GOLD};
                for (NamedTextColor c : flash) {
                    steps.add(new Step(4, () -> {
                        title(bold("★ LEGENDARY ★", c), losers(tier, s), 0, 50, 10);
                        sound(Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.0f + (float) Math.random() * 0.5f);
                        particles(Particle.FIREWORK, 30, 1.5, 0.15);
                    }));
                }
                steps.add(new Step(2, () -> {
                    sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f);
                    Bukkit.broadcast(bold("★★★ A LEGENDARY TASK HAS BEEN ROLLED ★★★", tier.color()));
                }));
                steps.add(new Step(40, () -> {}));
            }
        }
    }

    // --------------------------------------------------------- task roll

    /** Slot-machine over the tier's tasks, slowing down. */
    public static void addTaskRoll(List<Step> steps, List<Task> tierTasks, Tier tier, int frames, java.util.Random random) {
        for (int i = 0; i < frames; i++) {
            long delay = i == 0 ? 0 : 2L + (long) i * i / 30L;
            float pitch = 0.8f + (i / (float) frames);
            steps.add(new Step(delay, () -> {
                Task shown = tierTasks.get(random.nextInt(tierTasks.size()));
                title(Component.text(shown.name(), tier.color()),
                        Component.text(tier.upper() + " task", NamedTextColor.DARK_GRAY), 0, 30, 0);
                sound(Sound.BLOCK_NOTE_BLOCK_HAT, pitch);
            }));
        }
    }

    // -------------------------------------------------- win / lose

    public static void celebrate(Player winner, Tier tier) {
        winner.showTitle(Title.title(bold("YOU WIN!", NamedTextColor.GREEN),
                Component.text("Everyone else: ", NamedTextColor.WHITE)
                        .append(Component.text("drinks", tier.color()))));
        sound(winner, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        switch (tier) {
            case COMMON, UNCOMMON -> particles(winner, Particle.HAPPY_VILLAGER, 20, 0.8, 0);
            case RARE -> particles(winner, Particle.END_ROD, 50, 1.0, 0.08);
            case EPIC -> {
                particles(winner, Particle.TOTEM_OF_UNDYING, 80, 1.0, 0.4);
                sound(winner, Sound.ENTITY_PLAYER_LEVELUP, 0.8f);
            }
            case LEGENDARY -> {
                winner.getWorld().strikeLightningEffect(winner.getLocation());
                particles(winner, Particle.TOTEM_OF_UNDYING, 150, 1.5, 0.6);
                particles(winner, Particle.FIREWORK, 60, 1.5, 0.2);
                sound(winner, Sound.ENTITY_PLAYER_LEVELUP, 1.2f);
            }
        }
    }

    public static void drink(Player p, Tier tier, String punishment, Component reason) {
        p.showTitle(Title.title(bold("DRINK!", NamedTextColor.RED),
                Component.text(punishment, tier.color(), TextDecoration.BOLD)
                        .append(Component.text("  (", NamedTextColor.DARK_GRAY))
                        .append(reason)
                        .append(Component.text(")", NamedTextColor.DARK_GRAY)),
                Title.Times.times(ticks(5), ticks(70), ticks(15))));
        sound(p, Sound.ENTITY_GENERIC_DRINK, 1f);
        sound(p, Sound.ENTITY_VILLAGER_NO, 1f);
        if (tier.ordinal() >= Tier.EPIC.ordinal()) sound(p, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f);
    }

    public static void waterBreak(Player p) {
        p.showTitle(Title.title(bold("WATER BREAK", NamedTextColor.AQUA),
                Component.text("You've hit the drink cap - have water instead", NamedTextColor.WHITE)));
        sound(p, Sound.ITEM_BUCKET_FILL, 1f);
    }
}
