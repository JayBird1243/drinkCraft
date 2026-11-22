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

    /** true = on-screen text uses the smaller subtitle line instead of the big title line. */
    public static boolean smallTitles = true;

    /** Builds a screen title. With small titles on, the big line moves down into the smaller subtitle line. */
    public static Title small(Component main, Component sub, Title.Times times) {
        if (!smallTitles) return Title.title(main, sub, times);
        boolean noMain = main == null || main.equals(Component.empty());
        boolean noSub = sub == null || sub.equals(Component.empty());
        Component line = noMain ? (noSub ? Component.empty() : sub)
                : noSub ? main : main.append(Component.text("  ")).append(sub);
        return Title.title(Component.empty(), line, times);
    }

    /** Same, with Minecraft's default timing. */
    public static Title small(Component main, Component sub) {
        return small(main, sub, Title.DEFAULT_TIMES);
    }

    public static void title(Component main, Component sub, int fadeIn, int stay, int fadeOut) {
        Title t = small(main, sub, Title.Times.times(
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
        // A punishment starting with "@" is shown as-is (used for special rounds)
        if (s.punishment().startsWith("@")) return Component.text(s.punishment().substring(1), NamedTextColor.WHITE);
        return Component.text("Losers: ", NamedTextColor.WHITE)
                .append(Component.text(s.punishment(), tier.color()));
    }

    // --------------------------------------------------- rarity roll / climb

    /** Tier name as a title component. ??? is scrambled "magic" text. */
    private static Component tierName(Tier t) {
        Component c = bold(t.upper(), t.color());
        return t == Tier.MYSTERY ? c.decoration(TextDecoration.OBFUSCATED, true) : c;
    }

    // ------------------------------------------------------- game start

    /**
     * The opening sequence for /drink start (~13s): lights out, the title types itself in,
     * a parade of every rarity and its punishment, a 3-2-1 countdown, then LET'S DRINK.
     */
    /** How unhurried the opening is: 1.0 = normal, 2.0 = twice as slow (config: start.intro-pace). */
    public static double introPace = 1.0;

    /** A number of ticks, stretched by the intro pace. */
    public static int paced(int ticks) {
        return Math.max(1, (int) Math.round(ticks * introPace));
    }

    public static void addGameIntro(List<Step> steps, java.util.Map<Tier, Tier.Settings> settings, boolean legendaryBackground) {
        // Lights out
        steps.add(new Step(0, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, paced(175), 0, false, false, false));
            }
            title(Component.text("...", NamedTextColor.DARK_GRAY), Component.empty(), 10, paced(50), 0); // timings are the original intro at 0.8x speed
            sound(Sound.BLOCK_BEACON_POWER_SELECT, 0.5f);
            sound(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.5f);
        }));

        // D-R-I-N-K-C-R-A-F-T types itself in
        String word = "DRINKCRAFT";
        for (int i = 1; i <= word.length(); i++) {
            final int n = i;
            steps.add(new Step(n == 1 ? paced(38) : paced(5), () -> {
                title(bold(word.substring(0, n), NamedTextColor.GOLD), Component.empty(), 0, paced(38), 5);
                sound(Sound.BLOCK_NOTE_BLOCK_PLING, 0.5f + n * 0.12f);
            }));
        }

        // Lights on
        steps.add(new Step(paced(10), () -> {
            for (Player p : Bukkit.getOnlinePlayers()) p.removePotionEffect(PotionEffectType.DARKNESS);
            title(bold("DRINKCRAFT", NamedTextColor.YELLOW),
                    Component.text("First to finish wins. Everyone else drinks.", NamedTextColor.WHITE), 0, 50, 10);
            sound(Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.0f);
            sound(Sound.BLOCK_BEACON_ACTIVATE, 1.2f);
            particles(Particle.FIREWORK, 60, 1.5, 0.15);
        }));
        for (NamedTextColor c : new NamedTextColor[]{NamedTextColor.GOLD, NamedTextColor.YELLOW, NamedTextColor.GOLD}) {
            steps.add(new Step(5, () -> title(bold("DRINKCRAFT", c),
                    Component.text("First to finish wins. Everyone else drinks.", NamedTextColor.WHITE), 0, paced(50), 10)));
        }

        // Rarity parade: every tier and what losing it costs
        Tier[] order = {Tier.COMMON, Tier.UNCOMMON, Tier.RARE, Tier.EPIC, Tier.MYSTERY, Tier.LEGENDARY};
        for (int i = 0; i < order.length; i++) {
            Tier t = order[i];
            String punishment = settings.get(t).punishment();
            String extra = (t == Tier.LEGENDARY && legendaryBackground) ? "  (background challenge)" : "";
            // Each tier stays up long enough to actually read what it costs
            steps.add(new Step(i == 0 ? paced(44) : paced(20), () -> {
                title(tierName(t), Component.text(punishment + extra, t.color()), 0, paced(25), 2);
                sound(Sound.BLOCK_NOTE_BLOCK_PLING, t.pitch());
                if (t == Tier.LEGENDARY) particles(Particle.TOTEM_OF_UNDYING, 30, 1.0, 0.3);
                if (t == Tier.MYSTERY) particles(Particle.PORTAL, 30, 1.0, 0.5);
            }));
        }
        // The one-skip rule, so nobody misses it
        steps.add(new Step(paced(30), () -> {
            title(bold("ONE SKIP EACH", NamedTextColor.AQUA),
                    Component.text("Type /skip to reroll a task you hate - once per game", NamedTextColor.WHITE), 0, paced(60), 5);
            sound(Sound.ITEM_TRIDENT_RETURN, 1.2f);
        }));

    }

    /**
     * The end of the opening: the first task is shown, then 3-2-1. The caller adds the GO step
     * (which calls {@link #goFinale()} and starts the round).
     */
    public static void addFirstTaskCountdown(List<Step> steps, Task task) {
        Tier tier = task.tier();
        Component name = Component.text(task.type().isChat() ? task.name() + " (in chat)" : task.name(), tier.color());
        steps.add(new Step(6, () -> {
            title(bold("FIRST TASK", NamedTextColor.GOLD), name, 0, paced(75), 0);
            sound(Sound.BLOCK_BEACON_POWER_SELECT, 1.2f);
        }));
        NamedTextColor[] countColors = {NamedTextColor.RED, NamedTextColor.GOLD, NamedTextColor.YELLOW};
        for (int i = 3; i >= 1; i--) {
            final int n = i;
            NamedTextColor c = countColors[3 - n];
            steps.add(new Step(n == 3 ? paced(56) : paced(25), () -> {
                title(bold(String.valueOf(n), c), name, 0, paced(31), 0);
                sound(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.8f);
                sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1.0f + (3 - n) * 0.3f);
            }));
        }
    }

    /** GO! - the fireworks that finish the DrinkCraft intro, fired as the first round starts. */
    public static void goFinale() {
        for (Player p : Bukkit.getOnlinePlayers()) p.getWorld().strikeLightningEffect(p.getLocation()); // visual only
        sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f);
        sound(Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 0.8f);
        sound(Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.1f);
        particles(Particle.TOTEM_OF_UNDYING, 100, 1.5, 0.5);
        particles(Particle.FIREWORK, 80, 2.0, 0.2);
        Bukkit.broadcast(bold("GO! DrinkCraft has begun. ", NamedTextColor.GREEN)
                .append(Component.text("A new task rolls as soon as the last one ends. Good luck.", NamedTextColor.WHITE)
                        .decoration(TextDecoration.BOLD, false)));
    }

    /**
     * The night's opening legendaries get their own reveal: no darkness or lightning - each
     * challenge is "written" out of scrambled runes, one letter at a time, one after another.
     */
    public static void addFirstLegendReveal(List<Step> steps, List<Task> tasks, Tier.Settings s) {
        Tier tier = Tier.LEGENDARY;
        int n = tasks.size();
        steps.add(new Step(0, () -> {
            title(Component.text("Every night has its legends...", NamedTextColor.DARK_PURPLE), Component.empty(), 20, 50, 10);
            sound(Sound.ENTITY_ENDER_DRAGON_AMBIENT, 0.6f);
            sound(Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.6f);
            particles(Particle.ENCHANT, 80, 2.0, 1.0);
        }));
        steps.add(new Step(60, () -> {
            title(bold(n == 1 ? "THE FIRST LEGEND" : n + " LEGENDS", NamedTextColor.GOLD),
                    Component.text(n == 1 ? "is being written..." : "are being written...", NamedTextColor.GRAY), 5, 45, 0);
            sound(Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.0f);
        }));
        for (int t = 0; t < n; t++) {
            String name = tasks.get(t).name();
            String label = n == 1 ? "★ LEGENDARY ★" : "★ LEGENDARY " + (t + 1) + "/" + n + " ★";
            for (int i = 0; i <= name.length(); i++) {
                final int k = i;
                steps.add(new Step(i == 0 ? (t == 0 ? 40 : 30) : 2, () -> {
                    Component shown = Component.text(name.substring(0, k), NamedTextColor.GOLD, TextDecoration.BOLD)
                            .append(Component.text(name.substring(k), NamedTextColor.DARK_PURPLE)
                                    .decoration(TextDecoration.OBFUSCATED, true));
                    title(shown, Component.text(label, NamedTextColor.YELLOW), 0, 30, 0);
                    if (k % 2 == 0) sound(Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.8f + k / (float) Math.max(1, name.length()));
                    particles(Particle.ENCHANT, 15, 1.5, 1.0);
                }));
            }
            steps.add(new Step(6, () -> {
                title(bold("★ " + name + " ★", NamedTextColor.GOLD), Component.text(label, NamedTextColor.YELLOW), 0, 40, 5);
                sound(Sound.BLOCK_END_PORTAL_FRAME_FILL, 1.0f);
                particles(Particle.END_ROD, 30, 1.5, 0.1);
            }));
        }
        steps.add(new Step(36, () -> {
            title(bold(n == 1 ? "★ THE FIRST LEGEND ★" : "★ " + n + " LEGENDS TO CHASE ★", NamedTextColor.GOLD),
                    losers(tier, s), 0, 70, 15);
            sound(Sound.BLOCK_END_PORTAL_SPAWN, 1.0f);
            sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f);
            particles(Particle.TOTEM_OF_UNDYING, 150, 1.5, 0.6);
            Component list = bold("★★★ THE LEGENDS OF THE NIGHT ★★★", tier.color());
            Bukkit.broadcast(list);
            for (Task task : tasks) {
                Bukkit.broadcast(Component.text("   ★ " + task.name(), NamedTextColor.YELLOW));
            }
        }));
        steps.add(new Step(60, () -> {}));
    }

    /** Chat summary of the rules, shown when the game starts. */
    public static void rulesBanner(java.util.Map<Tier, Tier.Settings> settings, boolean legendaryBackground, int compassOff) {
        Component line = Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.GOLD);
        Bukkit.broadcast(line);
        Bukkit.broadcast(bold("            DRINKCRAFT", NamedTextColor.GOLD));
        Bukkit.broadcast(Component.text(" A new task rolls right after the last one. First to finish it wins,", NamedTextColor.WHITE));
        Bukkit.broadcast(Component.text(" everyone else drinks what the rarity says:", NamedTextColor.WHITE));
        for (Tier t : new Tier[]{Tier.COMMON, Tier.UNCOMMON, Tier.RARE, Tier.EPIC, Tier.MYSTERY, Tier.LEGENDARY}) {
            String extra = (t == Tier.LEGENDARY && legendaryBackground) ? "  (big background challenges)" : "";
            Bukkit.broadcast(Component.text("  " + t.display() + " ", t.color(), TextDecoration.BOLD)
                    .append(Component.text("- " + settings.get(t).punishment() + extra, NamedTextColor.GRAY)));
        }
        Bukkit.broadcast(Component.text(" You each get ONE skip per game: ", NamedTextColor.AQUA, TextDecoration.BOLD)
                .append(Component.text("type /skip to reroll a task you hate.", NamedTextColor.WHITE)
                        .decoration(TextDecoration.BOLD, false)));
        Bukkit.broadcast(Component.text(" Compasses ", NamedTextColor.AQUA, TextDecoration.BOLD)
                .append(Component.text("point at the nearest player (enemy, in Teams)" + (compassOff > 0
                        ? ", but spin once you're within " + compassOff + " blocks." : "."), NamedTextColor.WHITE)
                        .decoration(TextDecoration.BOLD, false)));
        Bukkit.broadcast(line);
    }

    /**
     * Fast flicker of random tiers, then a slowing climb from Common up to the chosen tier.
     * For ??? the climb stops somewhere random and then glitches out (see the MYSTERY reveal).
     */
    public static void addRarityRoll(List<Step> steps, Tier chosen, java.util.Random random) {
        Tier[] all = Tier.values();
        for (int i = 0; i < 10; i++) {
            steps.add(new Step(i == 0 ? 0 : 2, () -> {
                Tier t = all[random.nextInt(all.length)];
                title(tierName(t), Component.text("Rolling rarity...", NamedTextColor.DARK_GRAY), 0, 10, 0);
                sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1.4f);
            }));
        }
        boolean mystery = chosen == Tier.MYSTERY;
        int top = mystery ? random.nextInt(4) : chosen.ordinal();
        for (int i = 0; i <= top; i++) {
            Tier t = all[i];
            boolean last = !mystery && i == top;
            long delay = 8 + i * 5L;                      // each step up takes longer = suspense
            if (chosen == Tier.LEGENDARY && last) delay += 10;
            steps.add(new Step(delay, () -> {
                title(tierName(t), Component.text(last ? "" : "...", NamedTextColor.DARK_GRAY), 0, 30, 0);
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
                    Bukkit.broadcast(bold("★★★ A LEGENDARY CHALLENGE HAS BEGUN ★★★", tier.color()));
                }));
                steps.add(new Step(40, () -> {}));
            }
            case MYSTERY -> {
                // The climb "breaks": scrambled text in random colours, glitchy teleport noises...
                NamedTextColor[] glitch = {NamedTextColor.DARK_AQUA, NamedTextColor.LIGHT_PURPLE, NamedTextColor.RED,
                        NamedTextColor.GREEN, NamedTextColor.WHITE, NamedTextColor.DARK_PURPLE};
                for (int i = 0; i < 12; i++) {
                    final int frame = i;
                    steps.add(new Step(i == 0 ? 6 : 2, () -> {
                        java.util.Random r = new java.util.Random();
                        String junk = "?".repeat(3 + r.nextInt(8));
                        NamedTextColor c = glitch[r.nextInt(glitch.length)];
                        title(bold(junk, c).decoration(TextDecoration.OBFUSCATED, true),
                                Component.text("ERROR", NamedTextColor.DARK_RED).decoration(TextDecoration.OBFUSCATED, frame % 2 == 0),
                                0, 10, 0);
                        sound(Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f + r.nextFloat());
                        particles(Particle.PORTAL, 40, 1.0, 0.8);
                    }));
                }
                // ...silence...
                steps.add(new Step(12, () -> {
                    title(Component.empty(), Component.empty(), 0, 1, 0);
                    sound(Sound.BLOCK_BEACON_DEACTIVATE, 0.5f);
                }));
                // ...then it resolves.
                steps.add(new Step(20, () -> {
                    title(bold("? ? ?", tier.color()), losers(tier, s), 0, 60, 10);
                    sound(Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 1.0f);
                    sound(Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 0.8f);
                    particles(Particle.REVERSE_PORTAL, 120, 1.2, 0.3);
                }));
                steps.add(new Step(6, () -> title(bold("? ? ?", tier.altColor()), losers(tier, s), 0, 50, 10)));
                steps.add(new Step(6, () -> {
                    title(bold("? ? ?", tier.color()), losers(tier, s), 0, 45, 10);
                    Bukkit.broadcast(bold("??? Something strange has been rolled ???", tier.color()));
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
                Component name = Component.text(shown.name(), tier.color());
                if (tier == Tier.MYSTERY) name = name.decoration(TextDecoration.OBFUSCATED, true); // stays hidden till the reveal
                title(name,
                        Component.text(tier.upper() + " task", NamedTextColor.DARK_GRAY), 0, 30, 0);
                sound(Sound.BLOCK_NOTE_BLOCK_HAT, pitch);
            }));
        }
    }

    // -------------------------------------------------- win / lose

    public static void celebrate(Player winner, Tier tier) {
        winner.showTitle(small(bold("YOU WIN!", NamedTextColor.GREEN),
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
            case MYSTERY -> {
                particles(winner, Particle.REVERSE_PORTAL, 120, 1.2, 0.3);
                sound(winner, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.0f);
            }
        }
    }

    public static void drink(Player p, Tier tier, String punishment, Component reason) {
        p.showTitle(small(bold("DRINK!", NamedTextColor.RED),
                Component.text(punishment, tier.color(), TextDecoration.BOLD)
                        .append(Component.text("  (", NamedTextColor.DARK_GRAY))
                        .append(reason)
                        .append(Component.text(")", NamedTextColor.DARK_GRAY)),
                Title.Times.times(ticks(5), ticks(70), ticks(15))));
        sound(p, Sound.ENTITY_GENERIC_DRINK, 1f);
        sound(p, Sound.ENTITY_VILLAGER_NO, 1f);
        if (tier.ordinal() >= Tier.EPIC.ordinal()) sound(p, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f);
    }

}
