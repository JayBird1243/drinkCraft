package com.drinkcraft;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks everyone's progress on one task. The normal round and the background
 * legendary each get their own Challenge, so both can run at the same time.
 */
public final class Challenge {

    private final Task task;
    private final Map<UUID, Integer> progress = new HashMap<>();   // event-task counters
    private final Map<UUID, Integer> baseline = new HashMap<>();   // OBTAIN: items held at start
    private final Map<UUID, Map<String, Integer>> typeBaseline = new HashMap<>(); // STACK: per-item counts at start
    private final Set<UUID> armed = new HashSet<>();               // status tasks: seen NOT meeting it yet
    private final Map<UUID, Location> startLocs = new HashMap<>(); // TRAVEL: where you were at start

    /**
     * Teams: the team a player counts for ("RED"/"BLUE"), or null to count alone. Set by the GameManager.
     * With a team, counting tasks add up across the whole team.
     */
    public static java.util.function.Function<Player, String> teamOf = p -> null;
    /** Teams: the online players on that team. */
    public static java.util.function.Function<String, List<Player>> membersOf = t -> List.of();
    /** Story "team: all": the whole team has to do it. Asked once, when the Challenge is made. */
    public static java.util.function.Predicate<Task> teamAllOf = t -> false;
    /** TEAM_TRAVEL: how close (blocks) every teammate has to stay. Set from story.together-distance. */
    public static int togetherDistance = 5;

    private final boolean teamAll;
    private final Map<UUID, Integer> contributed = new HashMap<>(); // team: all: what each player put in
    private final Map<UUID, Location> teamLast = new HashMap<>();   // TEAM_TRAVEL: the team's middle at the last poll
    private final Map<UUID, Double> teamTravelled = new HashMap<>(); // TEAM_TRAVEL: blocks travelled together

    private static UUID key(Player p) {
        String team = teamOf.apply(p);
        return team == null ? p.getUniqueId() : UUID.nameUUIDFromBytes(("team:" + team).getBytes());
    }

    /** Everyone whose items count together with this player (just them, outside Teams). */
    private static List<Player> group(Player p) {
        String team = teamOf.apply(p);
        if (team == null) return List.of(p);
        List<Player> m = membersOf.apply(team);
        return m.isEmpty() ? List.of(p) : m;
    }

    private static void progressBar(Player p, Component text) {
        for (Player m : group(p)) m.sendActionBar(text);
    }

    public Challenge(Task task, Collection<Player> players) {
        this.task = task;
        this.teamAll = teamAllOf.test(task);
        for (Player p : players) {
            if (task.type() == TaskType.OBTAIN) baseline.put(p.getUniqueId(), countItems(p));
            if (task.type() == TaskType.STACK) typeBaseline.put(p.getUniqueId(), countByType(p));
            if (task.type() == TaskType.TRAVEL) startLocs.put(p.getUniqueId(), p.getLocation());
        }
    }

    public Task task() {
        return task;
    }

    /**
     * Story legendaries: count everyone as already seen NOT meeting it, so a status task
     * (e.g. "stand inside a fortress") is won on the next poll by whoever is already there.
     */
    public void armAll(Collection<Player> players) {
        for (Player p : players) {
            armed.add(p.getUniqueId());
            armed.add(key(p)); // (the whole team, for team: all)
        }
    }

    /** team: all with 2+ teammates online: does the whole team have to do it? (Solo / FFA: no.) */
    private boolean wholeTeam(Player p) {
        return teamAll && teamOf.apply(p) != null && group(p).size() > 1;
    }

    /** team: all: the online teammates who haven't put anything in yet (empty = everyone has). */
    private List<Player> notContributed(Player p) {
        List<Player> out = new java.util.ArrayList<>();
        for (Player m : group(p)) if (contributed.getOrDefault(m.getUniqueId(), 0) < 1) out.add(m);
        return out;
    }

    private static String names(List<Player> ps) {
        StringBuilder sb = new StringBuilder();
        for (Player m : ps) sb.append(sb.length() == 0 ? "" : ", ").append(m.getName());
        return sb.toString();
    }

    /**
     * An event happened. {@code alt} is an extra id that can also match the target
     * exactly (e.g. "hostile" for any hostile mob). Returns true if this finished it.
     */
    public boolean handle(Player p, TaskType type, String id, String alt, int count, boolean showProgress) {
        if (task.type() != type) return false;
        if (type == TaskType.MINE_SET) return handleSet(p, id, showProgress);
        boolean match = task.matches(id) || (alt != null && alt.equals(task.target()));
        if (!match) return false;
        int now = progress.merge(key(p), count, Integer::sum);
        if (wholeTeam(p)) {
            // team: all - the team total has to get there AND everyone online has to have chipped in
            contributed.merge(p.getUniqueId(), count, Integer::sum);
            List<Player> waiting = notContributed(p);
            if (now >= task.amount() && waiting.isEmpty()) return true;
            if (showProgress) {
                progressBar(p, Component.text(task.name() + ": " + Math.min(now, task.amount()) + "/" + task.amount()
                        + (waiting.isEmpty() ? "" : "  (still needed from: " + names(waiting) + ")"), NamedTextColor.AQUA));
            }
            return false;
        }
        if (now >= task.amount()) return true;
        if (showProgress) {
            progressBar(p, Component.text(task.name() + ": " + now + "/" + task.amount(), NamedTextColor.AQUA));
        }
        return false;
    }

    private final Map<UUID, Set<Integer>> setProgress = new HashMap<>(); // MINE_SET: which parts each player has

    /** MINE_SET: a block was mined - tick off the part of the list it matches. */
    private boolean handleSet(Player p, String id, boolean showProgress) {
        String[] parts = task.target().split(",");
        int hit = -1;
        for (int i = 0; i < parts.length && hit < 0; i++) {
            for (String alt : parts[i].trim().split("/")) {
                if (Task.matchPattern(alt.trim(), id)) {
                    hit = i;
                    break;
                }
            }
        }
        if (hit < 0) return false;
        Set<Integer> done = setProgress.computeIfAbsent(key(p), k -> new HashSet<>());
        if (wholeTeam(p)) {
            // team: all - any matching block counts as chipping in, even a part the team already has
            contributed.merge(p.getUniqueId(), 1, Integer::sum);
            done.add(hit);
            return done.size() >= parts.length && notContributed(p).isEmpty();
        }
        if (!done.add(hit)) return false; // already had that one
        if (done.size() >= parts.length) return true;
        if (showProgress) {
            p.sendActionBar(Component.text(task.name() + ": " + done.size() + "/" + parts.length, NamedTextColor.AQUA));
        }
        return false;
    }

    /** Polled every half-second. Returns true if this player has finished it. */
    public boolean checkPolled(Player p) {
        UUID id = p.getUniqueId();
        switch (task.type()) {
            case OBTAIN -> {
                // In Teams, what every teammate has gathered since the start adds up
                int gained = 0;
                for (Player m : group(p)) {
                    int have = countItems(m);
                    Integer base = baseline.get(m.getUniqueId());
                    if (base == null) { // joined after the start
                        baseline.put(m.getUniqueId(), have);
                        continue;
                    }
                    gained += have - base;
                    if (have - base > 0) contributed.put(m.getUniqueId(), have - base);
                    else contributed.remove(m.getUniqueId());
                }
                if (wholeTeam(p)) {
                    // team: all - the team total, and every online member has to have gathered at least one
                    List<Player> waiting = notContributed(p);
                    if (gained >= task.amount() && waiting.isEmpty()) return true;
                    if (gained > 0) {
                        progressBar(p, Component.text(task.name() + ": " + Math.min(gained, task.amount()) + "/" + task.amount()
                                + (waiting.isEmpty() ? " (team)" : "  (still needed from: " + names(waiting) + ")"), NamedTextColor.AQUA));
                    }
                    return false;
                }
                if (gained >= task.amount()) return true;
                if (gained > 0 && group(p).size() > 1) {
                    progressBar(p, Component.text(task.name() + ": " + gained + "/" + task.amount() + " (team)", NamedTextColor.AQUA));
                }
                return false;
            }
            case ENTER_NETHER, ENTER_END, REACH_Y_BELOW, REACH_Y_ABOVE, STAND_ON, ON_FIRE, RIDE, WEAR,
                 HEALTH_BELOW, LEVEL, STRUCTURE -> {
                if (wholeTeam(p)) {
                    // team: all - every online teammate at the same poll (armed once they weren't all there)
                    boolean all = true;
                    for (Player m : group(p)) {
                        if (!statusMeets(m)) {
                            all = false;
                            break;
                        }
                    }
                    return armedCheck(key(p), all);
                }
                return armedCheck(id, statusMeets(p));
            }
            case TRAVEL -> {
                if (wholeTeam(p)) {
                    boolean all = true;
                    for (Player m : group(p)) if (!travelled(m)) all = false; // (every member's start is kept up to date)
                    return all;
                }
                return travelled(p);
            }
            case TEAM_TRAVEL -> {
                return teamTravel(p);
            }
            case STACK -> {
                // <amount> more of any ONE item than you had when the task started
                Map<String, Integer> gains = new HashMap<>();
                for (Player m : group(p)) {
                    Map<String, Integer> now = countByType(m);
                    Map<String, Integer> base = typeBaseline.get(m.getUniqueId());
                    if (base == null) { // joined after the start
                        typeBaseline.put(m.getUniqueId(), now);
                        continue;
                    }
                    for (Map.Entry<String, Integer> e : now.entrySet()) {
                        gains.merge(e.getKey(), e.getValue() - base.getOrDefault(e.getKey(), 0), Integer::sum);
                    }
                }
                int best = 0;
                String bestItem = null;
                for (Map.Entry<String, Integer> e : gains.entrySet()) {
                    int gained = e.getValue();
                    if (gained >= task.amount()) return true;
                    if (gained > best) {
                        best = gained;
                        bestItem = e.getKey();
                    }
                }
                if (best > 0) {
                    progressBar(p, Component.text(task.name() + ": " + best + "/" + task.amount()
                            + " " + bestItem.replace('_', ' '), NamedTextColor.AQUA));
                }
                return false;
            }
            case COLLECT_SET -> {
                // e.g. one of every ore: each comma-separated part needs at least one matching item
                java.util.Set<String> have = groupTypes(p);
                String[] parts = task.target().split(",");
                int got = 0;
                for (String part : parts) {
                    boolean found = false;
                    for (String alt : part.trim().split("/")) {
                        for (String k : have) {
                            if (Task.matchPattern(alt.trim(), k)) {
                                found = true;
                                break;
                            }
                        }
                        if (found) break;
                    }
                    if (found) got++;
                }
                if (got > 0 && got < parts.length) {
                    progressBar(p, Component.text(task.name() + ": " + got + "/" + parts.length, NamedTextColor.AQUA));
                }
                return got >= parts.length;
            }
            case UNIQUE -> {
                // With a target (e.g. "*_wool"), only matching kinds count: 12 colours of wool
                int kinds = 0;
                for (String k : groupTypes(p)) if (task.matches(k)) kinds++;
                boolean meets = kinds >= task.amount();
                if (!meets) {
                    progressBar(p, Component.text(task.name() + ": " + kinds + "/" + task.amount()
                            + " different", NamedTextColor.AQUA));
                }
                return armedCheck(group(p).size() > 1 ? key(p) : id, meets);
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * Status tasks only count once a player has been seen NOT meeting the
     * condition, so whoever's already in the Nether / already wearing the armour
     * at the start has to leave and come back.
     */
    private boolean armedCheck(UUID id, boolean meets) {
        if (!meets) {
            armed.add(id);
            return false;
        }
        return armed.contains(id);
    }

    /** Status tasks: does this player meet the condition right now? */
    private boolean statusMeets(Player p) {
        return switch (task.type()) {
            case ENTER_NETHER -> p.getWorld().getEnvironment() == World.Environment.NETHER;
            case ENTER_END -> p.getWorld().getEnvironment() == World.Environment.THE_END;
            case REACH_Y_BELOW -> p.getLocation().getY() < task.amount();
            case REACH_Y_ABOVE -> p.getLocation().getY() > task.amount();
            case STAND_ON -> {
                Block below = p.getLocation().subtract(0, 0.1, 0).getBlock();
                yield task.matches(below.getType().getKey().getKey());
            }
            case ON_FIRE -> p.getFireTicks() > 0;
            case RIDE -> {
                Entity v = p.getVehicle();
                yield v != null && task.matches(v.getType().getKey().getKey());
            }
            case WEAR -> {
                int worn = 0;
                for (ItemStack piece : p.getInventory().getArmorContents()) {
                    if (piece != null && !piece.getType().isAir() && task.matches(piece.getType().getKey().getKey())) worn++;
                }
                yield worn >= task.amount();
            }
            case HEALTH_BELOW -> p.getHealth() <= task.amount() * 2.0;
            case LEVEL -> p.getLevel() >= task.amount();
            case STRUCTURE -> inStructure(p.getLocation(), task.target());
            default -> false;
        };
    }

    /** TRAVEL: has this player moved <amount> blocks (horizontally) from where they started? */
    private boolean travelled(Player p) {
        UUID id = p.getUniqueId();
        Location start = startLocs.get(id);
        Location now = p.getLocation();
        if (start == null || !start.getWorld().equals(now.getWorld())) {
            startLocs.put(id, now); // joined late or changed dimension: count from here
            return false;
        }
        double dx = now.getX() - start.getX(), dz = now.getZ() - start.getZ();
        return (int) Math.sqrt(dx * dx + dz * dz) >= task.amount();
    }

    /**
     * TEAM_TRAVEL: the middle of the team moves, and it only counts while every online member is in one
     * world and within together-distance of each other. Split up and the count pauses (it isn't lost).
     * Called for every member each poll: the second call sees no movement, so nothing counts twice.
     */
    private boolean teamTravel(Player p) {
        UUID k = key(p);
        List<Player> team = group(p);
        World w = p.getWorld();
        double cx = 0, cz = 0;
        boolean together = true;
        for (Player m : team) {
            if (!m.getWorld().equals(w) || m.isDead()) {
                together = false;
                break;
            }
            cx += m.getLocation().getX();
            cz += m.getLocation().getZ();
        }
        if (together) {
            double max = (double) togetherDistance * togetherDistance;
            for (int i = 0; i < team.size() && together; i++) {
                for (int j = i + 1; j < team.size(); j++) {
                    if (team.get(i).getLocation().distanceSquared(team.get(j).getLocation()) > max) { // (same world, checked above)
                        together = false;
                        break;
                    }
                }
            }
        }
        double done = teamTravelled.getOrDefault(k, 0.0);
        if (!together) {
            teamLast.remove(k); // the gap while apart never counts
            progressBar(p, Component.text(task.name() + ": " + (int) done + "/" + task.amount()
                    + "  - stay together (within " + togetherDistance + " blocks)!", NamedTextColor.RED));
            return false;
        }
        Location mid = new Location(w, cx / team.size(), 0, cz / team.size());
        Location last = teamLast.put(k, mid);
        if (last != null && last.getWorld().equals(w)) {
            double step = Math.hypot(mid.getX() - last.getX(), mid.getZ() - last.getZ());
            if (step > 0.05 && step <= 30) { // more than 30 blocks in half a second is a teleport, not travel
                done += step;
                teamTravelled.put(k, done);
                if (done < task.amount()) {
                    progressBar(p, Component.text(task.name() + ": " + (int) done + "/" + task.amount(), NamedTextColor.AQUA));
                }
            }
        }
        return done >= task.amount();
    }

    /** Is this spot inside one of the pieces of a generated structure of this kind? */
    static boolean inStructure(Location l, String structureId) {
        try {
            org.bukkit.generator.structure.Structure st =
                    org.bukkit.Registry.STRUCTURE.get(org.bukkit.NamespacedKey.minecraft(structureId));
            if (st == null) return false;
            for (org.bukkit.generator.structure.GeneratedStructure gs : l.getChunk().getStructures(st)) {
                for (org.bukkit.generator.structure.StructurePiece piece : gs.getPieces()) {
                    if (piece.getBoundingBox().contains(l.getX(), l.getY(), l.getZ())) return true;
                }
            }
        } catch (Throwable ignored) {
            // structure lookups not supported on this server
        }
        return false;
    }

    /** Every item type held by this player and (in Teams) their teammates. */
    private static Set<String> groupTypes(Player p) {
        Set<String> all = new HashSet<>();
        for (Player m : group(p)) all.addAll(countByType(m).keySet());
        return all;
    }

    /** How many of each item type the player is holding (main inventory, hotbar, armour, off-hand). */
    private static Map<String, Integer> countByType(Player p) {
        Map<String, Integer> counts = new HashMap<>();
        for (ItemStack stack : p.getInventory().getContents()) {
            if (stack != null && !stack.getType().isAir()) {
                counts.merge(stack.getType().getKey().getKey(), stack.getAmount(), Integer::sum);
            }
        }
        return counts;
    }

    private int countItems(Player p) {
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
}
