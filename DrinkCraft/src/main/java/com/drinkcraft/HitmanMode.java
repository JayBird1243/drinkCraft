package com.drinkcraft;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Hitman round: players form a secret ring, each hunting the next.
 * Everyone gets a tracking compass + an on-screen arrow to their target.
 * First to kill THEIR OWN target wins.
 *
 * The chase: sprinting TOWARDS your target makes you faster the further away they are
 * (running away doesn't), dropping off at close range so the fight itself is fair,
 * a radar pulse makes everyone glow through walls every so often, and you hear a
 * heartbeat when your own hunter is near. An optional shrinking zone is off by default.
 */
public final class HitmanMode {

    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    private final DrinkCraft plugin;
    private final NamespacedKey compassKey;
    private final Random random = new Random();
    private final Map<UUID, UUID> targets = new HashMap<>(); // hunter -> target

    // Settings (from config)
    private boolean teleport = false;
    private int minDistance = 40;
    private int radius = 120;
    private boolean zoneEnabled = false;
    private int zoneMinRadius = 25;
    private int zoneShrinkSeconds = 300;
    private int pulseSeconds = 30;
    private boolean speedBoost = true;
    private int fightRange = 15;       // closer than this: no boost, fair fight
    private int speed2Distance = 50;   // further than this: Speed II
    private int speed3Distance = 100;  // further than this: Speed III
    private int heartbeatRange = 25;

    // Zone state
    private World zoneWorld;
    private double zoneX, zoneZ;
    private double zoneStartRadius;
    private long startedAt;
    private long nextPulseAt;
    private WorldBorder border;
    private int tickCount;

    public HitmanMode(DrinkCraft plugin) {
        this.plugin = plugin;
        this.compassKey = new NamespacedKey(plugin, "hitman_compass");
    }

    public void configure(boolean teleport, int minDistance, int radius, boolean zone, int zoneMinRadius,
                          int zoneShrinkSeconds, int pulseSeconds, boolean speedBoost,
                          int fightRange, int speed2Distance, int speed3Distance, int heartbeatRange) {
        this.speedBoost = speedBoost;
        this.fightRange = Math.max(0, fightRange);
        this.speed2Distance = Math.max(this.fightRange, speed2Distance);
        this.speed3Distance = Math.max(this.speed2Distance, speed3Distance);
        this.teleport = teleport;
        this.minDistance = Math.max(0, minDistance);
        this.radius = Math.max(10, radius);
        this.zoneEnabled = zone;
        this.zoneMinRadius = Math.max(8, zoneMinRadius);
        this.zoneShrinkSeconds = Math.max(10, zoneShrinkSeconds);
        this.pulseSeconds = Math.max(0, pulseSeconds);
        this.heartbeatRange = Math.max(0, heartbeatRange);
    }

    // ---------------------------------------------------------------- start

    /**
     * Start with the players already in ring order: each one hunts the next.
     * Returns false if there aren't enough players.
     */
    public boolean start(List<Player> ring) {
        cleanup();
        if (ring.size() < 2) return false;
        for (int i = 0; i < ring.size(); i++) {
            targets.put(ring.get(i).getUniqueId(), ring.get((i + 1) % ring.size()).getUniqueId());
        }
        zoneWorld = null;
        if (teleport) {
            Location center = scatter(ring);
            if (zoneEnabled) startZone(center, ring);
        }
        startedAt = System.currentTimeMillis();
        nextPulseAt = startedAt + pulseSeconds * 1000L;
        tickCount = 0;
        for (Player p : ring) {
            giveCompass(p);
            announceTarget(p, "Your target: ");
        }
        return true;
    }

    // -------------------------------------------------------------- scatter

    /**
     * Teleport everyone to random safe surface spots within {@code radius} blocks of
     * one of the players, at least {@code minDistance} apart. Returns the centre.
     */
    private Location scatter(List<Player> players) {
        List<Player> overworld = new ArrayList<>();
        for (Player p : players) {
            if (p.getWorld().getEnvironment() == World.Environment.NORMAL) overworld.add(p);
        }
        Location center = !overworld.isEmpty()
                ? overworld.get(random.nextInt(overworld.size())).getLocation()
                : Bukkit.getWorlds().get(0).getSpawnLocation();
        World world = center.getWorld();

        List<Location> placed = new ArrayList<>();
        for (Player p : players) {
            double minSep = minDistance;
            Location spot = null;
            for (int attempt = 0; attempt < 300 && spot == null; attempt++) {
                if (attempt > 0 && attempt % 100 == 0) minSep *= 0.75; // crowded? relax a little
                Location cand = randomSpot(world, center.getX(), center.getZ(), radius);
                if (cand == null) continue;
                boolean farEnough = true;
                for (Location o : placed) {
                    double dx = o.getX() - cand.getX(), dz = o.getZ() - cand.getZ();
                    if (dx * dx + dz * dz < minSep * minSep) {
                        farEnough = false;
                        break;
                    }
                }
                if (farEnough) spot = cand;
            }
            if (spot == null) spot = safeSurfaceOr(world, center);
            placed.add(spot);
            send(p, spot);
        }
        return center;
    }

    private void send(Player p, Location spot) {
        spot.setYaw(random.nextFloat() * 360f);
        p.setFallDistance(0);
        p.teleport(spot);
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 30, 0, false, false, false));
        p.playSound(spot, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.8f);
    }

    private Location randomSpot(World w, double cx, double cz, double r) {
        double angle = random.nextDouble() * Math.PI * 2;
        double d = Math.sqrt(random.nextDouble()) * r;
        return safeSurface(w, (int) Math.floor(cx + Math.cos(angle) * d), (int) Math.floor(cz + Math.sin(angle) * d));
    }

    /** Standing spot on top of the highest block, or null if it's water/lava/leaves/cactus etc. */
    static Location safeSurface(World w, int x, int z) {
        Block top = w.getHighestBlockAt(x, z);
        if (top.getY() <= w.getMinHeight() || top.isLiquid()) return null;
        String key = top.getType().getKey().getKey();
        if (key.endsWith("_leaves") || key.equals("cactus") || key.equals("magma_block")
                || key.equals("powder_snow") || key.contains("fire") || key.equals("sweet_berry_bush")) {
            return null;
        }
        return new Location(w, x + 0.5, top.getY() + 1, z + 0.5);
    }

    private static Location safeSurfaceOr(World w, Location fallback) {
        Location l = safeSurface(w, fallback.getBlockX(), fallback.getBlockZ());
        return l != null ? l : fallback.clone();
    }

    // ----------------------------------------------------------------- zone

    private void startZone(Location center, List<Player> players) {
        zoneWorld = center.getWorld();
        zoneX = center.getX();
        zoneZ = center.getZ();
        zoneStartRadius = radius + 20;
        try {
            border = Bukkit.createWorldBorder();
            border.setCenter(zoneX, zoneZ);
            border.setSize(zoneStartRadius * 2);
            border.setWarningDistance(4);
            for (Player p : players) p.setWorldBorder(border);
        } catch (Throwable t) {
            border = null; // no visible wall on this server version - the zone still works
        }
        Bukkit.broadcast(Component.text("[Hitman] ", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .append(Component.text("The hunting zone is closing in. Stay inside the red wall - leave it and you take damage.",
                        NamedTextColor.GRAY)));
    }

    private double zoneRadius() {
        double f = Math.min(1.0, (System.currentTimeMillis() - startedAt) / (zoneShrinkSeconds * 1000.0));
        return zoneStartRadius + (zoneMinRadius - zoneStartRadius) * f;
    }

    private boolean zoneActive() {
        return zoneWorld != null;
    }

    /** The game was paused for this long: push the clocks back. */
    public void shift(long ms) {
        startedAt += ms;
        nextPulseAt += ms;
    }

    /** A safe spot inside the current zone (used when someone respawns or leaves the dimension). */
    private Location spotInZone() {
        double r = zoneRadius() * 0.8;
        for (int i = 0; i < 60; i++) {
            Location l = randomSpot(zoneWorld, zoneX, zoneZ, r);
            if (l != null) return l;
        }
        return safeSurfaceOr(zoneWorld, new Location(zoneWorld, zoneX, 64, zoneZ));
    }

    /** Where a hunter should respawn during a round (inside the zone), or null. */
    public Location respawnSpot(Player p) {
        return isHunter(p) && zoneActive() ? spotInZone() : null;
    }

    // -------------------------------------------------------------- queries

    private void announceTarget(Player hunter, String prefix) {
        Player t = target(hunter);
        if (t == null) return;
        hunter.showTitle(Effects.small(
                Component.text("☠ HITMAN ☠", NamedTextColor.DARK_RED, TextDecoration.BOLD),
                Component.text(prefix, NamedTextColor.WHITE).append(Component.text(t.getName(), NamedTextColor.RED, TextDecoration.BOLD)),
                Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(4), Duration.ofSeconds(1))));
        hunter.playSound(hunter.getLocation(), Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.7f, 1f);
        hunter.sendMessage(Component.text("[Hitman] ", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .append(Component.text(prefix, NamedTextColor.GRAY))
                .append(Component.text(t.getName(), NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.text(". Someone is also hunting you...", NamedTextColor.GRAY)));
    }

    public Player target(Player hunter) {
        UUID t = targets.get(hunter.getUniqueId());
        return t == null ? null : Bukkit.getPlayer(t);
    }

    public boolean isTarget(Player hunter, Player victim) {
        return victim.getUniqueId().equals(targets.get(hunter.getUniqueId()));
    }

    public boolean isHunter(Player p) {
        return targets.containsKey(p.getUniqueId());
    }

    public boolean isCompass(ItemStack item) {
        if (item == null || item.getType() != Material.COMPASS || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(compassKey, PersistentDataType.BYTE);
    }

    // ------------------------------------------------------------- tracking

    /** Called every half-second: zone, radar pulse, compasses, arrows, heartbeat, hunter speed. */
    public void update() {
        tickCount++;
        long now = System.currentTimeMillis();

        // ---- Zone: keep the wall moving, punish anyone outside, pull back anyone in another dimension
        double zr = 0;
        if (zoneActive()) {
            zr = zoneRadius();
            if (border != null) border.setSize(Math.max(2, zr * 2));
            for (UUID id : targets.keySet()) {
                Player p = Bukkit.getPlayer(id);
                if (p == null || p.isDead()) continue;
                if (!p.getWorld().equals(zoneWorld)) {
                    send(p, spotInZone());
                    p.sendMessage(Component.text("[Hitman] No leaving the hunt - you've been pulled back into the zone.", NamedTextColor.RED));
                    continue;
                }
                double dx = p.getLocation().getX() - zoneX, dz = p.getLocation().getZ() - zoneZ;
                if (dx * dx + dz * dz > zr * zr) {
                    p.showTitle(Effects.small(Component.empty(),
                            Component.text("OUTSIDE THE ZONE - get back in!", NamedTextColor.RED, TextDecoration.BOLD),
                            Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ZERO)));
                    if (tickCount % 2 == 0) p.damage(2.0); // a heart a second
                }
            }
        }

        // ---- Radar pulse: everyone glows through walls for a few seconds
        if (pulseSeconds > 0 && now >= nextPulseAt) {
            nextPulseAt = now + pulseSeconds * 1000L;
            for (UUID id : targets.keySet()) {
                Player p = Bukkit.getPlayer(id);
                if (p == null) continue;
                p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 80, 0, false, false, false));
                p.playSound(p.getLocation(), Sound.BLOCK_BELL_RESONATE, 0.8f, 1.2f);
            }
        }

        // ---- Who is hunting whom, and how close
        Map<UUID, Double> hunterDistance = new HashMap<>(); // target -> distance to their hunter
        for (Map.Entry<UUID, UUID> e : targets.entrySet()) {
            Player hunter = Bukkit.getPlayer(e.getKey());
            Player target = Bukkit.getPlayer(e.getValue());
            if (hunter == null || target == null || hunter.isDead() || target.isDead()) continue;
            if (!hunter.getWorld().equals(target.getWorld())) continue;
            hunterDistance.put(e.getValue(), hunter.getLocation().distance(target.getLocation()));
        }

        for (Map.Entry<UUID, UUID> e : targets.entrySet()) {
            Player hunter = Bukkit.getPlayer(e.getKey());
            Player target = Bukkit.getPlayer(e.getValue());
            if (hunter == null || target == null || hunter.isDead()) continue;

            Component bar = Component.text("Target: ", NamedTextColor.GRAY)
                    .append(Component.text(target.getName(), NamedTextColor.RED, TextDecoration.BOLD));
            if (!hunter.getWorld().equals(target.getWorld())) {
                bar = bar.append(Component.text("  is in " + worldName(target.getWorld()), NamedTextColor.YELLOW));
            } else {
                Location tl = target.getLocation();
                hunter.setCompassTarget(tl); // normal compasses point here (Overworld)
                Location hl = hunter.getLocation();
                double dist = hl.distance(tl);
                double dy = tl.getY() - hl.getY();
                String vertical = dy > 8 ? " ▲" : dy < -8 ? " ▼" : "";
                bar = bar.append(Component.text("  " + arrow(hl, tl) + " " + (int) dist + "m" + vertical,
                        NamedTextColor.WHITE, TextDecoration.BOLD));
                // The chase: sprint TOWARDS your target and you get faster - the further away, the faster.
                // Once you're close it drops off so the fight itself is fair. Running away gives nothing.
                int level = speedBoost ? speedLevel(dist, fightRange, speed2Distance, speed3Distance) : 0;
                if (chaseSpeed(hunter, hl, tl, level, 35)) {
                    bar = bar.append(Component.text("  » SPEED " + "I".repeat(level), NamedTextColor.AQUA, TextDecoration.BOLD));
                } else {
                    if (speedBoost && dist <= fightRange) {
                        bar = bar.append(Component.text("  ⚔ FIGHT", NamedTextColor.GOLD, TextDecoration.BOLD));
                    }
                }
            }

            // Your own hunter is near: heartbeat, faster as they get closer
            Double mine = hunterDistance.get(e.getKey());
            if (heartbeatRange > 0 && mine != null && mine <= heartbeatRange) {
                boolean veryClose = mine <= heartbeatRange / 2.5;
                if (veryClose || tickCount % 2 == 0) {
                    hunter.playSound(hunter.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1f, veryClose ? 1.3f : 0.9f);
                }
                bar = bar.append(Component.text(veryClose ? "   ⚠ YOUR HUNTER IS RIGHT HERE" : "   ⚠ your hunter is close",
                        NamedTextColor.DARK_RED, TextDecoration.BOLD));
            }
            hunter.sendActionBar(bar);
        }
    }

    /** Chase speed for this distance: 0 inside fight range, then I / II / III the further away. */
    static int speedLevel(double dist, int fightRange, int speed2Distance, int speed3Distance) {
        if (dist <= fightRange) return 0;
        if (dist > speed3Distance) return 3;
        if (dist > speed2Distance) return 2;
        return 1;
    }

    /**
     * The chase boost (also used by story mode's catch-up speed): sprinting at {@code to}, within
     * {@code maxYaw} degrees, gives a short hidden Speed {@code level} that is topped up every half-second;
     * anything else drops it straight away. Returns whether the boost is on.
     */
    static boolean chaseSpeed(Player p, Location from, Location to, int level, double maxYaw) {
        if (level > 0 && p.isSprinting() && Math.abs(yawDiff(from, to)) <= maxYaw) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 30, level - 1, false, false, false));
            return true;
        }
        dropChaseSpeed(p);
        return false;
    }

    /** Take away the chase boost straight away (leaves longer speed effects, like Zoomies, alone). */
    static void dropChaseSpeed(Player p) {
        PotionEffect e = p.getPotionEffect(PotionEffectType.SPEED);
        if (e != null && e.getDuration() <= 30 && !e.hasParticles()) p.removePotionEffect(PotionEffectType.SPEED);
    }

    /** Degrees between where {@code from} is facing and the direction of {@code to}: -180..180, + = to the right. */
    static double yawDiff(Location from, Location to) {
        Vector d = to.toVector().subtract(from.toVector());
        double targetYaw = Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); // MC yaw: 0 = south, 90 = west
        return ((targetYaw - from.getYaw()) % 360 + 540) % 360 - 180;
    }

    /** Arrow relative to where the hunter is looking (works in every dimension). */
    static String arrow(Location from, Location to) {
        int idx = (int) Math.round(yawDiff(from, to) / 45.0);
        return ARROWS[((idx % 8) + 8) % 8];
    }

    static String worldName(World w) {
        return switch (w.getEnvironment()) {
            case NETHER -> "the Nether";
            case THE_END -> "the End";
            default -> "the Overworld";
        };
    }

    // ------------------------------------------------------------ compasses

    public void giveCompass(Player p) {
        ItemStack compass = new ItemStack(Material.COMPASS);
        ItemMeta meta = compass.getItemMeta();
        meta.displayName(Component.text("Hitman Compass", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Points at your target.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Follow the arrow on screen too.", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false)));
        meta.getPersistentDataContainer().set(compassKey, PersistentDataType.BYTE, (byte) 1);
        compass.setItemMeta(meta);
        if (!p.getInventory().addItem(compass).isEmpty()) {
            p.sendMessage(Component.text("[Hitman] Inventory full - no compass, follow the on-screen arrow!", NamedTextColor.RED));
        }
    }

    private boolean hasCompass(Player p) {
        for (ItemStack i : p.getInventory().getContents()) {
            if (isCompass(i)) return true;
        }
        return false;
    }

    private void removeCompasses(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isCompass(contents[i])) inv.setItem(i, null);
        }
        if (isCompass(p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    /** After respawning: give the compass back and put the zone wall back up. */
    public void onRespawn(Player p) {
        if (!isHunter(p)) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!isHunter(p) || !p.isOnline()) return;
            if (!hasCompass(p)) giveCompass(p);
            if (border != null) p.setWorldBorder(border);
        }, 2L);
    }

    // ---------------------------------------------------------- leaving

    /**
     * A player left: whoever was hunting them inherits their target.
     * Returns false if there's no longer a valid round (fewer than 2 players).
     */
    public boolean onQuit(Player quitter) {
        UUID q = quitter.getUniqueId();
        if (!targets.containsKey(q) && !targets.containsValue(q)) return true;
        UUID inherited = targets.remove(q);
        removeCompasses(quitter);
        if (border != null) quitter.setWorldBorder(null);

        UUID hunterId = null;
        for (Map.Entry<UUID, UUID> e : targets.entrySet()) {
            if (e.getValue().equals(q)) {
                hunterId = e.getKey();
                break;
            }
        }
        if (hunterId != null) {
            if (inherited == null || inherited.equals(hunterId)) {
                targets.remove(hunterId);
            } else {
                targets.put(hunterId, inherited);
                Player hunter = Bukkit.getPlayer(hunterId);
                if (hunter != null) announceTarget(hunter, quitter.getName() + " left. New target: ");
            }
        }
        return targets.size() >= 2;
    }

    // -------------------------------------------------------------- cleanup

    public void cleanup() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            removeCompasses(p);
            if (targets.containsKey(p.getUniqueId())) {
                p.setCompassTarget(p.getWorld().getSpawnLocation());
                p.removePotionEffect(PotionEffectType.GLOWING);
                dropChaseSpeed(p);
                if (border != null) p.setWorldBorder(null);
            }
        }
        targets.clear();
        zoneWorld = null;
        border = null;
    }
}
