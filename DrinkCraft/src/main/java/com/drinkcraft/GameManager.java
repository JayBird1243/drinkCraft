package com.drinkcraft;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

public final class GameManager {

    private enum State { IDLE, SPINNING, ACTIVE }

    private final DrinkCraft plugin;
    private final Logger log;
    private final Random random = new Random();

    // Config
    private final Map<Tier, List<Task>> pool = new EnumMap<>(Tier.class);
    private final Map<Tier, Tier.Settings> tierSettings = new EnumMap<>(Tier.class);
    private boolean timeoutEnabled;
    private String timeoutPunishment;
    private int timeoutSips;
    private int sipCap;
    private int taskRollFrames;

    // Round state
    private State state = State.IDLE;
    private Task current;
    private Task lastTask;
    private int roundSeconds;
    private long roundEndsAt;
    private final Map<UUID, Integer> progress = new HashMap<>();   // event-task counters
    private final Map<UUID, Integer> baseline = new HashMap<>();   // OBTAIN: items held at spin
    private final Set<UUID> armed = new HashSet<>();               // location tasks: seen NOT meeting condition
    private BukkitTask pollTask;
    private BukkitTask spinTask;
    private BukkitTask autoTask;
    private final BossBar bossBar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);

    // Session scores
    private final Map<UUID, Integer> sips = new HashMap<>();
    private final Map<UUID, Integer> wins = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private Scoreboard scoreboard;
    private Objective objective;

    public GameManager(DrinkCraft plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
    }

    // ------------------------------------------------------------------ config

    public void loadConfig() {
        plugin.reloadConfig();
        FileConfiguration cfg = plugin.getConfig();
        sipCap = Math.max(0, cfg.getInt("max-sips-per-player", 60));
        taskRollFrames = Math.max(5, cfg.getInt("task-roll-frames", 16));
        timeoutEnabled = cfg.getBoolean("timeout.everyone-drinks", true);
        timeoutPunishment = cfg.getString("timeout.punishment", "Take a sip");
        timeoutSips = Math.max(0, cfg.getInt("timeout.sips", 1));

        tierSettings.clear();
        for (Tier t : Tier.values()) {
            String base = "tiers." + t.name().toLowerCase(Locale.ROOT) + ".";
            tierSettings.put(t, new Tier.Settings(
                    Math.max(0, cfg.getInt(base + "weight", 10)),
                    Math.max(10, cfg.getInt(base + "round-time-seconds", 600)),
                    cfg.getString(base + "punishment", "Take a sip"),
                    Math.max(0, cfg.getInt(base + "sips", 1))));
        }

        pool.clear();
        for (Tier t : Tier.values()) pool.put(t, new ArrayList<>());
        ConfigurationSection tasks = cfg.getConfigurationSection("tasks");
        if (tasks == null) {
            log.warning("No 'tasks' section in config.yml!");
        } else {
            for (String key : tasks.getKeys(false)) {
                Tier tier;
                try {
                    tier = Tier.parse(key);
                } catch (IllegalArgumentException e) {
                    log.warning("Unknown tier '" + key + "' under tasks - use common/uncommon/rare/epic/legendary");
                    continue;
                }
                int i = 0;
                for (Map<?, ?> m : tasks.getMapList(key)) {
                    i++;
                    try {
                        pool.get(tier).add(parseTask(tier, m));
                    } catch (Exception e) {
                        log.warning("Skipping " + key + " task #" + i + ": " + e.getMessage());
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder("Loaded tasks:");
        for (Tier t : Tier.values()) sb.append(' ').append(t.display()).append('=').append(pool.get(t).size());
        log.info(sb.toString());

        setAutoSpin(cfg.getInt("auto-spin-minutes", 0), false);
    }

    private Task parseTask(Tier tier, Map<?, ?> m) {
        Object typeObj = m.get("type");
        if (typeObj == null) throw new IllegalArgumentException("missing 'type'");
        TaskType type = TaskType.valueOf(typeObj.toString().trim().toUpperCase(Locale.ROOT));

        String target = Task.normalise(m.get("target") == null ? null : m.get("target").toString());
        int amount = Math.max(1, toInt(m.get("amount"), 1));
        if (type == TaskType.REACH_Y_BELOW || type == TaskType.REACH_Y_ABOVE) {
            if (m.get("y") == null) throw new IllegalArgumentException(type + " needs a 'y' value");
            amount = toInt(m.get("y"), 0); // Y level can be negative
        }
        if (type.needsTarget() && target == null) {
            throw new IllegalArgumentException(type + " needs a 'target'");
        }
        if (target != null && !target.contains("*") && !target.equals("any")) {
            validateTarget(type, target);
        }
        String name = m.get("name") != null ? m.get("name").toString() : autoName(type, target, amount);
        return new Task(tier, type, target, amount, name);
    }

    private void validateTarget(TaskType type, String target) {
        NamespacedKey key = NamespacedKey.minecraft(target);
        boolean ok = switch (type) {
            case KILL, TAME, BREED -> Registry.ENTITY_TYPE.get(key) != null;
            case OBTAIN, CRAFT, EAT, BREAK, PLACE, FISH -> Material.matchMaterial(target) != null;
            default -> true;
        };
        if (!ok) throw new IllegalArgumentException("unknown " + type + " target '" + target + "'");
    }

    private static int toInt(Object o, int def) {
        if (o == null) return def;
        try {
            return Integer.parseInt(o.toString().trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String autoName(TaskType type, String target, int amount) {
        String what = target == null ? "" : target.replace("*", "any ").replace('_', ' ').trim();
        String n = amount > 1 ? amount + " " : "";
        return switch (type) {
            case OBTAIN -> "Get " + n + what;
            case CRAFT -> "Craft " + n + what;
            case KILL -> "Kill " + n + what;
            case EAT -> "Eat " + what;
            case BREAK -> "Break " + n + what;
            case PLACE -> "Place " + n + what;
            case FISH -> "Catch " + n + "fish";
            case TAME -> "Tame an animal";
            case BREED -> "Breed animals";
            case SLEEP -> "Sleep in a bed";
            case ENTER_NETHER -> "Enter the Nether";
            case ENTER_END -> "Enter the End";
            case REACH_Y_BELOW -> "Get below Y=" + amount;
            case REACH_Y_ABOVE -> "Climb above Y=" + amount;
        };
    }

    public Map<Tier, List<Task>> getPool() {
        return pool;
    }

    public Tier.Settings settings(Tier t) {
        return tierSettings.get(t);
    }

    private int totalTasks() {
        int n = 0;
        for (List<Task> l : pool.values()) n += l.size();
        return n;
    }

    // ------------------------------------------------------------ scoreboard

    public void setupScoreboard() {
        scoreboard = Bukkit.getScoreboardManager().getNewScoreboard();
        objective = scoreboard.registerNewObjective("sips", Criteria.DUMMY,
                Component.text("Sips", NamedTextColor.GOLD, TextDecoration.BOLD));
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        for (Player p : Bukkit.getOnlinePlayers()) onJoin(p);
    }

    private void refreshScore(Player p) {
        if (objective == null) return;
        objective.getScore(p.getName()).setScore(sips.getOrDefault(p.getUniqueId(), 0));
    }

    public void onJoin(Player p) {
        names.put(p.getUniqueId(), p.getName());
        if (scoreboard != null) p.setScoreboard(scoreboard);
        refreshScore(p);
        if (state == State.ACTIVE) p.showBossBar(bossBar);
    }

    public void onQuit(Player p) {
        p.hideBossBar(bossBar);
    }

    // ------------------------------------------------------------- spinning

    /** Weighted rarity roll, only over tiers that actually have tasks. */
    private Tier rollTier() {
        int total = 0;
        for (Tier t : Tier.values()) {
            if (!pool.get(t).isEmpty()) total += tierSettings.get(t).weight();
        }
        if (total <= 0) return null;
        int r = random.nextInt(total);
        for (Tier t : Tier.values()) {
            if (pool.get(t).isEmpty()) continue;
            r -= tierSettings.get(t).weight();
            if (r < 0) return t;
        }
        return null;
    }

    /**
     * Start the spin. {@code forced} picks the tier (for testing), or null for a weighted roll.
     * Returns an error message, or null on success.
     */
    public String spin(Tier forced) {
        if (state != State.IDLE) return "A round is already running. Use /drink skip or /drink stop.";
        if (totalTasks() == 0) return "No valid tasks configured - check config.yml and the server log.";
        if (participants().isEmpty()) return "Nobody to play (spectators don't count).";

        Tier tier = forced != null ? forced : rollTier();
        if (tier == null) return "Every tier with tasks has weight 0 - check config.yml.";
        List<Task> tierTasks = pool.get(tier);
        if (tierTasks.isEmpty()) return "There are no " + tier.display() + " tasks in the config.";

        Task chosen;
        do {
            chosen = tierTasks.get(random.nextInt(tierTasks.size()));
        } while (tierTasks.size() > 1 && chosen.equals(lastTask));
        final Task task = chosen;

        List<Effects.Step> steps = new ArrayList<>();
        Effects.addRarityRoll(steps, tier, random);
        Effects.addTierReveal(steps, tier, tierSettings.get(tier));
        Effects.addTaskRoll(steps, tierTasks, tier, taskRollFrames, random);
        steps.add(new Effects.Step(4, () -> revealAndStart(task)));

        state = State.SPINNING;
        runStep(steps, 0);
        return null;
    }

    private void runStep(List<Effects.Step> steps, int i) {
        if (state != State.SPINNING || i >= steps.size()) return;
        steps.get(i).action().run();
        if (i + 1 < steps.size()) {
            long delay = Math.max(1, steps.get(i + 1).delay());
            spinTask = Bukkit.getScheduler().runTaskLater(plugin, () -> runStep(steps, i + 1), delay);
        }
    }

    private void revealAndStart(Task task) {
        current = task;
        lastTask = task;
        progress.clear();
        baseline.clear();
        armed.clear();
        Tier tier = task.tier();
        Tier.Settings s = tierSettings.get(tier);
        roundSeconds = s.roundSeconds();

        for (Player p : participants()) {
            if (task.type() == TaskType.OBTAIN) baseline.put(p.getUniqueId(), countItems(p, task));
        }

        Title title = Title.title(
                Component.text(task.name(), tier.color(), TextDecoration.BOLD),
                Component.text("GO!  ", NamedTextColor.WHITE, TextDecoration.BOLD)
                        .append(Component.text("Losers: " + s.punishment(), tier.color())),
                Title.Times.times(Duration.ofMillis(100), Duration.ofSeconds(4), Duration.ofMillis(500)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(title);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            p.showBossBar(bossBar);
        }
        broadcast(Component.text("[" + tier.upper() + "] ", tier.color(), TextDecoration.BOLD)
                .append(Component.text(task.name(), NamedTextColor.WHITE, TextDecoration.BOLD))
                .append(Component.text("  -  losers: " + s.punishment()
                        + "  (" + formatTime(roundSeconds) + ")", NamedTextColor.GRAY)));

        roundEndsAt = System.currentTimeMillis() + roundSeconds * 1000L;
        state = State.ACTIVE;
        updateBossBar();
        // Every 10 ticks (0.5s): check polled tasks + update the timer bar
        pollTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 10L, 10L);
    }

    // ---------------------------------------------------------------- ticking

    private void tick() {
        if (state != State.ACTIVE || current == null) return;

        if (System.currentTimeMillis() >= roundEndsAt) {
            timeout();
            return;
        }
        updateBossBar();

        if (!current.type().isPolled()) return;
        for (Player p : participants()) {
            if (checkPolled(p)) {
                complete(p);
                return;
            }
        }
    }

    private boolean checkPolled(Player p) {
        UUID id = p.getUniqueId();
        switch (current.type()) {
            case OBTAIN -> {
                int have = countItems(p, current);
                Integer base = baseline.get(id);
                if (base == null) { // joined mid-round
                    baseline.put(id, have);
                    return false;
                }
                return have - base >= current.amount();
            }
            case ENTER_NETHER -> {
                return armedCheck(id, p.getWorld().getEnvironment() == World.Environment.NETHER);
            }
            case ENTER_END -> {
                return armedCheck(id, p.getWorld().getEnvironment() == World.Environment.THE_END);
            }
            case REACH_Y_BELOW -> {
                return armedCheck(id, p.getLocation().getY() < current.amount());
            }
            case REACH_Y_ABOVE -> {
                return armedCheck(id, p.getLocation().getY() > current.amount());
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * Location tasks only count once a player has been seen NOT meeting the
     * condition this round - so whoever's already in the Nether / already deep
     * underground at spin time has to leave and come back.
     */
    private boolean armedCheck(UUID id, boolean meets) {
        if (!meets) {
            armed.add(id);
            return false;
        }
        return armed.contains(id);
    }

    private static int countItems(Player p, Task task) {
        int total = 0;
        for (ItemStack stack : p.getInventory().getContents()) {
            if (stack != null && !stack.getType().isAir() && task.matches(stack.getType().getKey().getKey())) {
                total += stack.getAmount();
            }
        }
        ItemStack cursor = p.getItemOnCursor();
        if (!cursor.getType().isAir() && task.matches(cursor.getType().getKey().getKey())) total += cursor.getAmount();
        return total;
    }

    private void updateBossBar() {
        long left = Math.max(0, roundEndsAt - System.currentTimeMillis());
        float frac = Math.min(1f, Math.max(0f, left / (roundSeconds * 1000f)));
        bossBar.progress(frac);
        bossBar.color(frac > 0.5f ? BossBar.Color.GREEN : frac > 0.2f ? BossBar.Color.YELLOW : BossBar.Color.RED);
        Tier tier = current.tier();
        bossBar.name(Component.text("[" + tier.upper() + "] ", tier.color(), TextDecoration.BOLD)
                .append(Component.text(current.name(), NamedTextColor.WHITE, TextDecoration.BOLD))
                .append(Component.text("  " + formatTime((int) (left / 1000)), NamedTextColor.GRAY)));
    }

    // ---------------------------------------------------------- event tasks

    /** Called by the listener when a player does something countable. */
    public void handle(Player p, TaskType type, String id, int count) {
        if (state != State.ACTIVE || current == null || current.type() != type) return;
        if (!isParticipant(p) || !current.matches(id)) return;
        int now = progress.merge(p.getUniqueId(), count, Integer::sum);
        if (now >= current.amount()) {
            complete(p);
        } else {
            p.sendActionBar(Component.text(current.name() + ": " + now + "/" + current.amount(), NamedTextColor.AQUA));
        }
    }

    // ----------------------------------------------------- ending a round

    private void complete(Player winner) {
        if (state != State.ACTIVE) return;
        Task task = current;
        Tier tier = task.tier();
        Tier.Settings s = tierSettings.get(tier);
        endRound();

        wins.merge(winner.getUniqueId(), 1, Integer::sum);
        broadcast(Component.text(winner.getName(), NamedTextColor.GREEN, TextDecoration.BOLD)
                .append(Component.text(" finished ", NamedTextColor.GOLD))
                .append(Component.text(task.name(), tier.color()))
                .append(Component.text(" first! Everyone else: ", NamedTextColor.GOLD))
                .append(Component.text(s.punishment(), tier.color(), TextDecoration.BOLD)));

        Effects.celebrate(winner, tier);
        for (Player p : participants()) {
            if (p.equals(winner)) continue;
            giveDrink(p, tier, s.punishment(), s.sips(),
                    Component.text(winner.getName() + " won", NamedTextColor.GRAY));
        }
    }

    private void timeout() {
        if (state != State.ACTIVE) return;
        Task task = current;
        endRound();
        if (timeoutEnabled) {
            broadcast(Component.text("Time's up! Nobody finished \"" + task.name() + "\" - everyone: "
                    + timeoutPunishment, NamedTextColor.RED));
            for (Player p : participants()) {
                giveDrink(p, Tier.COMMON, timeoutPunishment, timeoutSips,
                        Component.text("time's up", NamedTextColor.GRAY));
            }
        } else {
            broadcast(Component.text("Time's up! Nobody finished \"" + task.name() + "\".", NamedTextColor.YELLOW));
        }
    }

    private void giveDrink(Player p, Tier tier, String punishment, int amount, Component reason) {
        UUID id = p.getUniqueId();
        int had = sips.getOrDefault(id, 0);
        if (sipCap > 0 && had + amount > sipCap) {
            Effects.waterBreak(p);
            return;
        }
        sips.put(id, had + amount);
        refreshScore(p);
        Effects.drink(p, tier, punishment, reason);
    }

    private void endRound() {
        state = State.IDLE;
        current = null;
        if (pollTask != null) pollTask.cancel();
        pollTask = null;
        for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bossBar);
    }

    /** Cancel the current spin or round with no drinks. */
    public boolean stop() {
        if (state == State.IDLE) return false;
        if (spinTask != null) spinTask.cancel();
        endRound();
        broadcast(Component.text("Round cancelled - no drinks this time.", NamedTextColor.GRAY));
        return true;
    }

    public void shutdown() {
        if (spinTask != null) spinTask.cancel();
        if (autoTask != null) autoTask.cancel();
        endRound();
    }

    // ------------------------------------------------------------ auto spin

    public void setAutoSpin(int minutes, boolean announce) {
        if (autoTask != null) autoTask.cancel();
        autoTask = null;
        if (minutes <= 0) {
            if (announce) broadcast(Component.text("Auto-spin turned off.", NamedTextColor.GRAY));
            return;
        }
        long ticks = minutes * 60L * 20L;
        autoTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (state == State.IDLE && !participants().isEmpty()) spin(null);
        }, ticks, ticks);
        if (announce) {
            broadcast(Component.text("Auto-spin: a new task every " + minutes + " min (when no round is running).", NamedTextColor.GOLD));
        }
    }

    // --------------------------------------------------------------- scores

    public void sendScores(CommandSender to) {
        if (sips.isEmpty() && wins.isEmpty()) {
            to.sendMessage(Component.text("No scores yet - /drink spin to start!", NamedTextColor.GRAY));
            return;
        }
        to.sendMessage(Component.text("--- DrinkCraft scores ---", NamedTextColor.GOLD, TextDecoration.BOLD));
        Set<UUID> all = new HashSet<>(sips.keySet());
        all.addAll(wins.keySet());
        all.stream()
                .sorted(Comparator.comparingInt((UUID u) -> wins.getOrDefault(u, 0)).reversed())
                .forEach(u -> to.sendMessage(Component.text(names.getOrDefault(u, "?"), NamedTextColor.YELLOW)
                        .append(Component.text("  wins: " + wins.getOrDefault(u, 0)
                                + "   sips: " + sips.getOrDefault(u, 0)
                                + (sipCap > 0 ? "/" + sipCap : ""), NamedTextColor.WHITE))));
    }

    public void resetScores() {
        sips.clear();
        wins.clear();
        setupScoreboard(); // fresh scoreboard with zeroed sidebar
        broadcast(Component.text("Scores reset.", NamedTextColor.GRAY));
    }

    // -------------------------------------------------------------- helpers

    private List<Player> participants() {
        List<Player> list = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (isParticipant(p)) list.add(p);
        }
        return list;
    }

    private boolean isParticipant(Player p) {
        return p.getGameMode() != GameMode.SPECTATOR;
    }

    private static void broadcast(Component msg) {
        Bukkit.broadcast(Component.text("[DrinkCraft] ", NamedTextColor.DARK_AQUA).append(msg));
    }

    private static String formatTime(int seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }
}
