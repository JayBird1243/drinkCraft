package com.drinkcraft;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import io.papermc.paper.event.player.PlayerTradeEvent;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;

public final class TaskListener implements Listener {

    private final DrinkCraft plugin;
    private final GameManager game;

    public TaskListener(DrinkCraft plugin, GameManager game) {
        this.plugin = plugin;
        this.game = game;
    }

    private static String id(Keyed k) {
        return k.getKey().getKey();
    }

    // ------------------------------------- held until the first GO (/drink start)

    @EventHandler(priority = EventPriority.LOWEST)
    public void lockBreak(BlockBreakEvent e) {
        if (game.locked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void lockPlace(BlockPlaceEvent e) {
        if (game.locked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void lockCraft(CraftItemEvent e) {
        if (e.getWhoClicked() instanceof Player p && game.locked(p)) e.setCancelled(true);
    }

    /** No fighting during the intro, and nothing can hurt a held player either. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void lockDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && game.locked(p)) {
            e.setCancelled(true);
        } else if (e instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player d && game.locked(d)) {
            e.setCancelled(true);
        }
    }

    /** In the starting circle you can look around but not walk off until GO. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void lockMove(PlayerMoveEvent e) {
        // Lobby: stay inside the spawn zone
        if (!game.allowedInLobby(e.getPlayer(), e.getTo())) {
            org.bukkit.Location back = e.getFrom().clone();
            if (!game.allowedInLobby(e.getPlayer(), back)) back = e.getPlayer().getWorld().getSpawnLocation();
            back.setYaw(e.getTo().getYaw());
            back.setPitch(e.getTo().getPitch());
            e.setTo(back);
            return;
        }
        if (!game.frozen(e.getPlayer())) return;
        org.bukkit.Location from = e.getFrom(), to = e.getTo();
        if (from.getX() == to.getX() && from.getZ() == to.getZ()) return; // just looking / falling
        org.bukkit.Location stay = from.clone();
        stay.setYaw(to.getYaw());
        stay.setPitch(to.getPitch());
        e.setTo(stay);
    }

    /** No ender-pearling or portalling out of the lobby zone either. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void lockTeleport(org.bukkit.event.player.PlayerTeleportEvent e) {
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause c = e.getCause();
        if (c == org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN
                || c == org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.COMMAND) return; // the game or an op
        if (!game.allowedInLobby(e.getPlayer(), e.getTo())) e.setCancelled(true);
    }

    // ------------------------------------------------------------ normal tasks

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        game.handle(p, TaskType.CRAFT, id(e.getRecipe().getResult().getType()), 1);
        game.rules().event("no_crafting", p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        game.onEntityDeath(e.getEntity(), killer); // boss rounds care about deaths with no killer too
        // Killed by an anvil someone dropped? That counts for them, even with no "killer"
        // (anvil kills never have a killer, so this has to come before the killer check)
        if (!(e.getEntity() instanceof Player)) {
            java.util.UUID owner = game.anvilKiller(e.getEntity());
            Player dropper = owner == null ? null : Bukkit.getPlayer(owner);
            if (dropper != null) game.handle(dropper, TaskType.ANVIL_KILL, id(e.getEntityType()), 1);
        }
        if (killer == null) return;
        // Return to sender: a ghast killed by a fireball a player knocked back
        if (e.getEntity() instanceof org.bukkit.entity.Ghast
                && e.getEntity().getLastDamageCause() instanceof EntityDamageByEntityEvent hit
                && hit.getDamager() instanceof org.bukkit.entity.Fireball ball
                && ball.getShooter() instanceof Player returner) {
            game.handle(returner, TaskType.RETURN_TO_SENDER, "ghast", 1);
        }
        String alt = e.getEntity() instanceof Enemy ? "hostile" : null; // lets target: hostile mean any hostile mob
        game.handle(killer, TaskType.KILL, id(e.getEntityType()), alt, 1);
        if (!(e.getEntity() instanceof Player)) {
            game.noteMobKill(killer);
            game.rules().event("pacifist", killer);
        }
        if (e.getEntity() instanceof Player victim) game.onPlayerKill(killer, victim);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        game.handle(e.getPlayer(), TaskType.EAT, id(e.getItem().getType()), 1);
        game.rules().event("no_eating", e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        lootChest(e.getPlayer(), e.getBlock()); // breaking an unopened treasure chest counts as finding it
        game.handle(e.getPlayer(), TaskType.BREAK, id(e.getBlock().getType()), 1);
        game.handle(e.getPlayer(), TaskType.MINE_SET, id(e.getBlock().getType()), 1);
        game.noteBlockBreak(e.getPlayer());
        game.cheersBreak(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        game.handle(e.getPlayer(), TaskType.PLACE, id(e.getBlockPlaced().getType()), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        String caught = e.getCaught() instanceof Item item ? id(item.getItemStack().getType()) : "fish";
        game.handle(e.getPlayer(), TaskType.FISH, caught, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTame(EntityTameEvent e) {
        if (!(e.getOwner() instanceof Player p)) return;
        game.handle(p, TaskType.TAME, id(e.getEntity().getType()), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent e) {
        if (!(e.getBreeder() instanceof Player p)) return;
        game.handle(p, TaskType.BREED, id(e.getEntity().getType()), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSleep(PlayerBedEnterEvent e) {
        if (e.getBedEnterResult() != PlayerBedEnterEvent.BedEnterResult.OK) return;
        game.handle(e.getPlayer(), TaskType.SLEEP, "bed", 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent e) {
        game.handle(e.getEnchanter(), TaskType.ENCHANT, id(e.getItem().getType()), 1);
    }

    // ------------------------------------------------------ special legendaries

    private static boolean isAnvil(org.bukkit.Material m) {
        return m == org.bukkit.Material.ANVIL || m == org.bukkit.Material.CHIPPED_ANVIL || m == org.bukkit.Material.DAMAGED_ANVIL;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAnvilPlace(BlockPlaceEvent e) {
        if (isAnvil(e.getBlockPlaced().getType())) game.noteAnvil(e.getBlockPlaced(), e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAnvilHit(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof FallingBlock fb && isAnvil(fb.getBlockData().getMaterial())) {
            game.anvilHit(e.getEntity(), fb);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAnvilFall(EntityChangeBlockEvent e) {
        if (e.getEntity() instanceof FallingBlock && isAnvil(e.getBlock().getType())) {
            game.anvilFalling(e.getBlock(), e.getEntity());
        }
    }

    /** Opening a chest that still has its natural loot, e.g. buried treasure. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onOpenChest(org.bukkit.event.player.PlayerInteractEvent e) {
        if (e.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        if (e.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) return;
        lootChest(e.getPlayer(), e.getClickedBlock());
    }

    private void lootChest(Player p, org.bukkit.block.Block b) {
        if (!(b.getState() instanceof org.bukkit.loot.Lootable lootable)) return;
        org.bukkit.loot.LootTable table = lootable.getLootTable();
        if (table == null) return; // already looted, or placed by a player
        String path = table.getKey().getKey(); // e.g. "chests/buried_treasure"
        if (path.startsWith("chests/")) path = path.substring("chests/".length());
        game.handle(p, TaskType.LOOT_CHEST, path, 1);
    }

    /** Building a golem (iron, snow or copper - anything but the wither): the nearest player built it. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGolem(org.bukkit.event.entity.CreatureSpawnEvent e) {
        String reason = e.getSpawnReason().name();
        if (!reason.startsWith("BUILD_") || reason.equals("BUILD_WITHER")) return;
        org.bukkit.Location at = e.getLocation();
        Player builder = null;
        double best = 8 * 8;
        for (Player p : at.getWorld().getPlayers()) {
            double d = p.getLocation().distanceSquared(at);
            if (d <= best) { best = d; builder = p; }
        }
        if (builder != null) game.handle(builder, TaskType.GOLEM, id(e.getEntityType()), 1);
    }

    /** Curing a zombie villager: the game remembers who fed it the golden apple. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCure(org.bukkit.event.entity.EntityTransformEvent e) {
        if (e.getTransformReason() != org.bukkit.event.entity.EntityTransformEvent.TransformReason.CURED) return;
        if (!(e.getEntity() instanceof org.bukkit.entity.ZombieVillager zv)) return;
        org.bukkit.OfflinePlayer who = zv.getConversionPlayer();
        Player curer = who == null ? null : who.getPlayer();
        if (curer != null) game.handle(curer, TaskType.CURE, "villager", 1);
    }

    /**
     * MLG water: you empty a water bucket while falling, then land in water. The fall is
     * measured from the top, and only counts if you're alive and in water when you stop.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMlg(org.bukkit.event.player.PlayerBucketEmptyEvent e) {
        if (e.getBucket() != org.bukkit.Material.WATER_BUCKET) return;
        Player p = e.getPlayer();
        if (p.getFallDistance() < 5) return; // not really falling
        final float[] most = {p.getFallDistance()};
        final int[] ticks = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            ticks[0]++;
            if (!p.isOnline() || p.isDead() || ticks[0] > 40) {
                task.cancel();
                return;
            }
            most[0] = Math.max(most[0], p.getFallDistance());
            if (p.isInWater()) {
                task.cancel();
                game.thresholdEvent(p, TaskType.MLG, most[0]);
            }
        }, 1L, 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(PlayerTradeEvent e) {
        game.handle(e.getPlayer(), TaskType.TRADE, "trade", 1);
    }

    /** Arrow (or trident) hits: how far away was the shooter? */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShot(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Projectile proj) || !(proj.getShooter() instanceof Player shooter)) return;
        if (!(e.getEntity() instanceof LivingEntity victim) || victim.equals(shooter)) return;
        if (!victim.getWorld().equals(shooter.getWorld())) return;
        game.thresholdEvent(shooter, TaskType.LONGSHOT, shooter.getLocation().distance(victim.getLocation()));
    }

    /** Fall damage you survive: how far did you fall? */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL || !(e.getEntity() instanceof Player p)) return;
        if (p.getHealth() - e.getFinalDamage() <= 0) return; // didn't survive it
        game.thresholdEvent(p, TaskType.BIG_FALL, p.getFallDistance());
    }

    // -------------------------------------------------------------- ??? tasks

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        // Hitman compass never drops (it's given back on respawn)
        e.getDrops().removeIf(game.hitman()::isCompass);
        e.getDrops().removeIf(game::isScarePumpkin); // the jumpscare pumpkin never drops (the real helmet comes back)
        game.handle(e.getEntity(), TaskType.DIE, "death", 1);
        if (game.arena().isAlive(e.getEntity())) {
            // Arena deaths never cost you your stuff
            e.setKeepInventory(true);
            e.getDrops().clear();
            e.setKeepLevel(true);
            e.setDroppedExp(0);
        }
        game.onPlayerDeath(e.getEntity()); // stats + death tax (not when dying is part of the round)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJump(PlayerJumpEvent e) {
        game.handle(e.getPlayer(), TaskType.JUMP, "jump", 1);
        game.rules().event("no_jumping", e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;
        game.handle(e.getPlayer(), TaskType.SNEAK, "sneak", 1);
        game.rules().event("no_sneaking", e.getPlayer());
    }

    /** Chat questions (maths, trivia, unscramble, typing). Chat runs off the main thread, so hop back onto it before touching the game. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        String msg = PlainTextComponentSerializer.plainText().serialize(e.message());
        if (game.coinOpen()) {
            // Heads or tails: the call stays visible in chat - copying someone doesn't help with a coin
            String call = msg.trim().toLowerCase();
            Boolean heads = call.equals("heads") || call.equals("h") ? Boolean.TRUE
                    : call.equals("tails") || call.equals("t") ? Boolean.FALSE : null;
            if (heads != null) {
                Player caller = e.getPlayer();
                boolean h = heads;
                Bukkit.getScheduler().runTask(plugin, () -> game.coinCall(caller, h));
            }
            return;
        }
        if (!game.isCorrectAnswer(msg)) return;
        e.setCancelled(true); // don't hand the answer to everyone else
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> game.chatCorrect(p));
    }

    // ------------------------------------------------------- hitman compass

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (game.hitman().isCompass(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        // During Hitman you come back inside the hunting zone, not at your bed
        org.bukkit.Location spot = game.hitman().respawnSpot(e.getPlayer());
        if (spot != null) e.setRespawnLocation(spot);
        // Died in the arena: back to where you were standing before it started
        org.bukkit.Location back = game.arena().respawnSpot(e.getPlayer());
        if (back != null) e.setRespawnLocation(back);
        game.hitman().onRespawn(e.getPlayer());
    }

    // ------------------------------------------------------------ join/quit

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        game.onJoin(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        game.onQuit(e.getPlayer());
    }
}
