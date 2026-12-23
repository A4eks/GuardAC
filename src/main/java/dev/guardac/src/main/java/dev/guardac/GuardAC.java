package dev.guardac;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class GuardAC extends JavaPlugin implements Listener {
    static class Punishment {
        String type, reason, by;
        long until; // 0 = permanent
        boolean ip, lifted;
        boolean active() { return !lifted && (until == 0 || until > System.currentTimeMillis()); }
        String left() {
            if (until == 0) return "permanent";
            long m = Math.max(1, (until - System.currentTimeMillis()) / 60000);
            return m >= 1440 ? m / 1440 + "d " + m % 1440 / 60 + "h" : m >= 60 ? m / 60 + "h " + m % 60 + "m" : m + "m";
        }
    }
    static class Record {
        String name, ip;
        List<Punishment> history = new CopyOnWriteArrayList<>();
        Punishment active(String type) {
            for (Punishment p : history) if (p.type.equals(type) && p.active()) return p;
            return null;
        }
        long count(String type) { return history.stream().filter(p -> p.type.equals(type)).count(); }
    }

    final Map<UUID, Record> data = new ConcurrentHashMap<>();
    private final Deque<Long> joins = new ArrayDeque<>();
    private long lockedUntil;
    Checks checks;
    Gui gui;
    Vanish vanish;
    BanHammer hammer;
    AngelSword sword;

    static Component text(String s) { return LegacyComponentSerializer.legacySection().deserialize(s); }

    static final String PREFIX = "§c§lANTICHEAT §8- §7";

    static void msg(CommandSender to, String message) { to.sendMessage(text(PREFIX + message)); }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        load();
        checks = new Checks(this);
        gui = new Gui(this);
        vanish = new Vanish(this);
        hammer = new BanHammer(this);
        sword = new AngelSword(this);
        for (Listener l : new Listener[]{this, checks, gui, vanish, hammer, sword}) getServer().getPluginManager().registerEvents(l, this);
        getServer().getScheduler().runTaskTimer(this, checks::tick, 1, 1);
    }

    private Path file() { return getDataFolder().toPath().resolve("punishments.json"); }

    private void load() {
        if (!Files.exists(file())) return;
        try {
            Map<UUID, Record> saved = new Gson().fromJson(Files.readString(file()), new TypeToken<HashMap<UUID, Record>>() {}.getType());
            saved.values().forEach(r -> r.history = new CopyOnWriteArrayList<>(r.history));
            data.putAll(saved);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read punishments", e);
        }
    }

    void save() {
        try {
            // Write a temporary file first so a crash can't corrupt the punishment list
            Files.createDirectories(file().getParent());
            Path temp = file().resolveSibling("punishments.tmp");
            Files.writeString(temp, new Gson().toJson(data));
            Files.move(temp, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        catch (IOException e) { getLogger().severe("Save failed: " + e); }
    }

    Record record(UUID id, String name) {
        Record r = data.computeIfAbsent(id, k -> new Record());
        r.name = name;
        return r;
    }

    static String screen(Punishment p) {
        String line = "§8§m                                        §r";
        return line + "\n§c§lANTICHEAT\n§7You are banned from this server\n\n"
                + "§8▪ §7Reason: §f" + p.reason + "\n"
                + "§8▪ §7Banned by: §f" + p.by + "\n"
                + "§8▪ §7Time left: §e" + p.left() + "\n\n"
                + "§7Think this is a mistake? Contact the staff team.\n" + line;
    }

    /** A short kick screen in the same style. */
    static String notice(String message) { return "§c§lANTICHEAT\n\n§7" + message; }

    @EventHandler
    public void onLogin(AsyncPlayerPreLoginEvent e) {
        String ip = e.getAddress().getHostAddress();
        Record r = data.get(e.getUniqueId());
        Punishment ban = r == null ? null : r.active("ban");
        for (Record other : data.values())
            for (Punishment p : other.history)
                if (ban == null && p.ip && p.active() && ip.equals(other.ip)) ban = p;
        if (ban != null) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, text(screen(ban)));
        } else if (r == null && raid()) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, text(notice("Too many players are joining. Try again in a minute.")));
        }
    }

    private synchronized boolean raid() {
        long now = System.currentTimeMillis();
        if (now < lockedUntil) return true;
        joins.add(now);
        while (now - joins.peekFirst() > 10_000) joins.pollFirst();
        if (joins.size() > getConfig().getInt("max-joins")) lockedUntil = now + 60_000;
        return now < lockedUntil;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        record(p.getUniqueId(), p.getName()).ip = p.getAddress().getAddress().getHostAddress();
        save();
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        Record r = data.get(p.getUniqueId());
        Punishment mute = r == null ? null : r.active("mute");
        if (mute != null) {
            e.setCancelled(true);
            msg(p, "§cYou are muted: §f" + mute.reason + " §7(" + mute.left() + ")");
        } else if (!p.hasPermission("guardac.staff") && checks.spamming(p.getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        List<String> options = switch (command.getName()) {
            case "punish", "unban", "unmute" -> data.values().stream().map(r -> r.name).toList();
            case "anticheat" -> List.of("alerts");
            case "sus" -> List.of("back");
            default -> List.of();
        };
        String typed = args[0].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).sorted().toList();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName();
        if (cmd.equals("unban") || cmd.equals("unmute")) {
            if (args.length != 1) { msg(sender, "Usage: §f/" + cmd + " <player>"); return true; }
            data.values().stream().filter(r -> args[0].equalsIgnoreCase(r.name)).forEach(r ->
                    r.history.stream().filter(p -> p.type.equals(cmd.substring(2)) && p.active()).forEach(p -> p.lifted = true));
            save();
            msg(sender, (cmd.equals("unban") ? "Unbanned §a" : "Unmuted §a") + args[0]);
            return true;
        }
        if (!(sender instanceof Player p)) { msg(sender, "Only players can use this command."); return true; }
        switch (cmd) {
            case "angelsword" -> sword.give(p);
            case "banhammer" -> hammer.give(p);
            case "vanish" -> vanish.toggle(p);
            case "gms" -> {
                p.setGameMode(GameMode.SURVIVAL);
                msg(p, "Game mode set to §fSurvival");
            }
            case "gmsp" -> {
                p.setGameMode(GameMode.SPECTATOR);
                msg(p, "Game mode set to §fSpectator");
            }
            case "gmc" -> {
                p.setGameMode(GameMode.CREATIVE);
                msg(p, "Game mode set to §fCreative");
            }
            case "anticheat" -> {
                if (args.length != 1 || !args[0].equalsIgnoreCase("alerts")) { msg(p, "Usage: §f/anticheat alerts"); return true; }
                boolean on = checks.alertsOff.remove(p.getUniqueId());
                if (!on) checks.alertsOff.add(p.getUniqueId());
                msg(p, "Alerts " + (on ? "§aON" : "§cOFF"));
            }
            case "sus" -> {
                if (args.length == 1 && args[0].equalsIgnoreCase("back")) gui.back(p);
                else gui.sus(p);
            }
            case "punish" -> {
                if (args.length != 1) { msg(p, "Usage: §f/punish <player>"); return true; }
                var found = data.entrySet().stream().filter(x -> args[0].equalsIgnoreCase(x.getValue().name)).findFirst();
                if (found.isPresent()) gui.punish(p, found.get().getKey(), found.get().getValue().name);
                else msg(p, "§cThat player has never joined.");
            }
        }
        return true;
    }
}
