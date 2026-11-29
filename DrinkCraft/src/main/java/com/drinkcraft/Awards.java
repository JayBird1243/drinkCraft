package com.drinkcraft;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.ToIntFunction;

/** End-of-night awards, worked out from everyone's stats. */
public final class Awards {

    private Awards() {}

    public record Award(String title, String who, String detail, NamedTextColor color) {}

    private static PlayerStats best(Collection<PlayerStats> all, ToIntFunction<PlayerStats> f, int min) {
        PlayerStats top = null;
        for (PlayerStats s : all) {
            int v = f.applyAsInt(s);
            if (v >= min && (top == null || v > f.applyAsInt(top))) top = s;
        }
        return top;
    }

    private static String plural(int n, String word) {
        return n + " " + word + (n == 1 ? "" : "s");
    }

    /** Playstyle awards first, then Biggest Loser, then MVP last. Only awards someone earned are included. */
    public static List<Award> compute(Collection<PlayerStats> all) {
        List<Award> out = new ArrayList<>();
        PlayerStats s;

        if ((s = best(all, x -> x.mobKills, 1)) != null)
            out.add(new Award("Monster Slayer", s.name, plural(s.mobKills, "mob") + " killed", NamedTextColor.RED));
        if ((s = best(all, x -> x.blocksBroken, 1)) != null)
            out.add(new Award("Human Excavator", s.name, plural(s.blocksBroken, "block") + " broken", NamedTextColor.GRAY));
        if ((s = best(all, x -> x.craftWins, 1)) != null)
            out.add(new Award("Master Crafter", s.name, plural(s.craftWins, "crafting win"), NamedTextColor.GREEN));
        if ((s = best(all, x -> x.hitmanWins, 1)) != null)
            out.add(new Award("Assassin", s.name, plural(s.hitmanWins, "hit") + " completed", NamedTextColor.DARK_RED));
        if ((s = best(all, x -> x.bossWins, 1)) != null)
            out.add(new Award("Boss Slayer", s.name, plural(s.bossWins, "boss") + " taken down", NamedTextColor.DARK_PURPLE));
        if ((s = best(all, x -> x.dragonKills, 1)) != null)
            out.add(new Award("Dragon Slayer", s.name, s.dragonKills == 1 ? "slew the ender dragon" : "slew the ender dragon "
                    + s.dragonKills + " times", NamedTextColor.DARK_PURPLE));
        if ((s = best(all, x -> x.legendaryWins, 1)) != null)
            out.add(new Award("Legendary Hunter", s.name, plural(s.legendaryWins, "legendary win"), NamedTextColor.GOLD));

        PlayerStats fastest = null;
        for (PlayerStats x : all) {
            if (x.fastestWinMs != Long.MAX_VALUE && (fastest == null || x.fastestWinMs < fastest.fastestWinMs)) fastest = x;
        }
        if (fastest != null)
            out.add(new Award("Speed Demon", fastest.name,
                    String.format("fastest win: %.1f seconds", fastest.fastestWinMs / 1000.0), NamedTextColor.AQUA));

        if ((s = best(all, x -> x.bestStreak, 3)) != null)
            out.add(new Award("Hot Streak", s.name, s.bestStreak + " wins in a row", NamedTextColor.GOLD));
        if ((s = best(all, x -> x.ruleBreaks, 1)) != null)
            out.add(new Award("Rule Breaker", s.name, plural(s.ruleBreaks, "rule") + " broken", NamedTextColor.LIGHT_PURPLE));
        if ((s = best(all, x -> x.lastPlaces, 1)) != null)
            out.add(new Award("Slowpoke", s.name, "last place " + plural(s.lastPlaces, "time"), NamedTextColor.DARK_GREEN));
        if ((s = best(all, x -> x.deaths, 1)) != null)
            out.add(new Award("Crash Test Dummy", s.name, plural(s.deaths, "death"), NamedTextColor.DARK_GRAY));
        if ((s = best(all, x -> x.sips, 1)) != null)
            out.add(new Award("Biggest Loser", s.name, plural(s.sips, "sip") + " taken", NamedTextColor.RED));
        if ((s = best(all, x -> x.points, 1)) != null)
            out.add(new Award("MVP", s.name, plural(s.points, "point") + ", " + plural(s.wins, "win"), NamedTextColor.YELLOW));
        return out;
    }

    /** The ceremony: GAME OVER, optional team result, then one award at a time, MVP last. */
    public static void addCeremony(List<Effects.Step> steps, List<Award> awards, Component teamResult) {
        steps.add(new Effects.Step(0, () -> {
            Effects.title(Component.text("GAME OVER", NamedTextColor.GOLD, TextDecoration.BOLD),
                    Component.text("Time for the awards...", NamedTextColor.WHITE), 10, 60, 10);
            Effects.sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f);
        }));
        if (teamResult != null) {
            steps.add(new Effects.Step(80, () -> {
                Effects.title(teamResult, Component.text("wins the night!", NamedTextColor.WHITE), 5, 70, 10);
                Effects.sound(Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1f);
                Effects.particles(Particle.FIREWORK, 60, 1.5, 0.2);
                Bukkit.broadcast(Component.text("[DrinkCraft] ", NamedTextColor.DARK_AQUA)
                        .append(teamResult).append(Component.text(" wins the night!", NamedTextColor.WHITE)));
            }));
        }
        if (awards.isEmpty()) return;
        steps.add(new Effects.Step(80, () -> Bukkit.broadcast(
                Component.text("━━━━━━━━ AWARDS ━━━━━━━━", NamedTextColor.GOLD, TextDecoration.BOLD))));
        for (int i = 0; i < awards.size(); i++) {
            Award a = awards.get(i);
            boolean mvp = i == awards.size() - 1 && a.title().equals("MVP");
            float pitch = 0.7f + 0.9f * i / Math.max(1, awards.size() - 1);
            if (mvp) {
                // drum roll before the big one
                for (int d = 0; d < 8; d++) {
                    steps.add(new Effects.Step(d == 0 ? 60 : 4, () -> {
                        Effects.title(Component.text("And the MVP is...", NamedTextColor.GRAY), Component.empty(), 0, 20, 0);
                        Effects.sound(Sound.BLOCK_NOTE_BLOCK_SNARE, 1f);
                    }));
                }
            }
            steps.add(new Effects.Step(mvp ? 12 : (i == 0 ? 10 : 60), () -> {
                Effects.title(Component.text("★ " + a.title() + " ★", a.color(), TextDecoration.BOLD),
                        Component.text(a.who(), NamedTextColor.WHITE, TextDecoration.BOLD)
                                .append(Component.text("  -  " + a.detail(), NamedTextColor.GRAY)
                                        .decoration(TextDecoration.BOLD, false)),
                        3, mvp ? 100 : 55, 8);
                Bukkit.broadcast(Component.text(" ★ " + a.title() + ": ", a.color(), TextDecoration.BOLD)
                        .append(Component.text(a.who(), NamedTextColor.WHITE))
                        .append(Component.text("  (" + a.detail() + ")", NamedTextColor.GRAY)
                                .decoration(TextDecoration.BOLD, false)));
                if (mvp) {
                    Effects.sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
                    Effects.sound(Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1f);
                    Effects.particles(Particle.TOTEM_OF_UNDYING, 120, 1.5, 0.5);
                } else {
                    Effects.sound(Sound.BLOCK_NOTE_BLOCK_PLING, pitch);
                    Effects.sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f);
                }
            }));
        }
        steps.add(new Effects.Step(110, () -> Effects.title(
                Component.text("Thanks for playing!", NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text("Drink some water.", NamedTextColor.WHITE), 10, 60, 20)));
    }
}
