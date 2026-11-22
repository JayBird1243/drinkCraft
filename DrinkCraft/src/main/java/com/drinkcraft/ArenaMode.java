package com.drinkcraft;

import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Arena: everyone is teleported into a tight ring and brawls to the death.
 * Keep-inventory is switched on for the fight, anyone who dies respawns back where
 * they were standing before it started, and the survivors are sent back at the end.
 * The game drinks by death order (first to die drinks the most).
 */
public final class ArenaMode {

    private final Random random = new Random();
    private final Map<UUID, Location> origin = new HashMap<>();        // where everyone was before the fight
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final List<UUID> deathOrder = new ArrayList<>();
    private final Map<UUID, Location> pendingReturn = new HashMap<>(); // dead, not respawned yet
    private final Map<World, Boolean> oldKeepInventory = new HashMap<>();
    private boolean started;

    public boolean started() {
        return started;
    }

    /** Teleport everyone into the ring and turn keep-inventory on. False if there aren't 2 players. */
    public boolean start(List<Player> players, int radius) {
        if (players.size() < 2) return false;
        origin.clear();
        alive.clear();
        deathOrder.clear();

        // Centre: on the surface next to a random player (preferring the Overworld)
        List<Player> overworld = new ArrayList<>();
        for (Player p : players) {
            if (p.getWorld().getEnvironment() == World.Environment.NORMAL) overworld.add(p);
        }
        // The arena is always at the world spawn
        Location center = Bukkit.getWorlds().get(0).getSpawnLocation();
        World w = center.getWorld();
        Location ground = HitmanMode.safeSurface(w, center.getBlockX(), center.getBlockZ());
        for (int i = 0; i < 40 && ground == null; i++) {
            ground = HitmanMode.safeSurface(w, center.getBlockX() + random.nextInt(31) - 15,
                    center.getBlockZ() + random.nextInt(31) - 15);
        }
        if (ground != null) center = ground;

        setKeepInventory(true);

        double offset = random.nextDouble() * Math.PI * 2;
        for (int i = 0; i < players.size(); i++) {
            Player p = players.get(i);
            origin.put(p.getUniqueId(), p.getLocation());
            alive.add(p.getUniqueId());

            double angle = offset + Math.PI * 2 * i / players.size();
            int x = (int) Math.floor(center.getX() + Math.cos(angle) * radius);
            int z = (int) Math.floor(center.getZ() + Math.sin(angle) * radius);
            Location spot = HitmanMode.safeSurface(w, x, z);
            if (spot == null || Math.abs(spot.getY() - center.getY()) > 8) spot = center.clone();
            // Face the middle
            double dx = center.getX() - spot.getX(), dz = center.getZ() - spot.getZ();
            spot.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
            spot.setPitch(0);
            p.setFallDistance(0);
            p.teleport(spot);
            p.playSound(spot, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.7f);
        }
        started = true;
        return true;
    }

    private void setKeepInventory(boolean on) {
        if (on) {
            oldKeepInventory.clear();
            for (World w : Bukkit.getWorlds()) {
                Boolean old = w.getGameRuleValue(GameRule.KEEP_INVENTORY);
                oldKeepInventory.put(w, old != null && old);
                w.setGameRule(GameRule.KEEP_INVENTORY, true);
            }
        } else {
            for (Map.Entry<World, Boolean> e : oldKeepInventory.entrySet()) {
                e.getKey().setGameRule(GameRule.KEEP_INVENTORY, e.getValue());
            }
            oldKeepInventory.clear();
        }
    }

    public boolean isAlive(Player p) {
        return started && alive.contains(p.getUniqueId());
    }

    public List<UUID> alive() {
        return new ArrayList<>(alive);
    }

    public List<UUID> deathOrder() {
        return new ArrayList<>(deathOrder);
    }

    /** A fighter died: they're out, and will respawn where they were before the fight. */
    public void onDeath(Player p) {
        if (!alive.remove(p.getUniqueId())) return;
        deathOrder.add(p.getUniqueId());
        Location back = origin.get(p.getUniqueId());
        if (back != null) pendingReturn.put(p.getUniqueId(), back);
    }

    /** A fighter left the server: they're out, but it doesn't count as a death. */
    public void onQuit(Player p) {
        if (alive.remove(p.getUniqueId())) {
            Location back = origin.get(p.getUniqueId());
            if (back != null) p.teleport(back);
        }
    }

    /** Where this player should respawn (their spot from before the fight), or null. */
    public Location respawnSpot(Player p) {
        return pendingReturn.remove(p.getUniqueId());
    }

    /** End of the fight: survivors go back, keep-inventory goes back to how it was. */
    public void finish() {
        if (!started) return;
        for (UUID id : alive) {
            Player p = Bukkit.getPlayer(id);
            Location back = origin.get(id);
            if (p != null && back != null && !p.isDead()) {
                p.setFallDistance(0);
                p.teleport(back);
                p.playSound(back, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
            }
        }
        setKeepInventory(false);
        alive.clear();
        origin.clear();
        started = false;
        // pendingReturn is kept: players still on the death screen respawn at their old spot
    }
}
