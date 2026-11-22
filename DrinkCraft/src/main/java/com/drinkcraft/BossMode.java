package com.drinkcraft;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Boss round: EVERY player gets their own boss - an armoured zombie in enchanted
 * gear - spawned near them. Each boss glows in its owner's colour and carries
 * their name, and the owner gets an arrow + distance + its health on screen.
 * First player to kill THEIR OWN boss wins.
 */
public final class BossMode {

    private static final NamedTextColor[] COLORS = {
            NamedTextColor.GREEN, NamedTextColor.AQUA, NamedTextColor.YELLOW, NamedTextColor.LIGHT_PURPLE,
            NamedTextColor.GOLD, NamedTextColor.WHITE, NamedTextColor.RED, NamedTextColor.BLUE,
            NamedTextColor.DARK_GREEN, NamedTextColor.DARK_AQUA, NamedTextColor.DARK_PURPLE, NamedTextColor.GRAY};

    private final Random random = new Random();
    private final Map<UUID, UUID> bossOf = new HashMap<>();   // owner -> boss entity
    private final Map<UUID, UUID> ownerOf = new HashMap<>();  // boss entity -> owner
    private final Map<UUID, Integer> colorOf = new HashMap<>(); // owner -> colour index
    private Task task;
    private Scoreboard board;

    /** Spawn a boss for every player. Returns false if none could be spawned. */
    public boolean spawn(Task task, List<Player> players, Scoreboard board) {
        cleanup();
        this.task = task;
        this.board = board;
        int i = 0;
        boolean any = false;
        for (Player p : players) {
            colorOf.put(p.getUniqueId(), i++ % COLORS.length);
            if (spawnFor(p)) any = true;
        }
        if (any) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.2f);
            }
        }
        return any;
    }

    /** Spawn (or respawn) this player's boss near them. */
    public boolean spawnFor(Player owner) {
        if (task == null) return false;
        EntityType type = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(task.target()));
        if (type == null) return false;
        removeBoss(owner.getUniqueId());

        Location base = owner.getLocation();
        World w = base.getWorld();
        Location spot = null;
        for (int i = 0; i < 60 && spot == null; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double r = 10 + random.nextDouble() * 8; // 10-18 blocks away
            int x = (int) Math.floor(base.getX() + Math.cos(angle) * r);
            int z = (int) Math.floor(base.getZ() + Math.sin(angle) * r);
            // Prefer the player's own level (caves, Nether), otherwise the surface
            Location l = new Location(w, x + 0.5, base.getBlockY(), z + 0.5);
            for (int dy = 3; dy >= -3 && spot == null; dy--) {
                Location c = l.clone().add(0, dy, 0);
                if (c.getBlock().isPassable() && !c.getBlock().isLiquid()
                        && c.clone().add(0, 1, 0).getBlock().isPassable()
                        && c.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) {
                    spot = c;
                }
            }
            if (spot == null && w.getEnvironment() == World.Environment.NORMAL) {
                Location s = HitmanMode.safeSurface(w, x, z);
                if (s != null && Math.abs(s.getY() - base.getY()) < 12) spot = s;
            }
        }
        if (spot == null) spot = base.clone();

        Entity e = w.spawnEntity(spot, type);
        if (!(e instanceof LivingEntity boss)) {
            e.remove();
            return false;
        }
        NamedTextColor color = COLORS[colorOf.getOrDefault(owner.getUniqueId(), 0)];

        if (boss instanceof Ageable a) a.setAdult();
        double hp = Math.max(1, task.amount());
        AttributeInstance maxHp = boss.getAttribute(Attribute.MAX_HEALTH);
        if (maxHp != null) {
            maxHp.setBaseValue(hp);
            boss.setHealth(hp);
        }
        // Hits hard but not one-shot hard: the sword does the damage, not the zombie's fist
        AttributeInstance dmg = boss.getAttribute(Attribute.ATTACK_DAMAGE);
        if (dmg != null) dmg.setBaseValue(1.0);
        AttributeInstance speed = boss.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null) speed.setBaseValue(speed.getBaseValue() * 1.15);

        EntityEquipment eq = boss.getEquipment();
        if (eq != null) {
            eq.setHelmet(enchanted(Material.DIAMOND_HELMET, Enchantment.PROTECTION, 1)); // also stops it burning in daylight
            eq.setChestplate(enchanted(Material.IRON_CHESTPLATE, Enchantment.PROTECTION, 1));
            eq.setLeggings(enchanted(Material.CHAINMAIL_LEGGINGS, Enchantment.PROTECTION, 1));
            eq.setBoots(enchanted(Material.IRON_BOOTS, Enchantment.PROTECTION, 1));
            eq.setItemInMainHand(enchanted(Material.IRON_SWORD, Enchantment.KNOCKBACK, 1));
            eq.setHelmetDropChance(0f);
            eq.setChestplateDropChance(0f);
            eq.setLeggingsDropChance(0f);
            eq.setBootsDropChance(0f);
            eq.setItemInMainHandDropChance(0f);
        }

        boss.customName(Component.text("☠ " + owner.getName() + "'s Boss ☠", color, TextDecoration.BOLD));
        boss.setCustomNameVisible(true);
        boss.setGlowing(true);                      // visible through walls, in the owner's colour
        boss.setRemoveWhenFarAway(false);
        boss.setPersistent(true);
        boss.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, PotionEffect.INFINITE_DURATION, 0, false, false));
        if (boss instanceof Mob mob) mob.setTarget(owner);

        bossOf.put(owner.getUniqueId(), boss.getUniqueId());
        ownerOf.put(boss.getUniqueId(), owner.getUniqueId());
        colourGlow(boss, color);

        w.strikeLightningEffect(spot); // visual only
        owner.sendMessage(Component.text("[DrinkCraft] ", NamedTextColor.DARK_AQUA)
                .append(Component.text("Your boss glows ", NamedTextColor.GRAY))
                .append(Component.text(colorName(color), color, TextDecoration.BOLD))
                .append(Component.text(" and has your name on it (" + (int) hp
                        + " HP). Only YOUR boss counts - first to kill theirs wins.", NamedTextColor.GRAY)));
        return true;
    }

    private static ItemStack enchanted(Material m, Enchantment ench, int level) {
        ItemStack item = new ItemStack(m);
        item.addUnsafeEnchantment(ench, level);
        return item;
    }

    private static String colorName(NamedTextColor c) {
        return c.toString().replace('_', ' ').toUpperCase();
    }

    /** Glow colour comes from the scoreboard team the entity is on. */
    private void colourGlow(LivingEntity boss, NamedTextColor color) {
        if (board == null) return;
        try {
            String id = "dc_boss_" + color.toString();
            Team t = board.getTeam(id);
            if (t == null) {
                t = board.registerNewTeam(id);
                t.color(color);
            }
            t.addEntry(boss.getUniqueId().toString());
        } catch (Exception ignored) {
            // no coloured glow - it still glows and has the owner's name
        }
    }

    private LivingEntity bossEntity(UUID owner) {
        UUID id = bossOf.get(owner);
        if (id == null) return null;
        Entity e = Bukkit.getEntity(id);
        return e instanceof LivingEntity l && l.isValid() ? l : null;
    }

    private void removeBoss(UUID owner) {
        UUID id = bossOf.remove(owner);
        if (id == null) return;
        ownerOf.remove(id);
        Entity e = Bukkit.getEntity(id);
        if (e != null) e.remove();
    }

    public boolean isBoss(Entity e) {
        return ownerOf.containsKey(e.getUniqueId());
    }

    /** Whose boss is this? */
    public UUID ownerOf(Entity e) {
        return ownerOf.get(e.getUniqueId());
    }

    /** Every half-second: each player gets an arrow, distance and health for their OWN boss. */
    public void update(List<Player> players) {
        for (Player p : players) {
            NamedTextColor color = COLORS[colorOf.getOrDefault(p.getUniqueId(), 0)];
            LivingEntity b = bossEntity(p.getUniqueId());
            if (b == null) {
                if (!bossOf.containsKey(p.getUniqueId()) && task != null) {
                    // joined late or theirs went missing: give them one
                    if (!colorOf.containsKey(p.getUniqueId())) colorOf.put(p.getUniqueId(), colorOf.size() % COLORS.length);
                    spawnFor(p);
                }
                continue;
            }
            if (b instanceof Mob mob && mob.getTarget() == null && !p.isDead()
                    && p.getWorld().equals(b.getWorld())) {
                mob.setTarget(p); // keeps coming for its owner
            }
            AttributeInstance maxHp = b.getAttribute(Attribute.MAX_HEALTH);
            int max = maxHp != null ? (int) maxHp.getValue() : (int) b.getHealth();
            Component bar = Component.text("☠ Your boss", color, TextDecoration.BOLD)
                    .append(Component.text("  ❤ " + (int) Math.ceil(b.getHealth()) + "/" + max, NamedTextColor.RED));
            if (!p.getWorld().equals(b.getWorld())) {
                bar = bar.append(Component.text("  in " + HitmanMode.worldName(b.getWorld()), NamedTextColor.YELLOW));
            } else {
                Location bl = b.getLocation(), pl = p.getLocation();
                double dy = bl.getY() - pl.getY();
                String vertical = dy > 8 ? " ▲" : dy < -8 ? " ▼" : "";
                bar = bar.append(Component.text("  " + HitmanMode.arrow(pl, bl) + " " + (int) pl.distance(bl) + "m" + vertical,
                        NamedTextColor.WHITE, TextDecoration.BOLD));
            }
            p.sendActionBar(bar);
        }
    }

    /** A boss died some other way: forget it so update() gives the owner a new one. */
    public void forget(Entity dead) {
        UUID owner = ownerOf.remove(dead.getUniqueId());
        if (owner != null) bossOf.remove(owner);
    }

    /** Remove every boss that's still alive. */
    public void cleanup() {
        for (UUID id : ownerOf.keySet()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        if (board != null) {
            for (NamedTextColor c : COLORS) {
                try {
                    Team t = board.getTeam("dc_boss_" + c.toString());
                    if (t != null) t.unregister();
                } catch (Exception ignored) { }
            }
        }
        bossOf.clear();
        ownerOf.clear();
        colorOf.clear();
        task = null;
    }
}
