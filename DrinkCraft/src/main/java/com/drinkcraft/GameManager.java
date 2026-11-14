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
    private final List<Task> pool = new ArrayList<>();
    private int roundSeconds;
    private boolean timeoutEveryoneDrinks;
    private int drinkCap;
    private int spinFrames;

    // Round state
    private State state = State.IDLE;
    private Task current;
    private Task lastTask;
    private long roundEndsAt;
    private final Map<UUID, Integer> progress = new HashMap<>();   // event-task counters
    private final Map<UUID, Integer> baseline = new HashMap<>();   // OBTAIN: items held at spin
    private final Set<UUID> armed = new HashSet<>();               // location tasks: seen NOT meeting condition
    private BukkitTask pollTask;
    private BukkitTask spinTask;
    private BukkitTask autoTask;
    private final BossBar bossBar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);

    // Session scores
    private final Map<UUID, Integer> drinks = new HashMap<>();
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
        roundSeconds = Math.max(10, cfg.getInt("round-time-seconds", 600));
        timeoutEveryoneDrinks = cfg.getBoolean("timeout-everyone-drinks", true);
        drinkCap = Math.max(0, cfg.getInt("max-drinks-per-player", 15));
        spinFrames = Math.max(5, cfg.getInt("spin-frames", 22));

        pool.clear();
        List<Map<?, ?>> raw = cfg.getMapList("tasks");
        int i = 0;
        for (Map<?, ?> m : raw) {
            i++;
            try {
                Task t = parseTask(m);
                if (t != null) pool.add(t);
            } catch (Exception e) {
                log.warning("Skipping task #" + i + ": " + e.getMessage());
            }
        }
        log.info("Loaded " + pool.size() + " tasks.");

        setAutoSpin(cfg.getInt("auto-spin-minutes", 0), false);
    }

    private Task parseTask(Map<?, ?> m) {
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
        return new Task(type, target, amount, name);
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

    public List<Task> getPool() {
        return pool;
    }

    // ------------------------------------------------------------ scoreboard

    public void setupScoreboard() {
        scoreboard = Bukkit.getScoreboardManager().getNewScoreboard();
        objective = scoreboard.registerNewObjective("drinks", Criteria.DUMMY,
                Component.text("Drinks", NamedTextColor.GOLD, TextDecoration.BOLD));
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        for (Player p : Bukkit.getOnlinePlayers()) onJoin(p);
    }

    private void refreshScore(Player p) {
        if (objective == null) return;
        objective.getScore(p.getName()).setScore(drinks.getOrDefault(p.getUniqueId(), 0));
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

    public boolean isIdle() {
        return state == State.IDLE;
    }

    /** Start the slot-machine spin. Returns an error message, or null on success. */
    public String spin() {
        if (state != State.IDLE) return "A round is already running. Use /drink skip or /drink stop.";
        if (pool.isEmpty()) return "No valid tasks configured - check config.yml and the server log.";
        if (participants().isEmpty()) return "Nobody to play (spectators don't count).";

        // Avoid the same task twice in a row when possible
        Task chosen;
        do {
            chosen = pool.get(random.nextInt(pool.size()));
        } while (pool.size() > 1 && chosen.equals(lastTask));
        final Task finalTask = chosen;

        state = State.SPINNING;
        runSpinFrame(0, finalTask);
        return null;
    }

    private void runSpinFrame(int frame, Task finalTask) {
        if (state != State.SPINNING) return;

        if (frame >= spinFrames) {
            revealAndStart(finalTask);
            return;
        }
        Task shown = pool.get(random.nextInt(pool.size()));
        Title title = Title.title(
                Component.text(shown.name(), NamedTextColor.YELLOW),
                Component.text("Spinning...", NamedTextColor.GRAY),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1500), Duration.ZERO));
        // Pitch rises as the wheel slows down
        float pitch = 0.8f + (frame / (float) spinFrames) * 1.0f;
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(title);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, pitch);
        }
        // Delay grows each frame, so the spin slows down like a real wheel
        long delay = 2L + (long) (frame * frame) / 40L;
        spinTask = Bukkit.getScheduler().runTaskLater(plugin, () -> runSpinFrame(frame + 1, finalTask), delay);
    }

    private void revealAndStart(Task task) {
        current = task;
        lastTask = task;
        progress.clear();
        baseline.clear();
        armed.clear();

        for (Player p : participants()) {
            if (task.type() == TaskType.OBTAIN) baseline.put(p.getUniqueId(), countItems(p, task));
        }

        Title title = Title.title(
                Component.text(task.name(), NamedTextColor.GREEN, TextDecoration.BOLD),
                Component.text("GO! First to finish wins - everyone else drinks", NamedTextColor.WHITE),
                Title.Times.times(Duration.ofMillis(100), Duration.ofSeconds(3), Duration.ofMillis(500)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(title);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            p.showBossBar(bossBar);
        }
        broadcast(Component.text("New task: ", NamedTextColor.GOLD)
                .append(Component.text(task.name(), NamedTextColor.YELLOW, TextDecoration.BOLD))
                .append(Component.text(" (" + formatTime(roundSeconds) + ")", NamedTextColor.GRAY)));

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
        bossBar.name(Component.text(current.name(), NamedTextColor.WHITE, TextDecoration.BOLD)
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
        endRound();

        wins.merge(winner.getUniqueId(), 1, Integer::sum);
        broadcast(Component.text(winner.getName(), NamedTextColor.GREEN, TextDecoration.BOLD)
                .append(Component.text(" finished \"" + task.name() + "\" first! Everyone else drinks!", NamedTextColor.GOLD)));

        winner.showTitle(Title.title(
                Component.text("YOU WIN!", NamedTextColor.GREEN, TextDecoration.BOLD),
                Component.text("Everyone else drinks", NamedTextColor.WHITE)));
        winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);

        for (Player p : participants()) {
            if (p.equals(winner)) continue;
            giveDrink(p, Component.text(winner.getName() + " beat you to it", NamedTextColor.GRAY));
        }
    }

    private void timeout() {
        if (state != State.ACTIVE) return;
        Task task = current;
        endRound();
        if (timeoutEveryoneDrinks) {
            broadcast(Component.text("Time's up! Nobody finished \"" + task.name() + "\" - EVERYONE drinks!", NamedTextColor.RED));
            for (Player p : participants()) {
                giveDrink(p, Component.text("Nobody finished in time", NamedTextColor.GRAY));
            }
        } else {
            broadcast(Component.text("Time's up! Nobody finished \"" + task.name() + "\".", NamedTextColor.YELLOW));
        }
    }

    private void giveDrink(Player p, Component reason) {
        UUID id = p.getUniqueId();
        int had = drinks.getOrDefault(id, 0);
        if (drinkCap > 0 && had >= drinkCap) {
            p.showTitle(Title.title(
                    Component.text("WATER BREAK", NamedTextColor.AQUA, TextDecoration.BOLD),
                    Component.text("You've hit the drink cap - have water instead", NamedTextColor.WHITE)));
            p.playSound(p.getLocation(), Sound.ITEM_BUCKET_FILL, 1f, 1f);
            return;
        }
        drinks.put(id, had + 1);
        refreshScore(p);
        p.showTitle(Title.title(Component.text("DRINK!", NamedTextColor.RED, TextDecoration.BOLD), reason));
        p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1f, 1f);
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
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
            if (state == State.IDLE && !participants().isEmpty()) spin();
        }, ticks, ticks);
        if (announce) {
            broadcast(Component.text("Auto-spin: a new task every " + minutes + " min (when no round is running).", NamedTextColor.GOLD));
        }
    }

    // --------------------------------------------------------------- scores

    public void sendScores(org.bukkit.command.CommandSender to) {
        if (drinks.isEmpty() && wins.isEmpty()) {
            to.sendMessage(Component.text("No scores yet - /drink spin to start!", NamedTextColor.GRAY));
            return;
        }
        to.sendMessage(Component.text("--- DrinkCraft scores ---", NamedTextColor.GOLD, TextDecoration.BOLD));
        Set<UUID> all = new HashSet<>(drinks.keySet());
        all.addAll(wins.keySet());
        all.stream()
                .sorted(Comparator.comparingInt((UUID u) -> wins.getOrDefault(u, 0)).reversed())
                .forEach(u -> to.sendMessage(Component.text(names.getOrDefault(u, "?"), NamedTextColor.YELLOW)
                        .append(Component.text("  wins: " + wins.getOrDefault(u, 0)
                                + "   drinks: " + drinks.getOrDefault(u, 0), NamedTextColor.WHITE))));
    }

    public void resetScores() {
        drinks.clear();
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
