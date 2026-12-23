package dev.guardac;

import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class Checks implements Listener {
    static class State {
        int airTicks, stone, rare, hitTick, popTick = -100;
        double travelled;
        Location last, ground;
        long mineWindow;
        final Set<UUID> targets = new HashSet<>();
        final Deque<Long> crystals = new ArrayDeque<>(), breaks = new ArrayDeque<>();
    }
    static class Flag {
        String reason;
        long time;
        int total;
    }

    private final GuardAC plugin;
    private final Map<UUID, State> states = new HashMap<>();
    final Map<UUID, Flag> flags = new HashMap<>();
    final Set<UUID> alertsOff = new HashSet<>();
    private final Map<String, Long> lastAlert = new HashMap<>();
    private final Map<UUID, Deque<Long>> chat = new ConcurrentHashMap<>();
    private int ticks;

    Checks(GuardAC plugin) { this.plugin = plugin; }

    private State state(Player p) { return states.computeIfAbsent(p.getUniqueId(), k -> new State()); }
    private int limit(String key) { return plugin.getConfig().getInt(key); }

    private static boolean tooMany(Deque<Long> times, long window, int max) {
        long now = System.currentTimeMillis();
        times.add(now);
        while (now - times.peekFirst() > window) times.pollFirst();
        return times.size() > max;
    }

    boolean spamming(UUID id) { return tooMany(chat.computeIfAbsent(id, k -> new ArrayDeque<>()), 5000, 6); }

    /** Flags never auto-ban: staff review them with /sus. */
    void flag(Player p, String reason) {
        Flag f = flags.computeIfAbsent(p.getUniqueId(), k -> new Flag());
        f.reason = reason;
        f.time = System.currentTimeMillis();
        f.total++;
        String key = p.getUniqueId() + reason;
        if (f.time - lastAlert.getOrDefault(key, 0L) < 2000) return;
        lastAlert.put(key, f.time);
        var msg = GuardAC.text(GuardAC.PREFIX + "§f" + p.getName() + " §7flagged §c" + reason + " §8(x" + f.total + ") §9[view]")
                .clickEvent(ClickEvent.runCommand("/sus"));
        for (Player s : Bukkit.getOnlinePlayers())
            if (s.hasPermission("guardac.staff") && !alertsOff.contains(s.getUniqueId())) s.sendMessage(msg);
    }

    /** A teleport is not movement: forget the old position so nobody is flagged or pulled back. */
    @EventHandler(ignoreCancelled = true)
    public void onTeleport(org.bukkit.event.player.PlayerTeleportEvent e) {
        State s = state(e.getPlayer());
        s.last = null;
        s.ground = null;
        s.airTicks = 0;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        states.remove(e.getPlayer().getUniqueId());
        chat.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || e.getCause() != DamageCause.ENTITY_ATTACK) return;
        State s = state(p);
        if (e.getEntity() instanceof EnderCrystal) {
            if (tooMany(s.crystals, 1000, limit("max-crystal-hits"))) flag(p, "CrystalAura (speed)");
            return;
        }
        BoundingBox b = e.getEntity().getBoundingBox();
        Vector eye = p.getEyeLocation().toVector();
        Vector near = new Vector(Math.clamp(eye.getX(), b.getMinX(), b.getMaxX()), Math.clamp(eye.getY(), b.getMinY(), b.getMaxY()),
                Math.clamp(eye.getZ(), b.getMinZ(), b.getMaxZ()));
        double reach = eye.distance(near);
        if (p.getGameMode() != GameMode.CREATIVE && reach > plugin.getConfig().getDouble("max-reach")) {
            flag(p, "Reach " + String.format("%.1f", reach));
            e.setCancelled(true);
            return;
        }
        if (reach > 1.5 && p.getEyeLocation().getDirection().dot(b.getCenter().subtract(eye).normalize()) < 0.3) flag(p, "KillAura (angle)");
        if (ticks - s.hitTick > 2) s.targets.clear();
        s.hitTick = ticks;
        s.targets.add(e.getEntity().getUniqueId());
        if (s.targets.size() >= 4) flag(p, "KillAura (multi-target)");
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE) return;
        State s = state(p);
        Material type = e.getBlock().getType();
        if (type.getHardness() > 0 && tooMany(s.breaks, 1000, limit("max-breaks"))) flag(p, "Nuker");
        if (System.currentTimeMillis() - s.mineWindow > 600_000) {
            s.mineWindow = System.currentTimeMillis();
            s.stone = s.rare = 0;
        }
        if (type == Material.STONE || type == Material.DEEPSLATE || type == Material.NETHERRACK) s.stone++;
        if (type == Material.DIAMOND_ORE || type == Material.DEEPSLATE_DIAMOND_ORE || type == Material.ANCIENT_DEBRIS) {
            s.rare++;
            if (s.rare >= limit("rare-ore-limit") && s.rare * 15 > s.stone) flag(p, "X-Ray (ore ratio)");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent e) {
        if (e.getEntity() instanceof Player p) state(p).popTick = ticks;
    }

    void tick() {
        ticks++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            State s = state(p);
            // A totem back in the off hand 1-2 ticks after popping is faster than a human
            int since = ticks - s.popTick;
            if (since >= 1 && since <= 2 && p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) {
                flag(p, "AutoTotem");
                s.popTick = -100;
            }
            movement(p, s);
            if (ticks % 40 == 0) dupe(p);
        }
        if (ticks % 10 == 0 && plugin.getConfig().getBoolean("anti-esp")) antiEsp();
    }

    private void movement(Player p, State s) {
        Location now = p.getLocation(), before = s.last;
        s.last = now;
        if (before == null || before.getWorld() != now.getWorld()) {
            s.ground = null;
            s.airTicks = 0;
            return;
        }
        double step = Math.hypot(now.getX() - before.getX(), now.getZ() - before.getZ());
        boolean exempt = p.getAllowFlight() || p.getGameMode() == GameMode.SPECTATOR || p.isGliding() || p.isInsideVehicle() || p.isRiptiding();

        Material under = now.clone().subtract(0, 1, 0).getBlock().getType();
        if (!exempt && step <= 8 && p.getNoDamageTicks() == 0 && !p.hasPotionEffect(PotionEffectType.SPEED) && !under.name().contains("ICE"))
            s.travelled += step;
        if (ticks % 40 == 0) {
            if (s.travelled / 2 > limit("max-speed")) flag(p, "Speed");
            s.travelled = 0;
        }

        if (exempt || p.isInWater() || p.isInLava() || p.isClimbing() || p.hasPotionEffect(PotionEffectType.LEVITATION)
                || p.hasPotionEffect(PotionEffectType.SLOW_FALLING) || now.getBlock().getType() == Material.COBWEB || supported(p)) {
            s.airTicks = 0;
            s.ground = now;
            return;
        }
        if (++s.airTicks > 40 && now.getY() - before.getY() > -0.05) {
            flag(p, "Fly");
            if (s.ground != null) p.teleport(s.ground);
            s.airTicks = 0;
        }
    }

    private boolean supported(Player p) {
        BoundingBox b = p.getBoundingBox();
        for (double x : new double[]{b.getMinX() - 0.1, b.getMaxX() + 0.1})
            for (double z : new double[]{b.getMinZ() - 0.1, b.getMaxZ() + 0.1})
                for (double down : new double[]{0.1, 0.6})
                    if (!p.getWorld().getBlockAt(Location.locToBlock(x), Location.locToBlock(b.getMinY() - down), Location.locToBlock(z)).isEmpty())
                        return true;
        return !p.getNearbyEntities(1, 1.5, 1).stream().filter(en -> en instanceof Boat || en instanceof Shulker).toList().isEmpty();
    }

    private void dupe(Player p) {
        if (p.getGameMode() == GameMode.CREATIVE) return;
        for (ItemStack item : p.getInventory().getContents()) {
            if (item == null || item.getAmount() <= item.getMaxStackSize()) continue;
            flag(p, "Dupe (illegal stack of " + item.getAmount() + ")");
            item.setAmount(item.getMaxStackSize());
        }
    }

    /** Stops the server sending distant players who are behind walls. */
    private void antiEsp() {
        double near = plugin.getConfig().getDouble("anti-esp-distance");
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            for (Player other : viewer.getWorld().getPlayers()) {
                if (other == viewer || (plugin.vanish.isVanished(other) && !viewer.hasPermission("guardac.staff"))) continue;
                boolean show = viewer.getGameMode() == GameMode.SPECTATOR || viewer.hasPermission("guardac.staff") || other.isGlowing()
                        || viewer.getLocation().distanceSquared(other.getLocation()) < near * near || viewer.hasLineOfSight(other);
                if (show) viewer.showEntity(plugin, other);
                else viewer.hideEntity(plugin, other);
            }
        }
    }
}
