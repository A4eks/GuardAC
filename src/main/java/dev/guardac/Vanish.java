package dev.guardac;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;

/** Staff vanish. Stays on after relogging until toggled off. */
public class Vanish implements Listener {
    private final GuardAC plugin;
    private final NamespacedKey key;

    Vanish(GuardAC plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "vanished");
    }

    boolean isVanished(Player p) { return p.getPersistentDataContainer().has(key); }

    void toggle(Player p) {
        boolean on = !isVanished(p);
        if (on) p.getPersistentDataContainer().set(key, PersistentDataType.BOOLEAN, true);
        else p.getPersistentDataContainer().remove(key);
        apply(p, on);
        p.sendMessage(GuardAC.text(on ? "§c§lANTICHEAT §8- §fVanish §aON" : "§c§lANTICHEAT §8- §fVanish §cOFF"));
    }

    private void apply(Player p, boolean on) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == p) continue;
            if (on && !other.hasPermission("guardac.staff")) other.hidePlayer(plugin, p);
            else other.showPlayer(plugin, p);
        }
        p.setCollidable(!on);
        p.setSleepingIgnored(on);
        boolean canFly = on || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR;
        p.setAllowFlight(canFly);
        if (!canFly) p.setFlying(false);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        for (Player other : Bukkit.getOnlinePlayers())
            if (other != p && isVanished(other) && !p.hasPermission("guardac.staff")) p.hidePlayer(plugin, other);
        if (!isVanished(p)) return;
        e.joinMessage(null);
        apply(p, true);
        p.sendMessage(GuardAC.text("§c§lANTICHEAT §8- §fYou are still vanished."));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (isVanished(e.getPlayer())) e.quitMessage(null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent e) {
        Player p = e.getPlayer();
        // Changing game mode resets flight, so restore it on the next tick
        if (isVanished(p)) Bukkit.getScheduler().runTask(plugin, () -> p.setAllowFlight(true));
    }

    @EventHandler
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() instanceof Player p && isVanished(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && isVanished(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onStep(PlayerInteractEvent e) {
        if (e.getAction() == Action.PHYSICAL && isVanished(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent e) {
        if (isVanished(e.getPlayer())) e.message(null);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (isVanished(e.getEntity())) e.deathMessage(null);
    }
}
