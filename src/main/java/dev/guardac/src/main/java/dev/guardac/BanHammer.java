package dev.guardac;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** Owner-only mace: hit a player to open a permanent ban confirmation. */
public class BanHammer implements Listener {
    private final GuardAC plugin;
    private final NamespacedKey key;

    BanHammer(GuardAC plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "ban_hammer");
    }

    boolean isOwner(Player p) {
        return plugin.getConfig().getStringList("owners").stream().anyMatch(p.getName()::equalsIgnoreCase);
    }

    private boolean isHammer(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    /** Tells the resource pack to draw this mace as the Ban Hammer. Without the pack it looks like a normal mace. */
    static void skin(ItemMeta meta, String look) {
        var model = meta.getCustomModelDataComponent();
        model.setStrings(java.util.List.of(look));
        meta.setCustomModelDataComponent(model);
    }

    void give(Player p) {
        plugin.reloadConfig(); // pick up edits without a restart
        if (!isOwner(p)) {
            GuardAC.msg(p, "§cNot an owner. Your name: §f" + p.getName() + " §cOwners read: §f"
                    + plugin.getConfig().getStringList("owners"));
            return;
        }
        for (ItemStack item : p.getInventory().getContents()) {
            if (isHammer(item)) {
                GuardAC.msg(p, "You already have the Ban Hammer.");
                return;
            }
        }
        ItemStack hammer = Gui.icon(Material.MACE, "§4§lBAN HAMMER", "§8OWNER ITEM", "", "§7Hit a player to ban them.", "", "§c» §fPermanent ban");
        ItemMeta meta = hammer.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.BOOLEAN, true);
        meta.setEnchantmentGlintOverride(true);
        skin(meta, "ban_hammer");
        hammer.setItemMeta(meta);
        boolean added = p.getInventory().addItem(hammer).isEmpty();
        GuardAC.msg(p, added ? "You received the §4§lBan Hammer§7." : "§cYour inventory is full.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !isHammer(p.getInventory().getItemInMainHand())) return;
        e.setCancelled(true); // the hammer never deals damage
        if (e.getEntity() instanceof Player target && isOwner(p)) plugin.gui.hammer(p, target);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isHammer(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }
}
