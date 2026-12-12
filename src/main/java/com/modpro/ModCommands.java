package com.modpro;

import com.modpro.Punishment.Type;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.logging.Level;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class ModCommands implements CommandExecutor, TabCompleter {

    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3}\\.){3}\\d{1,3}$");
    private static final List<String> DURATIONS = List.of("30m", "1h", "6h", "12h", "1d", "3d", "7d", "14d", "30d");

    /** Komut adı -> izin düğümü (modpro.<değer>) eşleşmesi; yoksa komut adı kullanılır. */
    private static final Map<String, String> PERM = Map.of(
            "unfreeze", "freeze",
            "sohbetkapat", "chat",
            "sohbetac", "chat",
            "sohbet", "chat",
            "sohbettemizle", "chat",
            "yavasmod", "slowmode",
            "cezapanel", "panel",
            "modreload", "reload"
    );

    private final ModeratorPro pl;
    private final Map<UUID, Long> reportCooldown = new HashMap<>();

    public ModCommands(ModeratorPro pl) {
        this.pl = pl;
    }

    // ═════════════════════ Komut yönlendirme ═════════════════════

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String n = cmd.getName().toLowerCase(Locale.ROOT);
        if (!s.hasPermission("modpro." + PERM.getOrDefault(n, n))) {
            s.sendMessage(pl.msg("no-permission"));
            return true;
        }
        try {
            switch (n) {
                case "ban" -> punish(s, cmd, a, Type.BAN, false);
                case "tempban" -> punish(s, cmd, a, Type.BAN, true);
                case "ipban" -> ipban(s, cmd, a);
                case "unban" -> unpunish(s, cmd, a, Type.BAN);
                case "unbanip" -> unbanip(s, cmd, a);
                case "mute" -> punish(s, cmd, a, Type.MUTE, false);
                case "tempmute" -> punish(s, cmd, a, Type.MUTE, true);
                case "unmute" -> unpunish(s, cmd, a, Type.MUTE);
                case "kick" -> punish(s, cmd, a, Type.KICK, false);
                case "warn" -> punish(s, cmd, a, Type.WARN, false);
                case "unwarn" -> unwarn(s, cmd, a);
                case "warnings" -> warnings(s, cmd, a);
                case "history" -> history(s, cmd, a);
                case "check" -> check(s, cmd, a);
                case "sohbet" -> {
                    if (a.length < 1) {
                        usage(s, cmd);
                    } else {
                        switch (a[0].toLowerCase(Locale.ROOT)) {
                            case "kapat", "kapa" -> setChat(s, true);
                            case "ac", "aç" -> setChat(s, false);
                            case "temizle" -> clearChat(s);
                            default -> usage(s, cmd);
                        }
                    }
                }
                case "sohbetkapat" -> setChat(s, true);
                case "sohbetac" -> setChat(s, false);
                case "sohbettemizle" -> clearChat(s);
                case "yavasmod" -> slowmode(s, cmd, a);
                case "freeze" -> freeze(s, cmd, a, true);
                case "unfreeze" -> freeze(s, cmd, a, false);
                case "vanish" -> vanish(s);
                case "invsee" -> invsee(s, cmd, a);
                case "staffchat" -> staffchat(s, a);
                case "report" -> report(s, cmd, a);
                case "banlist" -> list(s, a, Type.BAN, "Yasaklılar");
                case "mutelist" -> list(s, a, Type.MUTE, "Susturulanlar");
                case "alts" -> alts(s, cmd, a);
                case "kickall" -> kickall(s, a);
                case "cezapanel" -> panel(s, cmd, a);
                case "modreload" -> {
                    pl.reloadConfig();
                    pl.manager().load();
                    s.sendMessage(pl.msg("reload-done"));
                }
                default -> { }
            }
        } catch (Exception ex) {
            s.sendMessage(ModeratorPro.color("&cBir hata oluştu: " + ex.getMessage()));
            pl.getLogger().log(Level.WARNING, "Komut hatası: " + n, ex);
        }
        return true;
    }

    private void usage(CommandSender s, Command cmd) {
        s.sendMessage(pl.msg("usage", "%usage%", cmd.getUsage()));
    }

    // ═════════════════════ Ceza komutları ═════════════════════

    private void punish(CommandSender s, Command cmd, String[] a, Type type, boolean timed) {
        int idx = timed ? 2 : 1;
        if (a.length < idx) { usage(s, cmd); return; }

        long dur = -1;
        if (timed) {
            dur = TimeUtil.parse(a[1]);
            if (dur < 0) { s.sendMessage(pl.msg("invalid-time")); return; }
        }
        boolean silent = false;
        if (a.length > idx && a[idx].equalsIgnoreCase("-s")) { silent = true; idx++; }
        String reason = a.length > idx
                ? String.join(" ", Arrays.copyOfRange(a, idx, a.length))
                : pl.getConfig().getString("default-reason", "Belirtilmedi");

        Target t = Target.of(pl, a[0]);
        if (!check(s, t, type)) return;
        pl.service().apply(ModeratorPro.staffName(s), type, t, dur, reason, silent);
    }

    /** Ceza vermeden önce ortak kontroller. GUI de kullanır. */
    public boolean check(CommandSender s, Target t, Type type) {
        if (s instanceof Player p && p.getUniqueId().equals(t.uuid())) {
            s.sendMessage(pl.msg("self"));
            return false;
        }
        if (t.online() != null && t.online().hasPermission("modpro.bypass")) {
            s.sendMessage(pl.msg("bypass"));
            return false;
        }
        if (type == Type.KICK && t.online() == null) {
            s.sendMessage(pl.msg("not-online"));
            return false;
        }
        if (type == Type.BAN && pl.manager().activeOf(t.uuid(), Type.BAN) != null) {
            s.sendMessage(pl.msg("already-banned", "%player%", t.name()));
            return false;
        }
        if (type == Type.MUTE && pl.manager().activeOf(t.uuid(), Type.MUTE) != null) {
            s.sendMessage(pl.msg("already-muted", "%player%", t.name()));
            return false;
        }
        return true;
    }

    private void ipban(CommandSender s, Command cmd, String[] a) {
        if (a.length < 1) { usage(s, cmd); return; }
        int idx = 1;
        long dur = -1;
        if (a.length > 1) {
            long parsed = TimeUtil.parse(a[1]);
            if (parsed > 0) { dur = parsed; idx = 2; }
        }
        boolean silent = false;
        if (a.length > idx && a[idx].equalsIgnoreCase("-s")) { silent = true; idx++; }
        String reason = a.length > idx
                ? String.join(" ", Arrays.copyOfRange(a, idx, a.length))
                : pl.getConfig().getString("default-reason", "Belirtilmedi");

        Target t;
        if (IPV4.matcher(a[0]).matches()) {
            t = new Target(null, a[0], a[0], null);
        } else {
            t = Target.of(pl, a[0]);
            if (t.ip() == null) { s.sendMessage(pl.msg("no-ip")); return; }
            if (s instanceof Player p && p.getUniqueId().equals(t.uuid())) { s.sendMessage(pl.msg("self")); return; }
            if (t.online() != null && t.online().hasPermission("modpro.bypass")) { s.sendMessage(pl.msg("bypass")); return; }
        }
        if (pl.manager().activeIp(t.ip()) != null) { s.sendMessage(pl.msg("already-ipbanned")); return; }
        pl.service().apply(ModeratorPro.staffName(s), Type.IPBAN, t, dur, reason, silent);
    }

    private void unpunish(CommandSender s, Command cmd, String[] a, Type type) {
        if (a.length < 1) { usage(s, cmd); return; }
        Target t = Target.of(pl, a[0]);
        String staff = ModeratorPro.staffName(s);
        int c = pl.manager().deactivate(t.uuid(), type, staff);
        if (c == 0) {
            s.sendMessage(pl.msg(type == Type.BAN ? "not-banned" : "not-muted", "%player%", t.name()));
            return;
        }
        if (type == Type.MUTE && t.online() != null) {
            t.online().sendMessage(ModeratorPro.color("&aSusturman kaldırıldı."));
        }
        pl.service().announceRemoval(staff, type, t.name());
    }

    private void unbanip(CommandSender s, Command cmd, String[] a) {
        if (a.length < 1) { usage(s, cmd); return; }
        String ip;
        String display;
        if (IPV4.matcher(a[0]).matches()) {
            ip = a[0];
            display = a[0].substring(0, a[0].lastIndexOf('.')) + ".***";
        } else {
            Target t = Target.of(pl, a[0]);
            ip = t.ip();
            display = t.name();
        }
        String staff = ModeratorPro.staffName(s);
        if (pl.manager().deactivateIp(ip, staff) == 0) { s.sendMessage(pl.msg("not-ipbanned")); return; }
        pl.service().announceRemoval(staff, Type.IPBAN, display);
    }

    private void unwarn(CommandSender s, Command cmd, String[] a) {
        if (a.length < 1) { usage(s, cmd); return; }
        Target t = Target.of(pl, a[0]);
        String staff = ModeratorPro.staffName(s);
        Punishment w = pl.manager().deactivateLastWarn(t.uuid(), staff);
        if (w == null) { s.sendMessage(pl.msg("no-warns", "%player%", t.name())); return; }
        pl.service().announceRemoval(staff, Type.WARN, t.name());
    }

    // ═════════════════════ Bilgi komutları ═════════════════════

    private void warnings(CommandSender s, Command cmd, String[] a) {
        if (a.length < 1) { usage(s, cmd); return; }
        Target t = Target.of(pl, a[0]);
        List<Punishment> ws = pl.manager().historyOf(t.uuid()).stream()
                .filter(p -> p.type == Type.WARN && p.isActive()).toList();
        if (ws.isEmpty()) { s.sendMessage(pl.msg("no-warns", "%player%", t.name())); return; }
        s.sendMessage(ModeratorPro.color("&8&m      &r &e&lUyarılar &8» &6" + t.name() + " &7(" + ws.size() + ") &8&m      "));
        for (Punishment p : ws) {
            s.sendMessage(ModeratorPro.color("&8#" + p.id + " &7Sebep: &f" + p.reason
                    + " &8| &7Yetkili: &f" + p.staff + " &8| &7" + date(p.created)));
        }
    }

    private void history(CommandSender s, Command cmd, String[] a) {
        if (a.length < 1) { usage(s, cmd); return; }
        int page = 1;
        if (a.length > 1) {
            try { page = Integer.parseInt(a[1]); } catch (NumberFormatException ignored) { }
        }
        showHistory(s, Target.of(pl, a[0]), page);
    }

    public void showHistory(CommandSender s, Target t, int page) {
        List<Punishment> all = pl.manager().historyOf(t.uuid());
        if (all.isEmpty()) { s.sendMessage(pl.msg("history-empty", "%player%", t.name())); return; }
        int per = 6;
        int pages = (all.size() + per - 1) / per;
        page = Math.max(1, Math.min(page, pages));
        s.sendMessage(ModeratorPro.color("&8&m      &r &e&lSicil &8» &6" + t.name()
                + " &7(" + page + "/" + pages + ") &8&m      "));
        for (int i = (page - 1) * per; i < Math.min(all.size(), page * per); i++) {
            Punishment p = all.get(i);
            String dur = p.timed() ? (" &8| &7Süre: &f" + (p.isPermanent() ? "Kalıcı"
                    : TimeUtil.format(p.expires - p.created))) : "";
            s.sendMessage(ModeratorPro.color("&8#" + p.id + " &c" + PunishService.typeLabel(p.type)
                    + " &8| " + PunishService.statusText(p) + " &8| &7" + date(p.created)));
            s.sendMessage(ModeratorPro.color("   &8» &7Sebep: &f" + p.reason + " &8| &7Yetkili: &f" + p.staff + dur));
        }
    }

    private void check(CommandSender s, Command cmd, String[] a) {
        if (a.length < 1) { usage(s, cmd); return; }
        Target t = Target.of(pl, a[0]);
        var m = pl.manager();
        Punishment ban = m.activeOf(t.uuid(), Type.BAN);
        Punishment mute = m.activeOf(t.uuid(), Type.MUTE);
        Punishment ipb = t.ip() != null ? m.activeIp(t.ip()) : null;
        OfflinePlayer op = Bukkit.getOfflinePlayer(t.uuid());

        s.sendMessage(ModeratorPro.color("&8&m      &r &e&lBilgi &8» &6" + t.name() + " &8&m      "));
        s.sendMessage(ModeratorPro.color("&8» &7Durum: " + (t.online() != null ? "&aÇevrimiçi"
                : op.getLastPlayed() > 0 ? "&7Son görülme: &f" + date(op.getLastPlayed()) : "&cHiç girmedi")));
        s.sendMessage(ModeratorPro.color("&8» &7UUID: &f" + t.uuid()));
        if (s.hasPermission("modpro.ip")) {
            s.sendMessage(ModeratorPro.color("&8» &7IP: &f" + (t.ip() == null ? "?" : t.ip())));
        }
        s.sendMessage(ModeratorPro.color("&8» &7Yasak: " + (ban != null ? "&c" + ban.reason + " &8(" + pl.service().remainingText(ban) + ")" : "&aYok")));
        s.sendMessage(ModeratorPro.color("&8» &7IP Yasağı: " + (ipb != null ? "&c" + ipb.reason : "&aYok")));
        s.sendMessage(ModeratorPro.color("&8» &7Susturma: " + (mute != null ? "&c" + mute.reason + " &8(" + pl.service().remainingText(mute) + ")" : "&aYok")));
        s.sendMessage(ModeratorPro.color("&8» &7Aktif uyarı: &f" + m.activeWarns(t.uuid())
                + " &8| &7Toplam kayıt: &f" + m.historyOf(t.uuid()).size()));
        s.sendMessage(ModeratorPro.color("&8» &7Alt hesap: &f" + m.alts(t.uuid()).size()
                + " &8| &7Dondurulmuş: " + (pl.frozen.contains(t.uuid()) ? "&cEvet" : "&aHayır")));
    }

    private void list(CommandSender s, String[] a, Type type, String title) {
        int page = 1;
        if (a.length > 0) {
            try { page = Integer.parseInt(a[0]); } catch (NumberFormatException ignored) { }
        }
        List<Punishment> all = pl.manager().activeList(type);
        if (all.isEmpty()) { s.sendMessage(pl.msg("list-empty")); return; }
        int per = 8;
        int pages = (all.size() + per - 1) / per;
        page = Math.max(1, Math.min(page, pages));
        s.sendMessage(ModeratorPro.color("&8&m      &r &e&l" + title + " &7(" + page + "/" + pages + ") &8&m      "));
        for (int i = (page - 1) * per; i < Math.min(all.size(), page * per); i++) {
            Punishment p = all.get(i);
            s.sendMessage(ModeratorPro.color("&8#" + p.id + " &6" + pl.service().displayName(p)
                    + " &8| &7" + p.reason + " &8| &e" + pl.service().remainingText(p)));
        }
    }

    private void alts(CommandSender s, Command cmd, String[] a) {
        if (a.length < 1) { usage(s, cmd); return; }
        Target t = Target.of(pl, a[0]);
        List<UUID> alts = pl.manager().alts(t.uuid());
        if (alts.isEmpty()) { s.sendMessage(pl.msg("list-empty")); return; }
        String names = alts.stream().map(u -> {
            String n = pl.manager().nameOf(u);
            if (n == null) n = u.toString().substring(0, 8);
            boolean banned = pl.manager().activeOf(u, Type.BAN) != null;
            return (banned ? "&c" : "&a") + n;
        }).collect(Collectors.joining("&7, "));
        s.sendMessage(ModeratorPro.color("&8» &6" + t.name() + " &7aynı IP'deki hesaplar: " + names));
    }

    // ═════════════════════ Sohbet yönetimi ═════════════════════

    private void setChat(CommandSender s, boolean lock) {
        pl.chatLocked = lock;
        Bukkit.broadcastMessage(pl.msg(lock ? "chat-locked-broadcast" : "chat-unlocked-broadcast",
                "%staff%", ModeratorPro.staffName(s)));
    }

    private void clearChat(CommandSender s) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("modpro.chat.bypass")) continue;
            for (int i = 0; i < 100; i++) p.sendMessage(" ");
        }
        Bukkit.broadcastMessage(pl.msg("chat-cleared", "%staff%", ModeratorPro.staffName(s)));
    }

    private void slowmode(CommandSender s, Command cmd, String[] a) {
        if (a.length < 1) { usage(s, cmd); return; }
        int sec;
        try {
            sec = Integer.parseInt(a[0]);
        } catch (NumberFormatException e) {
            s.sendMessage(pl.msg("invalid-number"));
            return;
        }
        sec = Math.max(0, Math.min(sec, 600));
        pl.slowmode = sec;
        s.sendMessage(sec == 0 ? pl.msg("slowmode-off") : pl.msg("slowmode-set", "%seconds%", String.valueOf(sec)));
    }

    // ═════════════════════ Yetkili araçları ═════════════════════

    private void freeze(CommandSender s, Command cmd, String[] a, boolean on) {
        if (a.length < 1) { usage(s, cmd); return; }
        Player t = Bukkit.getPlayerExact(a[0]);
        if (t == null) { s.sendMessage(pl.msg("not-online")); return; }
        UUID u = t.getUniqueId();
        if (on && t.hasPermission("modpro.bypass")) { s.sendMessage(pl.msg("bypass")); return; }

        if (on && !pl.frozen.contains(u)) {
            pl.frozen.add(u);
            t.sendTitle(ModeratorPro.color(pl.getConfig().getString("messages.frozen-title", "&c&lDONDURULDUN")),
                    ModeratorPro.color(pl.getConfig().getString("messages.frozen-subtitle", "")), 10, 72000, 10);
            s.sendMessage(pl.msg("freeze-on", "%player%", t.getName()));
        } else {
            pl.frozen.remove(u);
            t.resetTitle();
            s.sendMessage(pl.msg("freeze-off", "%player%", t.getName()));
        }
    }

    private void vanish(CommandSender s) {
        if (!(s instanceof Player p)) { s.sendMessage(pl.msg("player-only")); return; }
        UUID u = p.getUniqueId();
        if (pl.vanished.remove(u)) {
            for (Player o : Bukkit.getOnlinePlayers()) o.showPlayer(pl, p);
            p.sendMessage(pl.msg("vanish-off"));
        } else {
            pl.vanished.add(u);
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (!o.equals(p) && !o.hasPermission("modpro.vanish.see")) o.hidePlayer(pl, p);
            }
            p.sendMessage(pl.msg("vanish-on"));
        }
    }

    private void invsee(CommandSender s, Command cmd, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage(pl.msg("player-only")); return; }
        if (a.length < 1) { usage(s, cmd); return; }
        Player t = Bukkit.getPlayerExact(a[0]);
        if (t == null) { s.sendMessage(pl.msg("not-online")); return; }
        p.openInventory(t.getInventory());
        if (!p.hasPermission("modpro.invsee.edit")) pl.invseeReadOnly.add(p.getUniqueId());
    }

    private void staffchat(CommandSender s, String[] a) {
        if (a.length == 0) {
            if (!(s instanceof Player p)) { s.sendMessage(pl.msg("player-only")); return; }
            if (pl.staffChat.remove(p.getUniqueId())) p.sendMessage(pl.msg("staffchat-off"));
            else { pl.staffChat.add(p.getUniqueId()); p.sendMessage(pl.msg("staffchat-on")); }
            return;
        }
        pl.sendStaffChat(ModeratorPro.staffName(s), String.join(" ", a));
    }

    private void report(CommandSender s, Command cmd, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage(pl.msg("player-only")); return; }
        if (a.length < 2) { usage(s, cmd); return; }
        long now = System.currentTimeMillis();
        long cd = pl.getConfig().getInt("report.cooldown-seconds", 60) * 1000L;
        Long last = reportCooldown.get(p.getUniqueId());
        if (last != null && now - last < cd && !p.hasPermission("modpro.bypass")) {
            s.sendMessage(pl.msg("report-cooldown", "%seconds%", String.valueOf((cd - (now - last)) / 1000 + 1)));
            return;
        }
        reportCooldown.put(p.getUniqueId(), now);
        String reason = String.join(" ", Arrays.copyOfRange(a, 1, a.length));

        p.sendMessage(pl.msg("report-sent"));
        pl.notifyStaff(pl.msg("report-staff", "%reporter%", p.getName(), "%player%", a[0], "%reason%", reason));

        Map<String, String> f = new LinkedHashMap<>();
        f.put("Şikayet Eden", p.getName());
        f.put("Şikayet Edilen", a[0]);
        f.put("Sebep", reason);
        pl.webhook().send(true, "REPORT", "Yeni Rapor", f, a[0]);
    }

    private void kickall(CommandSender s, String[] a) {
        String reason = a.length > 0 ? String.join(" ", a) : pl.getConfig().getString("default-reason", "Belirtilmedi");
        String screen = ModeratorPro.color(String.join("\n", pl.getConfig().getStringList("screens.kickall"))
                .replace("%reason%", reason));
        int count = 0;
        for (Player p : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            if (p.hasPermission("modpro.bypass") || p.equals(s)) continue;
            p.kickPlayer(screen);
            count++;
        }
        s.sendMessage(pl.msg("kickall-done", "%count%", String.valueOf(count)));
    }

    private void panel(CommandSender s, Command cmd, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage(pl.msg("player-only")); return; }
        if (a.length < 1) { usage(s, cmd); return; }
        pl.gui().open(p, Target.of(pl, a[0]));
    }

    // ═════════════════════ Yardımcı ═════════════════════

    private static String date(long ms) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(ms));
    }

    // ═════════════════════ Tab tamamlama ═════════════════════

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        String n = cmd.getName().toLowerCase(Locale.ROOT);
        if (!s.hasPermission("modpro." + PERM.getOrDefault(n, n))) return List.of();

        if (a.length == 1) {
            String pre = a[0].toLowerCase(Locale.ROOT);
            List<String> base;
            switch (n) {
                case "sohbet" -> base = List.of("kapat", "aç", "temizle");
                case "yavasmod" -> base = List.of("0", "3", "5", "10", "30");
                case "unban" -> base = pl.manager().activeList(Type.BAN).stream()
                        .map(p -> p.name).distinct().collect(Collectors.toList());
                case "unmute" -> base = pl.manager().activeList(Type.MUTE).stream()
                        .map(p -> p.name).distinct().collect(Collectors.toList());
                case "sohbetkapat", "sohbetac", "sohbettemizle", "vanish", "modreload",
                     "banlist", "mutelist", "kickall", "staffchat" -> base = List.of();
                default -> base = Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList());
            }
            return base.stream().filter(x -> x.toLowerCase(Locale.ROOT).startsWith(pre)).collect(Collectors.toList());
        }
        if (a.length == 2 && (n.equals("tempban") || n.equals("tempmute") || n.equals("ipban"))) {
            String pre = a[1].toLowerCase(Locale.ROOT);
            return DURATIONS.stream().filter(x -> x.startsWith(pre)).collect(Collectors.toList());
        }
        return List.of();
    }
}
