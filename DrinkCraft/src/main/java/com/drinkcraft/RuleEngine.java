package com.drinkcraft;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Rule cards: a rule that stays in force for a few minutes. The plugin catches
 * anyone who breaks it and makes them drink. One rule at a time.
 */
public final class RuleEngine {

    /** id -> { name, what it means }. */
    public static final Map<String, String[]> RULES = new LinkedHashMap<>();
    static {
        RULES.put("no_jumping", new String[]{"No jumping", "Every jump costs a sip"});
        RULES.put("no_sprinting", new String[]{"No running", "Sprinting costs a sip"});
        RULES.put("no_crafting", new String[]{"No crafting", "Crafting anything costs a sip"});
        RULES.put("no_eating", new String[]{"No snacks", "Eating or drinking in-game costs a sip"});
        RULES.put("no_sneaking", new String[]{"No crouching", "Crouching costs a sip"});
        RULES.put("pacifist", new String[]{"Pacifist", "Killing any mob costs a sip"});
        RULES.put("touch_grass", new String[]{"The grass is lava", "Standing on a grass block costs a sip"});
        RULES.put("no_eye_contact", new String[]{"No eye contact", "Making an enderman angry costs a sip"});
    }

    public interface Host {
        void ruleBroken(Player p, String ruleName);
    }

    private final Host host;
    private final Random random = new Random();
    private final BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
    private final Map<UUID, Long> lastPenalty = new HashMap<>();

    private long cooldownMs = 5000;
    private List<String> words = List.of("bro", "what", "no", "lol");

    private String ruleId;
    private String ruleName;
    private long startedAt;
    private long endsAt;
    private long graceUntil;
    private volatile String bannedWord; // read from the async chat thread

    public RuleEngine(Host host) {
        this.host = host;
    }

    public void configure(int cooldownSeconds, List<String> bannedWords) {
        cooldownMs = Math.max(1, cooldownSeconds) * 1000L;
        if (bannedWords != null && !bannedWords.isEmpty()) words = bannedWords;
    }

    public static String nameOf(String id) {
        String[] r = RULES.get(id);
        return r == null ? id : r[0];
    }

    public boolean active() {
        return ruleId != null;
    }

    /** The id of the rule in force, or null. */
    public String ruleId() {
        return ruleId;
    }

    /** The game was paused for this long: push the rule's clock back so no time is lost. */
    public void shift(long ms) {
        startedAt += ms;
        endsAt += ms;
        graceUntil += ms;
    }

    // ---------------------------------------------------------------- start

    public void start(Task task) {
        stop();
        String[] info = RULES.get(task.target());
        if (info == null) return;
        ruleId = task.target();
        ruleName = info[0];
        String detail = info[1];
        if (ruleId.equals("banned_word")) {
            bannedWord = words.get(random.nextInt(words.size())).toLowerCase(Locale.ROOT);
            ruleName = "Don't say \"" + bannedWord + "\"";
            detail = "Saying \"" + bannedWord + "\" in chat costs a sip";
        }
        long now = System.currentTimeMillis();
        startedAt = now;
        endsAt = now + Math.max(1, task.amount()) * 60_000L;
        graceUntil = now + 8000; // a few seconds to stop doing it
        lastPenalty.clear();

        Effects.title(
                Component.text("RULE: " + ruleName, NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD),
                Component.text(detail + " - for " + task.amount() + " min", NamedTextColor.WHITE), 5, 90, 15);
        Effects.sound(Sound.BLOCK_BELL_USE, 0.8f);
        Bukkit.broadcast(Component.text("[DrinkCraft] ", NamedTextColor.DARK_AQUA)
                .append(Component.text("RULE CARD: " + ruleName + ". ", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD))
                .append(Component.text(detail + ", for the next " + task.amount()
                        + " minutes. It starts in a few seconds.", NamedTextColor.GRAY)));
        updateBar();
        for (Player p : Bukkit.getOnlinePlayers()) p.showBossBar(bar);
    }

    public void stop() {
        ruleId = null;
        bannedWord = null;
        for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
    }

    public void show(Player p) {
        if (active()) p.showBossBar(bar);
    }

    public void hide(Player p) {
        p.hideBossBar(bar);
    }

    // --------------------------------------------------------------- events

    /** Something rule-relevant happened (called on the main thread). */
    public void event(String id, Player p) {
        if (ruleId == null || !ruleId.equals(id)) return;
        long now = System.currentTimeMillis();
        if (now < graceUntil) return;
        Long last = lastPenalty.get(p.getUniqueId());
        if (last != null && now - last < cooldownMs) return;
        lastPenalty.put(p.getUniqueId(), now);
        host.ruleBroken(p, ruleName);
    }

    /** Safe to call from the chat thread: does this message contain the banned word? */
    public boolean saysBannedWord(String message) {
        String w = bannedWord;
        if (w == null) return false;
        for (String token : message.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}']+")) {
            if (token.equals(w)) return true;
        }
        return false;
    }

    /** Every half-second: check the rules that can't be caught by an event, and the timer. */
    public void tick(Collection<Player> players) {
        if (ruleId == null) return;
        if (System.currentTimeMillis() >= endsAt) {
            String name = ruleName;
            stop();
            Bukkit.broadcast(Component.text("[DrinkCraft] ", NamedTextColor.DARK_AQUA)
                    .append(Component.text("The rule \"" + name + "\" is over.", NamedTextColor.LIGHT_PURPLE)));
            Effects.sound(Sound.BLOCK_BELL_USE, 1.4f);
            return;
        }
        updateBar();
        if (ruleId.equals("no_sprinting")) {
            for (Player p : players) if (p.isSprinting()) event("no_sprinting", p);
        } else if (ruleId.equals("touch_grass")) {
            for (Player p : players) {
                if (p.getLocation().subtract(0, 0.1, 0).getBlock().getType().getKey().getKey().equals("grass_block")) {
                    event("touch_grass", p);
                }
            }
        }
    }

    private void updateBar() {
        long now = System.currentTimeMillis();
        long left = Math.max(0, endsAt - now);
        bar.progress(Math.min(1f, Math.max(0f, left / (float) Math.max(1, endsAt - startedAt))));
        int sec = (int) (left / 1000);
        bar.name(Component.text("RULE: " + ruleName, NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                .append(Component.text("  - break it, take a sip  " + String.format("%d:%02d", sec / 60, sec % 60),
                        NamedTextColor.GRAY)));
    }
}
