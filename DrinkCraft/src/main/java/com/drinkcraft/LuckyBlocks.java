package com.drinkcraft;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Silverfish;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Lucky Blocks, in the spirit of the classic Lucky Block mod: a yellow block you place and
 * then break. Breaking it rolls one random outcome - about half good, half bad.
 */
public final class LuckyBlocks implements Listener {

    private record Outcome(String name, boolean good, BiConsumer<Player, Location> run) {}

    private final DrinkCraft plugin;
    private final NamespacedKey key;
    private final Random random = new Random();
    private final Set<String> placed = new HashSet<>(); // lucky blocks sitting in the world
    private final List<Outcome> outcomes = new ArrayList<>();

    public LuckyBlocks(DrinkCraft plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "lucky_block");
        registerOutcomes();
    }

    // ------------------------------------------------------------ the item

    public ItemStack item() {
        ItemStack block = new ItemStack(Material.SPONGE);
        ItemMeta meta = block.getItemMeta();
        meta.displayName(Component.text("Lucky Block", NamedTextColor.GOLD, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Place it, then break it.", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false),
                Component.text("Could be great. Could be terrible.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        block.setItemMeta(meta);
        return block;
    }

    public boolean isLucky(ItemStack item) {
        if (item == null || item.getType() != Material.SPONGE || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** Hand someone a Lucky Block (dropped at their feet if their inventory is full). */
    public void give(Player p) {
        for (ItemStack left : p.getInventory().addItem(item()).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1f, 0.8f);
    }

    private static String id(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isLucky(e.getItemInHand())) placed.add(id(e.getBlockPlaced()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!placed.remove(id(b))) return;
        e.setDropItems(false);
        Player p = e.getPlayer();
        Location at = b.getLocation().add(0.5, 0, 0.5);
        Bukkit.getScheduler().runTask(plugin, () -> open(p, at)); // after the block is gone
    }

    // ---------------------------------------------------------- outcomes

    private void open(Player p, Location at) {
        Outcome o = outcomes.get(random.nextInt(outcomes.size()));
        World w = at.getWorld();
        w.spawnParticle(Particle.FIREWORK, at.clone().add(0, 0.5, 0), 30, 0.3, 0.3, 0.3, 0.1);
        w.playSound(at, o.good() ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_WITCH_CELEBRATE, 1f, 1f);
        Bukkit.broadcast(Component.text("[DrinkCraft] ", NamedTextColor.DARK_AQUA)
                .append(Component.text(p.getName() + "'s Lucky Block: ", NamedTextColor.GOLD))
                .append(Component.text(o.name(), o.good() ? NamedTextColor.GREEN : NamedTextColor.RED, TextDecoration.BOLD)));
        try {
            o.run().accept(p, at);
        } catch (Throwable t) {
            plugin.getLogger().warning("Lucky Block outcome '" + o.name() + "' failed: " + t.getMessage());
        }
    }

    private void good(String name, BiConsumer<Player, Location> run) {
        outcomes.add(new Outcome(name, true, run));
    }

    private void bad(String name, BiConsumer<Player, Location> run) {
        outcomes.add(new Outcome(name, false, run));
    }

    private void spray(Location at, ItemStack stack) {
        Item item = at.getWorld().dropItem(at.clone().add(0, 0.5, 0), stack);
        item.setVelocity(new Vector(random.nextGaussian() * 0.15, 0.4, random.nextGaussian() * 0.15));
    }

    private ItemStack enchanted(Material m, Enchantment ench, int level) {
        ItemStack i = new ItemStack(m);
        i.addUnsafeEnchantment(ench, level);
        return i;
    }

    private Location around(Location c, double r) {
        double a = random.nextDouble() * Math.PI * 2;
        return c.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
    }

    private void registerOutcomes() {
        // ---------------- good
        good("Diamond shower", (p, at) -> {
            int n = 3 + random.nextInt(6);
            for (int i = 0; i < n; i++) spray(at, new ItemStack(Material.DIAMOND));
        });
        good("A block of treasure falls from the sky", (p, at) -> {
            Material[] blocks = {Material.GOLD_BLOCK, Material.DIAMOND_BLOCK, Material.EMERALD_BLOCK, Material.IRON_BLOCK};
            Material m = blocks[random.nextInt(blocks.length)];
            at.getWorld().strikeLightningEffect(at);
            at.getWorld().spawnFallingBlock(at.clone().add(0, 12, 0), m.createBlockData());
        });
        good("Loot chest", (p, at) -> {
            Block b = at.getBlock();
            b.setType(Material.CHEST);
            if (b.getState() instanceof Chest chest) {
                chest.getBlockInventory().addItem(
                        new ItemStack(Material.IRON_INGOT, 6 + random.nextInt(11)),
                        new ItemStack(Material.GOLD_INGOT, 2 + random.nextInt(6)),
                        new ItemStack(Material.DIAMOND, 1 + random.nextInt(3)),
                        new ItemStack(Material.GOLDEN_APPLE, 1),
                        new ItemStack(Material.BREAD, 8),
                        new ItemStack(random.nextBoolean() ? Material.IRON_PICKAXE : Material.IRON_SWORD));
            }
        });
        good("Enchanted diamond gear", (p, at) -> {
            ItemStack[] gear = {
                    enchanted(Material.DIAMOND_SWORD, Enchantment.SHARPNESS, 3),
                    enchanted(Material.DIAMOND_PICKAXE, Enchantment.EFFICIENCY, 3),
                    enchanted(Material.DIAMOND_CHESTPLATE, Enchantment.PROTECTION, 2),
                    enchanted(Material.DIAMOND_HELMET, Enchantment.PROTECTION, 2),
                    enchanted(Material.BOW, Enchantment.POWER, 3)};
            spray(at, gear[random.nextInt(gear.length)]);
        });
        good("A pack of loyal wolves", (p, at) -> {
            for (int i = 0; i < 3; i++) {
                at.getWorld().spawn(around(at, 1.5), Wolf.class, wolf -> {
                    wolf.setTamed(true);
                    wolf.setOwner(p);
                });
            }
        });
        good("An iron golem bodyguard", (p, at) -> at.getWorld().spawn(at, IronGolem.class, g -> g.setPlayerCreated(true)));
        good("Golden apples", (p, at) -> {
            spray(at, new ItemStack(Material.GOLDEN_APPLE, 2 + random.nextInt(3)));
            if (random.nextInt(10) == 0) spray(at, new ItemStack(Material.ENCHANTED_GOLDEN_APPLE));
        });
        good("Superpowers", (p, at) -> {
            p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 20 * 60 * 5, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 90, 1));
            p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 20, 1));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SATURATION, 20 * 5, 0));
            p.setHealth(Math.max(p.getHealth(), Math.min(20.0, p.getHealth() + 20.0)));
        });
        good("Ender pearls and XP", (p, at) -> {
            spray(at, new ItemStack(Material.ENDER_PEARL, 4));
            spray(at, new ItemStack(Material.EXPERIENCE_BOTTLE, 16));
        });
        good("A stack of iron", (p, at) -> spray(at, new ItemStack(Material.IRON_INGOT, 32 + random.nextInt(33))));

        // ---------------- bad
        bad("\"Nothing happened...\"", (p, at) -> at.getWorld().spawn(p.getLocation(), Creeper.class));
        bad("Lightning storm", (p, at) -> {
            for (int i = 0; i < 4; i++) {
                Location strike = around(p.getLocation(), 3 + random.nextDouble() * 3);
                Bukkit.getScheduler().runTaskLater(plugin, () -> strike.getWorld().strikeLightning(strike), i * 8L);
            }
        });
        bad("TNT!", (p, at) -> {
            int n = 1 + random.nextInt(3);
            for (int i = 0; i < n; i++) {
                at.getWorld().spawn(around(at, 1), TNTPrimed.class, t -> {
                    t.setFuseTicks(60 + random.nextInt(20));
                    t.setYield(2.5f); // smaller than normal TNT, so it doesn't flatten a base
                });
            }
        });
        bad("Anvil from above", (p, at) ->
                p.getWorld().spawnFallingBlock(p.getLocation().add(0, 10, 0), Material.ANVIL.createBlockData()));
        bad("Ring of lava", (p, at) -> {
            List<Block> lava = new ArrayList<>();
            Block feet = p.getLocation().getBlock();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    Block b = feet.getRelative(dx, 0, dz);
                    if (b.getType().isAir()) {
                        b.setType(Material.LAVA);
                        lava.add(b);
                    }
                }
            }
            // gone again after 5 seconds
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (Block b : lava) if (b.getType() == Material.LAVA) b.setType(Material.AIR);
            }, 100L);
        });
        bad("Cobweb trap", (p, at) -> {
            List<Block> webs = new ArrayList<>();
            Block feet = p.getLocation().getBlock();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        Block b = feet.getRelative(dx, dy, dz);
                        if (b.getType().isAir()) {
                            b.setType(Material.COBWEB);
                            webs.add(b);
                        }
                    }
                }
            }
            for (int i = 0; i < 3; i++) p.getWorld().spawn(around(p.getLocation(), 2), Silverfish.class);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (Block b : webs) if (b.getType() == Material.COBWEB) b.setType(Material.AIR);
            }, 200L);
        });
        bad("Mining fatigue and slowness", (p, at) -> {
            p.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 20 * 60, 1));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20 * 60, 1));
        });
        bad("Launched into the sky", (p, at) -> p.setVelocity(new Vector(0, 1.4, 0)));
        bad("A zombie in diamond gear", (p, at) -> at.getWorld().spawn(around(at, 2), Zombie.class, z -> {
            z.setAdult();
            EntityEquipment eq = z.getEquipment();
            if (eq != null) {
                eq.setHelmet(new ItemStack(Material.DIAMOND_HELMET));
                eq.setChestplate(new ItemStack(Material.DIAMOND_CHESTPLATE));
                eq.setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
                eq.setHelmetDropChance(0f);
                eq.setChestplateDropChance(0f);
                eq.setItemInMainHandDropChance(0f);
            }
            z.setTarget(p);
        }));
        bad("Ambush in the dark", (p, at) -> {
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 20 * 8, 0));
            for (int i = 0; i < 2; i++) p.getWorld().spawn(around(p.getLocation(), 5), Zombie.class, z -> z.setTarget(p));
            p.getWorld().spawn(around(p.getLocation(), 6), Skeleton.class, s -> s.setTarget(p));
        });
        bad("16 edible dirt", (p, at) -> {
            ItemStack dirt = new ItemStack(Material.DIRT, 16);
            ItemMeta meta = dirt.getItemMeta();
            meta.displayName(Component.text("Edible Dirt", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("(it is not edible)", NamedTextColor.GRAY)));
            dirt.setItemMeta(meta);
            spray(at, dirt);
        });
    }
}
