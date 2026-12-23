package dev.guardac;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** Owner-only sword that kills any living thing in one hit. */
public class AngelSword implements Listener {
    private final GuardAC plugin;
    private final NamespacedKey key;

    AngelSword(GuardAC plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "angel_sword");
    }

    private boolean isSword(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    void give(Player p) {
        plugin.reloadConfig();
        if (!plugin.hammer.isOwner(p)) {
            GuardAC.msg(p, "§cOnly an owner listed in config.yml can use this.");
            return;
        }
        ItemStack sword = Gui.icon(Material.NETHERITE_SWORD, "§e§lANGEL SWORD", "§8OWNER ITEM", "", "§7Defeats anything in one hit.");
        ItemMeta meta = sword.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.BOOLEAN, true);
        meta.setUnbreakable(true);
        meta.setEnchantmentGlintOverride(true);
        BanHammer.skin(meta, "angel_sword");
        sword.setItemMeta(meta);
        boolean added = p.getInventory().addItem(sword).isEmpty();
        GuardAC.msg(p, added ? "You received the §e§lAngel Sword§7." : "§cYour inventory is full.");
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !isSword(p.getInventory().getItemInMainHand())) return;
        if (!plugin.hammer.isOwner(p) || !(e.getEntity() instanceof LivingEntity target)) return;
        if (target instanceof Player t && (t.getGameMode() == GameMode.CREATIVE || t.getGameMode() == GameMode.SPECTATOR)) return;
        e.setCancelled(true);
        var at = target.getLocation().add(0, 1, 0);
        at.getWorld().spawnParticle(Particle.END_ROD, at, 40, 0.3, 0.6, 0.3, 0.1);
        at.getWorld().playSound(at, Sound.BLOCK_BEACON_POWER_SELECT, 1, 1.8f);
        target.setKiller(p);
        target.setHealth(0); // ignores armour and totems
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isSword(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }
}
