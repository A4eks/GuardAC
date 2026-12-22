package dev.guardac;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.Consumer;

public class Gui implements Listener {
    record Option(String reason, long hours, boolean ip) {}
    record Spot(Location at, GameMode mode) {}

    static class Menu implements InventoryHolder {
        final Map<Integer, Consumer<Player>> actions = new HashMap<>();
        final Inventory inv;
        Menu(String title) { inv = Bukkit.createInventory(this, 27, Component.text(title)); }
        @Override public Inventory getInventory() { return inv; }
        void set(int slot, ItemStack item, Consumer<Player> action) {
            inv.setItem(slot, item);
            if (action != null) actions.put(slot, action);
        }
        void open(Player p) {
            for (int i = 0; i < 27; i++)
                if (inv.getItem(i) == null) inv.setItem(i, icon(Material.GRAY_STAINED_GLASS_PANE, " "));
            p.openInventory(inv);
        }
    }

    private static final List<Option> MUTES = List.of(new Option("Spam", 1, false), new Option("Toxicity", 12, false),
            new Option("Slurs", 168, false), new Option("Advertising", 0, false));
    private static final List<Option> BANS = List.of(new Option("Cheating", 720, false), new Option("Refused screenshare", 336, false),
            new Option("Gameplay rules", 72, false), new Option("Raiding", 0, false));
    private static final List<Option> MAJOR = List.of(new Option("Duping", 0, false), new Option("Seed finding", 2160, false),
            new Option("Ban evasion", 0, false), new Option("IP ban", 0, true));

    private final GuardAC plugin;
    private final Map<UUID, Spot> returns = new HashMap<>();

    Gui(GuardAC plugin) { this.plugin = plugin; }

    static ItemStack icon(Material type, String name, String... lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(GuardAC.text(name));
        meta.lore(Arrays.stream(lore).map(GuardAC::text).toList());
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("guardac.staff")) return;
        var action = m.actions.get(e.getRawSlot());
        if (action != null) Bukkit.getScheduler().runTask(plugin, () -> action.accept(p));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    void punish(Player staff, UUID id, String name) {
        var r = plugin.record(id, name);
        String status = r.active("ban") != null ? "§cBanned" : r.active("mute") != null ? "§eMuted" : "§aClean";
        Menu m = new Menu("PUNISH ▶ " + name);
        m.set(4, icon(Material.PLAYER_HEAD, "§9" + name, "§8PLAYER", "", "§fStatus: " + status, "", "§9History:",
                "§9• §fBans: §b" + r.count("ban"), "§9• §fMutes: §b" + r.count("mute"), "§9• §fWarnings: §b" + r.count("warn")), null);
        m.set(11, icon(Material.IRON_SWORD, "§9Bans", "§8CATEGORY", "", "§fCheating, screenshares and gameplay rules.", "", "§9» §fClick to Open"),
                s -> category(s, id, name, "ban", BANS));
        m.set(13, icon(Material.WRITABLE_BOOK, "§9Mutes", "§8CATEGORY", "", "§fSpam, toxicity, slurs and chat rules.", "", "§9» §fClick to Open"),
                s -> category(s, id, name, "mute", MUTES));
        boolean admin = staff.hasPermission("guardac.admin");
        m.set(15, icon(Material.WITHER_SKELETON_SKULL, "§9Major Bans", "§8CATEGORY", "", "§fDuping, seed finding, evasion and IP bans.", "",
                admin ? "§9» §fClick to Open" : "§c✖ §7Requires §fAdmin+"), admin ? s -> category(s, id, name, "ban", MAJOR) : null);
        m.set(20, icon(Material.YELLOW_DYE, "§eWarn"), s -> confirm(s, id, name, "warn", new Option("Staff warning", 0, false)));
        m.set(22, icon(Material.BARRIER, "§cClose"), Player::closeInventory);
        m.set(24, icon(Material.CLOCK, "§9History"), s -> history(s, id, name));
        m.open(staff);
    }

    private void category(Player staff, UUID id, String name, String type, List<Option> options) {
        Menu m = new Menu("PUNISH ▶ " + name);
        for (int i = 0; i < options.size(); i++) {
            Option o = options.get(i);
            m.set(10 + i * 2, icon(Material.PAPER, "§9" + o.reason(), "§fDuration: " + (o.hours() == 0 ? "permanent" : o.hours() + "h")),
                    s -> confirm(s, id, name, type, o));
        }
        m.set(22, icon(Material.ARROW, "§7Back"), s -> punish(s, id, name));
        m.open(staff);
    }

    private void confirm(Player staff, UUID id, String name, String type, Option o) {
        Menu m = new Menu("CONFIRM ▶ " + name);
        m.set(11, icon(Material.LIME_CONCRETE, "§aConfirm", "§fType: §b" + type, "§fReason: §b" + o.reason()), s -> apply(s, id, name, type, o));
        m.set(15, icon(Material.RED_CONCRETE, "§cCancel"), s -> punish(s, id, name));
        m.open(staff);
    }

    private void history(Player staff, UUID id, String name) {
        Menu m = new Menu("HISTORY ▶ " + name);
        var list = plugin.record(id, name).history;
        for (int i = list.size() - 1, slot = 0; i >= 0 && slot < 18; i--, slot++) {
            var p = list.get(i);
            m.set(slot, icon(Material.PAPER, "§9" + p.type.toUpperCase(Locale.ROOT), "§fReason: §b" + p.reason, "§fBy: §b" + p.by,
                    "§fStatus: " + (p.type.equals("warn") ? "§eWarning" : p.active() ? "§cActive (" + p.left() + ")" : "§aEnded")), null);
        }
        m.set(22, icon(Material.ARROW, "§7Back"), s -> punish(s, id, name));
        m.open(staff);
    }

    private void apply(Player staff, UUID id, String name, String type, Option o) {
        staff.closeInventory();
        var r = plugin.record(id, name);
        Player target = Bukkit.getPlayer(id);
        if (target == staff || (target != null && target.hasPermission("guardac.staff") && !staff.hasPermission("guardac.admin"))) {
            staff.sendMessage("You can't punish that player.");
            return;
        }
        if (!type.equals("warn") && r.active(type) != null) {
            staff.sendMessage("Already punished.");
            return;
        }
        var p = new GuardAC.Punishment();
        p.type = type;
        p.reason = o.reason();
        p.by = staff.getName();
        p.ip = o.ip();
        p.until = o.hours() == 0 ? 0 : System.currentTimeMillis() + o.hours() * 3_600_000;
        r.history.add(p);
        plugin.save();
        staff.sendMessage(GuardAC.text("§aApplied " + type + " to " + name));
        if (type.equals("warn") && target != null) target.sendMessage(GuardAC.text("§eYou have been warned by staff."));
        if (type.equals("ban")) {
            if (target != null) smash(target, p);
            else announce(name);
        }
    }

    private void announce(String name) { Bukkit.broadcast(GuardAC.text("§c" + name + " §fHas been smashed into an ban")); }

    private void smash(Player target, GuardAC.Punishment ban) {
        Location at = target.getLocation();
        at.setYaw(0);
        at.setPitch(0);
        String name = target.getName();
        ItemDisplay mace = at.getWorld().spawn(at.clone().add(0, 8, 0), ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.MACE));
            d.setPersistent(false);
            d.setTeleportDuration(10);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f((float) (Math.PI * 0.75), 0, 0, 1),
                    new Vector3f(6, 6, 6), new AxisAngle4f()));
        });
        var tasks = Bukkit.getScheduler();
        tasks.runTaskLater(plugin, () -> mace.teleport(at.clone().add(0, 1.5, 0)), 3);
        tasks.runTaskLater(plugin, () -> {
            at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
            at.getWorld().playSound(at, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 4, 1);
            if (target.isOnline()) target.kick(GuardAC.text(GuardAC.screen(ban)));
            announce(name);
        }, 13);
        tasks.runTaskLater(plugin, mace::remove, 30);
    }

    void sus(Player staff) {
        Menu m = new Menu("SUSPECTS");
        int[] slot = {0};
        plugin.checks.flags.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue().time, a.getValue().time)).forEach(e -> {
            Player t = Bukkit.getPlayer(e.getKey());
            if (t == null || t == staff || slot[0] >= 27) return;
            var f = e.getValue();
            ItemStack head = icon(Material.PLAYER_HEAD, "§9" + t.getName(), "§fReason: §c" + f.reason,
                    "§fLast flag: §b" + (System.currentTimeMillis() - f.time) / 1000 + "s ago", "§fFlags: §b" + f.total, "", "§9» §fClick to spectate");
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(t);
            head.setItemMeta(meta);
            m.set(slot[0]++, head, s -> {
                s.closeInventory();
                if (!t.isOnline()) return;
                returns.putIfAbsent(s.getUniqueId(), new Spot(s.getLocation(), s.getGameMode()));
                s.setGameMode(GameMode.SPECTATOR);
                s.teleport(t.getLocation());
                s.sendMessage("Use /sus back to return.");
            });
        });
        if (slot[0] == 0) m.set(13, icon(Material.LIME_DYE, "§aNobody is flagged"), null);
        m.open(staff);
    }

    void back(Player p) {
        Spot s = returns.remove(p.getUniqueId());
        if (s == null) return;
        p.teleport(s.at());
        p.setGameMode(s.mode());
    }
}
