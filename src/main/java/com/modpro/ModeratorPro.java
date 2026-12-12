package com.modpro;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ModeratorPro extends JavaPlugin {

    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");

    private PunishmentManager manager;
    private PunishService service;
    private DiscordWebhook webhook;
    private ModCommands commands;
    private PunishGUI gui;

    // Çalışma zamanı durumları
    public final Set<UUID> frozen = ConcurrentHashMap.newKeySet();
    public final Set<UUID> vanished = ConcurrentHashMap.newKeySet();
    public final Set<UUID> staffChat = ConcurrentHashMap.newKeySet();
    public final Set<UUID> invseeReadOnly = ConcurrentHashMap.newKeySet();
    public volatile boolean chatLocked = false;
    public volatile int slowmode = 0;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        manager = new PunishmentManager(this);
        manager.load();
        webhook = new DiscordWebhook(this);
        service = new PunishService(this);
        commands = new ModCommands(this);
        gui = new PunishGUI(this);

        for (String name : getDescription().getCommands().keySet()) {
            PluginCommand c = getCommand(name);
            if (c != null) {
                c.setExecutor(commands);
                c.setTabCompleter(commands);
            }
        }

        Bukkit.getPluginManager().registerEvents(new PlayerListener(this), this);
        Bukkit.getPluginManager().registerEvents(gui, this);
        getLogger().info("ModeratorPro aktif! Sunucu sürümü: " + Bukkit.getBukkitVersion());
    }

    @Override
    public void onDisable() {
        if (manager != null) manager.shutdown();
        if (webhook != null) webhook.shutdown();
    }

    public PunishmentManager manager() { return manager; }
    public PunishService service() { return service; }
    public DiscordWebhook webhook() { return webhook; }
    public ModCommands commands() { return commands; }
    public PunishGUI gui() { return gui; }

    // ───────────── Yardımcılar ─────────────

    public static String color(String s) {
        if (s == null) return "";
        Matcher m = HEX.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            StringBuilder r = new StringBuilder("§x");
            for (char ch : m.group(1).toCharArray()) r.append('§').append(ch);
            m.appendReplacement(sb, Matcher.quoteReplacement(r.toString()));
        }
        m.appendTail(sb);
        return ChatColor.translateAlternateColorCodes('&', sb.toString());
    }

    public String msg(String key, String... kv) {
        String s = getConfig().getString("messages." + key, "&c[Eksik mesaj: " + key + "]");
        s = s.replace("%prefix%", getConfig().getString("prefix", ""));
        for (int i = 0; i + 1 < kv.length; i += 2) s = s.replace(kv[i], kv[i + 1]);
        return color(s);
    }

    public static String staffName(CommandSender s) {
        return (s instanceof Player) ? s.getName() : "Konsol";
    }

    public void notifyStaff(String message) {
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.hasPermission("modpro.notify")) o.sendMessage(message);
        }
        Bukkit.getConsoleSender().sendMessage(message);
    }

    public void sendStaffChat(String from, String message) {
        String out = color(getConfig().getString("staffchat-format", "&8[&bYetkili&8] &7%player%&8: &f%message%")
                .replace("%player%", from).replace("%message%", message));
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.hasPermission("modpro.staffchat")) o.sendMessage(out);
        }
        Bukkit.getConsoleSender().sendMessage(out);
    }
}
