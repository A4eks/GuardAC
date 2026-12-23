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
    record Option(String reason, Material icon, String about, boolean ip, long... minutes) {}
    record Spot(Location at, GameMode mode) {}

    static class Menu implements InventoryHolder {
        final Map<Integer, Consumer<Player>> actions = new HashMap<>();
        final Inventory inv;
        private final Material border;
        Menu(String title) {
            inv = Bukkit.createInventory(this, 54, GuardAC.text(title));
            border = title.contains("Major") ? Material.PURPLE_STAINED_GLASS_PANE
                    : title.contains("Mutes") ? Material.ORANGE_STAINED_GLASS_PANE
                    : title.contains("Bans") || title.contains("ᴄᴏɴꜰɪʀᴍ") ? Material.RED_STAINED_GLASS_PANE
                    : Material.LIGHT_BLUE_STAINED_GLASS_PANE;
        }
        @Override public Inventory getInventory() { return inv; }
        void set(int slot, ItemStack item, Consumer<Player> action) {
            inv.setItem(slot, item);
            if (action != null) actions.put(slot, action);
        }
        void open(Player p) {
            for (int i = 0; i < 54; i++)
                if (inv.getItem(i) == null) {
                    boolean edge = i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8;
                    inv.setItem(i, icon(edge ? border : Material.GRAY_STAINED_GLASS_PANE, " "));
                }
            p.openInventory(inv);
            p.playSound(p.getLocation(), Sound.BLOCK_BARREL_OPEN, 0.4f, 1.6f);
        }
    }

    private static final long H = 60, D = 1440, PERM = 0;

    private static final List<Option> MUTES = List.of(
            new Option("Spamming", Material.PAPER, "Use when a player sends the same message over and over.", false, 30, H, D, 7 * D, PERM),
            new Option("Toxicity", Material.BELL, "Use when a player insults or harasses others.", false, H, 12 * H, 3 * D, 14 * D, PERM),
            new Option("Slurs", Material.NAME_TAG, "Use when a player says slurs or hate speech.", false, 7 * D, 30 * D, PERM),
            new Option("Advertising", Material.OAK_SIGN, "Use when a player advertises other servers or links.", false, D, 7 * D, 30 * D, PERM));
    private static final List<Option> BANS = List.of(
            new Option("Direct Cheating", Material.NETHERITE_SWORD, "Use when a player uses a hacked client or cheat mods, like killaura, auto totem, reach, fly or auto clickers.", false, 7 * D, 14 * D, 30 * D, PERM),
            new Option("Refused Screenshare", Material.SPYGLASS, "Use when a player refuses or leaves a screenshare.", false, 14 * D, 30 * D, PERM),
            new Option("Gameplay Rules", Material.WRITABLE_BOOK, "Use when a player breaks another gameplay rule.", false, D, 3 * D, 7 * D, 30 * D, PERM),
            new Option("Raiding", Material.TNT, "Use when a player raids where the server rules forbid it.", false, 3 * D, 14 * D, 30 * D, PERM));
    private static final List<Option> MAJOR = List.of(
            new Option("Duping", Material.ENDER_CHEST, "Use when a player duplicates items.", false, 30 * D, 90 * D, PERM),
            new Option("Seed Finding", Material.FILLED_MAP, "Use when a player uses the world seed to find things.", false, 30 * D, 90 * D, PERM),
            new Option("Ban Evasion", Material.ENDER_PEARL, "Use when a player joins on another account to dodge a ban.", false, 30 * D, PERM),
            new Option("IP Ban", Material.BEDROCK, "Use for serious repeat offenders. Also blocks their IP address.", true, 30 * D, 90 * D, PERM));
    private static final Option WARNING = new Option("Warning", Material.YELLOW_DYE, "Use for a minor first mistake.", false);

    private final GuardAC plugin;
    private final Map<UUID, Long> lastClick = new HashMap<>();
    private final Map<UUID, Spot> returns = new HashMap<>();

    Gui(GuardAC plugin) { this.plugin = plugin; }

    /** Minecraft italicises custom names and lore unless told not to. */
    private static Component upright(String s) {
        return GuardAC.text(s).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false);
    }

    private static String smallCaps(String s) {
        String small = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) out.append(c >= 'A' && c <= 'Z' ? small.charAt(c - 'A') : c);
        return out.toString();
    }

    static ItemStack icon(Material type, String name, String... lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(upright(name));
        // A grey all-caps line is a label such as PLAYER or CATEGORY
        meta.lore(Arrays.stream(lore).map(l -> upright(l.matches("§8[A-Z ]+") ? "§8" + smallCaps(l.substring(2)) : l)).toList());
        if (type.name().endsWith("GLASS_PANE")) meta.setHideTooltip(true);
        // Hide the attack damage and speed text on weapon icons
        meta.setAttributeModifiers(com.google.common.collect.ImmutableMultimap.of());
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("guardac.staff")) return;
        ItemStack clicked = e.getCurrentItem();
        if (clicked == null || e.getRawSlot() >= 54 || clicked.getType().name().endsWith("GLASS_PANE")) return;
        var action = m.actions.get(e.getRawSlot());
        if (action == null) {
            // The only locked button is Major Bans for non-admins
            if (clicked.getType() == Material.WITHER_SKELETON_SKULL) play(p, Sound.ENTITY_VILLAGER_NO, 1);
            return;
        }
        // Ignore very fast second clicks so a double-click can't confirm a punishment
        long now = System.currentTimeMillis();
        if (now - lastClick.getOrDefault(p.getUniqueId(), 0L) < 200) return;
        lastClick.put(p.getUniqueId(), now);
        switch (clicked.getType()) {
            case LIME_CONCRETE -> play(p, Sound.ENTITY_PLAYER_LEVELUP, 1.4f);
            case RED_CONCRETE, BARRIER, ARROW -> play(p, Sound.UI_BUTTON_CLICK, 0.7f);
            default -> play(p, Sound.UI_BUTTON_CLICK, 1.3f);
        }
        Bukkit.getScheduler().runTask(plugin, () -> action.accept(p));
    }

    private static void play(Player p, Sound sound, float pitch) {
        p.playSound(p.getLocation(), sound, 0.7f, pitch);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    private ItemStack head(UUID id, String name) {
        var r = plugin.record(id, name);
        String status = r.active("ban") != null ? "§cBanned" : r.active("mute") != null ? "§eMuted" : "§aClean";
        ItemStack head = icon(Material.PLAYER_HEAD, "§9" + name, "§8PLAYER", "", "§fStatus: " + status, "", "§9History:",
                "§9• §fBans: §b" + r.count("ban"), "§9• §fMutes: §b" + r.count("mute"), "§9• §fWarnings: §b" + r.count("warn"));
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwningPlayer(Bukkit.getOfflinePlayer(id));
        head.setItemMeta(meta);
        return head;
    }

    void punish(Player staff, UUID id, String name) {
        Menu m = new Menu("§9§l" + smallCaps("PUNISH") + " §8▶ §8" + name);
        m.set(4, head(id, name), null);
        m.set(20, icon(Material.IRON_SWORD, "§9Bans", "§8CATEGORY", "", "§fCheating, screenshares and gameplay rules.", "", "§9» §fClick to Open"),
                s -> category(s, id, name, "Bans", "ban", BANS));
        m.set(22, icon(Material.WRITABLE_BOOK, "§9Mutes", "§8CATEGORY", "", "§fSpam, toxicity, slurs and chat rules.", "", "§9» §fClick to Open"),
                s -> category(s, id, name, "Mutes", "mute", MUTES));
        boolean admin = staff.hasPermission("guardac.admin");
        m.set(24, icon(Material.WITHER_SKELETON_SKULL, "§9Major Bans", "§8CATEGORY", "", "§fDuping, seed finding, evasion and IP bans.", "",
                admin ? "§9» §fClick to Open" : "§c✖ §7Requires §fAdmin+"), admin ? s -> category(s, id, name, "Major Bans", "ban", MAJOR) : null);
        m.set(38, option(id, name, "warn", WARNING), s -> confirm(s, id, name, "warn", WARNING));
        m.set(42, icon(Material.CLOCK, "§9History", "§fSee past punishments."), s -> history(s, id, name));
        m.set(49, icon(Material.BARRIER, "§cClose"), Player::closeInventory);
        m.open(staff);
    }

    /** How many times this player was already punished for this reason. */
    private int offences(UUID id, String name, String type, Option o) {
        return (int) plugin.record(id, name).history.stream()
                .filter(p -> !p.lifted && p.type.equals(type) && p.reason.equals(o.reason())).count();
    }

    private static long next(Option o, int offences) { return o.minutes()[Math.min(offences, o.minutes().length - 1)]; }

    private static String time(long m) {
        if (m == PERM) return "Permanent";
        long n = m % D == 0 ? m / D : m % H == 0 ? m / H : m;
        String unit = m % D == 0 ? "day" : m % H == 0 ? "hour" : "minute";
        return n + " " + unit + (n == 1 ? "" : "s");
    }

    private ItemStack option(UUID id, String name, String type, Option o) {
        List<String> lore = new ArrayList<>(List.of("§8PUNISHMENT", ""));
        String line = "";
        for (String word : o.about().split(" ")) {
            if (line.length() + word.length() > 34) {
                lore.add("§f" + line.trim());
                line = "";
            }
            line += word + " ";
        }
        lore.add("§f" + line.trim());
        lore.add("");
        int done = offences(id, name, type, o);
        if (o.minutes().length == 0) {
            lore.add("§9Warnings so far: §b" + done);
        } else {
            lore.add(type.equals("mute") ? "§9Mute Times:" : "§9Ban Times:");
            String[] nth = {"1st", "2nd", "3rd", "4th", "5th"};
            int current = Math.min(done, o.minutes().length - 1);
            for (int i = 0; i < o.minutes().length; i++)
                lore.add("§9• §f" + nth[i] + " Offence: §b" + time(o.minutes()[i]) + (i == current ? " §a◀ Next" : ""));
        }
        lore.add("");
        lore.add("§9» §fClick to Punish");
        ItemStack item = icon(o.icon(), "§9" + o.reason(), lore.toArray(String[]::new));
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return item;
    }

    private void category(Player staff, UUID id, String name, String title, String type, List<Option> options) {
        Menu m = new Menu("§9§l" + smallCaps("PUNISH") + " §8▶ §8" + title);
        m.set(4, head(id, name), null);
        int[] slots = {19, 21, 23, 25};
        for (int i = 0; i < options.size(); i++) {
            Option o = options.get(i);
            m.set(slots[i], option(id, name, type, o), s -> confirm(s, id, name, type, o));
        }
        m.set(49, icon(Material.ARROW, "§7Back"), s -> punish(s, id, name));
        m.open(staff);
    }

    private void confirm(Player staff, UUID id, String name, String type, Option o) {
        Menu m = new Menu("§9§l" + smallCaps("CONFIRM") + " §8▶ §8" + name);
        m.set(4, head(id, name), null);
        String length = type.equals("warn") ? "Warning only" : time(next(o, offences(id, name, type, o)));
        m.set(20, icon(Material.LIME_CONCRETE, "§aConfirm", "§fReason: §b" + o.reason(), "§fLength: §b" + length),
                s -> apply(s, id, name, type, o));
        m.set(24, icon(Material.RED_CONCRETE, "§cCancel"), s -> punish(s, id, name));
        m.open(staff);
    }

    void hammer(Player owner, Player target) {
        Option o = new Option("Ban Hammer", Material.MACE, "Banned by the owner.", false, PERM);
        confirm(owner, target.getUniqueId(), target.getName(), "ban", o);
    }

    private void history(Player staff, UUID id, String name) {
        Menu m = new Menu("§9§l" + smallCaps("HISTORY") + " §8▶ §8" + name);
        var list = plugin.record(id, name).history;
        for (int i = list.size() - 1, slot = 0; i >= 0 && slot < 45; i--, slot++) {
            var p = list.get(i);
            m.set(slot, icon(Material.PAPER, "§9" + p.type.toUpperCase(Locale.ROOT), "§fReason: §b" + p.reason, "§fBy: §b" + p.by,
                    "§fStatus: " + (p.type.equals("warn") ? "§eWarning" : p.active() ? "§cActive (" + p.left() + ")" : "§aEnded")), null);
        }
        m.set(49, icon(Material.ARROW, "§7Back"), s -> punish(s, id, name));
        m.open(staff);
    }

    private void apply(Player staff, UUID id, String name, String type, Option o) {
        staff.closeInventory();
        var r = plugin.record(id, name);
        Player target = Bukkit.getPlayer(id);
        if (target == staff || (target != null && target.hasPermission("guardac.staff") && !staff.hasPermission("guardac.admin"))) {
            GuardAC.msg(staff, "§cYou can't punish that player.");
            return;
        }
        if (!type.equals("warn") && r.active(type) != null) {
            play(staff, Sound.ENTITY_VILLAGER_NO, 1);
            GuardAC.msg(staff, "§cThat player is already punished.");
            return;
        }
        var p = new GuardAC.Punishment();
        p.type = type;
        p.reason = o.reason();
        p.by = staff.getName();
        p.ip = o.ip();
        long minutes = type.equals("warn") ? PERM : next(o, offences(id, name, type, o));
        p.until = minutes == PERM ? 0 : System.currentTimeMillis() + minutes * 60_000;
        r.history.add(p);
        plugin.save();
        GuardAC.msg(staff, switch (type) {
            case "ban" -> "Banned §a";
            case "mute" -> "Muted §a";
            default -> "Warned §a";
        } + name + " §7for §f" + p.reason + (type.equals("warn") ? "" : " §7(" + p.left() + ")"));
        if (type.equals("warn") && target != null) GuardAC.msg(target, "§eYou have been warned by staff.");
        if (type.equals("ban")) {
            if (target != null) smash(target, p);
            else announce(name);
        }
    }

    private void announce(String name) { Bukkit.broadcast(GuardAC.text(GuardAC.PREFIX + "§c" + name + " §fHas been banned by the ban hammer")); }

    /** Tilt 0 = head pointing down. */
    private static Transformation pose(float size, float tilt) {
        return new Transformation(new Vector3f(), new AxisAngle4f((float) (Math.PI) + tilt, 0, 0, 1),
                new Vector3f(size, size, size), new AxisAngle4f());
    }

    private static void animate(ItemDisplay d, int ticks, float size, float tilt) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(pose(size, tilt));
    }

    private void smash(Player target, GuardAC.Punishment ban) {
        Location at = target.getLocation();
        at.setPitch(0);
        var world = at.getWorld();
        String name = target.getName();
        ItemDisplay mace = world.spawn(new Location(world, at.getX(), at.getY() + 6, at.getZ()), ItemDisplay.class, d -> {
            ItemStack hammer = new ItemStack(Material.MACE);
            ItemMeta meta = hammer.getItemMeta();
            BanHammer.skin(meta, "ban_hammer_falling");
            hammer.setItemMeta(meta);
            d.setItemStack(hammer);
            d.setPersistent(false);
            d.setTeleportDuration(4);
            d.setBillboard(org.bukkit.entity.Display.Billboard.VERTICAL);
            d.setTransformation(pose(0.1f, 0));
        });
        Location top = mace.getLocation();
        int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            int tick = t[0]++;
            // Hold the player still until impact
            if (tick < 40 && target.isOnline() && target.getWorld() == world && target.getLocation().distanceSquared(at) > 0.25)
                target.teleport(at);
            if (tick == 2) { // appear and grow
                animate(mace, 10, 1.5f, 0);
                world.playSound(at, Sound.BLOCK_BEACON_ACTIVATE, 3, 0.6f);
            }
            if (tick == 14) { // wind up
                animate(mace, 18, 1.8f, -1.2f);
                mace.teleport(top.clone().add(0, 2, 0));
                world.playSound(at, Sound.ENTITY_WARDEN_SONIC_CHARGE, 3, 1);
            }
            if (tick < 36) { // spiral around the victim
                double a = tick * 0.5;
                world.spawnParticle(Particle.SOUL_FIRE_FLAME, at.clone().add(Math.cos(a) * 1.5, tick * 0.07, Math.sin(a) * 1.5), 3, 0, 0, 0, 0);
            }
            if (tick == 36) { // slam
                animate(mace, 4, 2, 0.25f);
                mace.teleport(new Location(world, at.getX(), at.getY() + 3.5, at.getZ()));
                world.playSound(at, Sound.ITEM_TRIDENT_RIPTIDE_3, 3, 0.5f);
            }
            if (tick == 40) { // impact
                world.strikeLightningEffect(at);
                world.spawnParticle(Particle.EXPLOSION_EMITTER, at, 2);
                world.playSound(at, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 5, 0.8f);
                world.playSound(at, Sound.BLOCK_ANVIL_LAND, 3, 0.5f);
                animate(mace, 3, 2, -0.15f); // recoil
                if (target.isOnline()) target.kick(GuardAC.text(GuardAC.screen(ban)));
                announce(name);
            }
            if (tick >= 40 && tick <= 50) { // shockwave ring
                double radius = (tick - 39) * 0.7;
                var floor = at.clone().subtract(0, 1, 0).getBlock().getBlockData();
                var dust = floor.getMaterial().isAir() ? Material.STONE.createBlockData() : floor;
                for (int k = 0; k < 32; k++) {
                    double a = k * Math.PI / 16;
                    world.spawnParticle(Particle.BLOCK, at.clone().add(Math.cos(a) * radius, 0.2, Math.sin(a) * radius), 4, dust);
                }
            }
            if (tick == 55) animate(mace, 10, 0.1f, 6); // spin away
            if (tick >= 66) {
                mace.remove();
                task.cancel();
            }
        }, 1, 1);
    }

    void sus(Player staff) {
        Menu m = new Menu("§9§l" + smallCaps("SUSPECTS"));
        int[] slot = {0};
        plugin.checks.flags.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue().time, a.getValue().time)).forEach(e -> {
            Player t = Bukkit.getPlayer(e.getKey());
            if (t == null || t == staff || slot[0] >= 54) return;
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
                GuardAC.msg(s, "Spectating §f" + t.getName() + "§7. Use §f/sus back §7to return.");
            });
        });
        if (slot[0] == 0) m.set(22, icon(Material.LIME_DYE, "§aNobody is flagged"), null);
        m.open(staff);
    }

    void back(Player p) {
        Spot s = returns.remove(p.getUniqueId());
        if (s == null) { GuardAC.msg(p, "§cYou have nowhere to return to."); return; }
        p.teleport(s.at());
        p.setGameMode(s.mode());
        GuardAC.msg(p, "Returned to your old position.");
    }
}
