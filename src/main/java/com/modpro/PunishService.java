package com.modpro;

import com.modpro.Punishment.Type;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.*;

public class PunishService {

    private final ModeratorPro pl;

    public PunishService(ModeratorPro pl) {
        this.pl = pl;
    }

    // ───────────── Ceza ver ─────────────

    /** Ana thread'de çağrılmalı. duration < 0 = kalıcı. */
    public Punishment apply(String staff, Type type, Target t, long duration, String reason, boolean silent) {
        Punishment p = pl.manager().add(type, t.uuid(), t.name(), t.ip(), staff, reason, duration);
        Player online = t.online();

        switch (type) {
            case BAN, KICK -> {
                if (online != null) online.kickPlayer(screen(p));
            }
            case IPBAN -> {
                for (Player o : new ArrayList<>(Bukkit.getOnlinePlayers())) {
                    if (p.ip != null && p.ip.equals(Target.ip(o))) o.kickPlayer(screen(p));
                }
            }
            case MUTE, WARN -> {
                if (online != null) {
                    for (String line : card(title("target", type), rows(p, false))) online.sendMessage(line);
                }
            }
        }

        announce(p, silent);
        sendWebhook(p);

        if (type == Type.WARN && t.uuid() != null) autoWarn(t, staff);
        return p;
    }

    private void autoWarn(Target t, String staff) {
        int limit = pl.getConfig().getInt("warn.limit", 3);
        if (limit <= 0) return;
        int n = pl.manager().activeWarns(t.uuid());
        if (n < limit) return;
        pl.manager().deactivateWarns(t.uuid(), "Sistem");
        long d = TimeUtil.parse(pl.getConfig().getString("warn.auto-ban-duration", "1d"));
        Target fresh = Target.of(pl, t.name());
        apply("Sistem", Type.BAN, fresh, d, "Uyarı limiti aşıldı (" + n + "/" + limit + ")", false);
    }

    // ───────────── Ceza kaldırma duyurusu ─────────────

    public void announceRemoval(String staff, Type type, String player) {
        String m = pl.msg("removal", "%staff%", staff, "%player%", player, "%type%", typeLabel(type));
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.hasPermission("modpro.notify")) o.sendMessage(m);
        }
        Bukkit.getConsoleSender().sendMessage(m);

        Map<String, String> f = new LinkedHashMap<>();
        f.put("Oyuncu", player);
        f.put("Yetkili", staff);
        f.put("Kaldırılan", typeLabel(type));
        pl.webhook().send(false, "REMOVE", "Ceza Kaldırıldı", f, player);
    }

    // ───────────── Kart / Ekran üretimi ─────────────

    public List<String> card(String title, Map<String, String> rows) {
        var c = pl.getConfig();
        List<String> out = new ArrayList<>();
        String line = ModeratorPro.color(c.getString("format.line", "&8&m                                        "));
        out.add(line);
        out.add(ModeratorPro.color(c.getString("format.title", "&e&l✕ &e%title%").replace("%title%", title)));
        String rowFmt = c.getString("format.row", "&8» &7%key%: &6%value%");
        for (Map.Entry<String, String> e : rows.entrySet()) {
            out.add(ModeratorPro.color(rowFmt.replace("%key%", e.getKey()).replace("%value%", e.getValue())));
        }
        out.add(line);
        return out;
    }

    public Map<String, String> rows(Punishment p, boolean broadcast) {
        Map<String, String> r = new LinkedHashMap<>();
        if (broadcast) r.put("Oyuncu", displayName(p));
        r.put("Yetkili", p.staff);
        if (p.timed()) {
            r.put("Süre", p.isPermanent()
                    ? pl.getConfig().getString("texts.permanent", "Kalıcı")
                    : TimeUtil.format(p.expires - p.created));
        }
        r.put("Sebep", p.reason);
        return r;
    }

    /** Ham IP yasaklarında IP'nin son kısmını gizler. */
    public String displayName(Punishment p) {
        if (p.uuid == null && p.name.contains(".")) {
            int i = p.name.lastIndexOf('.');
            return p.name.substring(0, i) + ".***";
        }
        return p.name;
    }

    /** Ban / IP ban / kick ekranı */
    public String screen(Punishment p) {
        String key = switch (p.type) {
            case IPBAN -> "screens.ipban";
            case KICK -> "screens.kick";
            default -> "screens.ban";
        };
        String s = String.join("\n", pl.getConfig().getStringList(key));
        if (s.isEmpty()) s = "&cSunucuya giremezsin.\n&7Sebep: &f%reason%";
        s = s.replace("%staff%", p.staff)
             .replace("%reason%", p.reason)
             .replace("%duration%", remainingText(p))
             .replace("%id%", String.valueOf(p.id))
             .replace("%appeal%", pl.getConfig().getString("appeal", ""));
        return ModeratorPro.color(s);
    }

    public String remainingText(Punishment p) {
        return p.isPermanent()
                ? pl.getConfig().getString("texts.permanent", "Kalıcı")
                : TimeUtil.format(p.remaining());
    }

    public String title(String scope, Type type) {
        return pl.getConfig().getString("titles." + scope + "." + type.name(), typeLabel(type));
    }

    public static String typeLabel(Type t) {
        return switch (t) {
            case BAN -> "Yasak";
            case IPBAN -> "IP Yasağı";
            case MUTE -> "Susturma";
            case WARN -> "Uyarı";
            case KICK -> "Atılma";
        };
    }

    public static String statusText(Punishment p) {
        if (p.type == Type.KICK) return "&7Uygulandı";
        if (!p.active) return "&cKaldırıldı";
        if (p.isExpired()) return "&8Süresi Doldu";
        return "&aAktif";
    }

    // ───────────── Duyuru & webhook ─────────────

    private void announce(Punishment p, boolean silent) {
        List<String> lines = card(title("broadcast", p.type), rows(p, true));
        boolean all = pl.getConfig().getBoolean("broadcast-to-all", true) && !silent;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (all || o.hasPermission("modpro.notify")) lines.forEach(o::sendMessage);
        }
        for (String l : lines) Bukkit.getConsoleSender().sendMessage(l);
    }

    private void sendWebhook(Punishment p) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("Oyuncu", displayName(p));
        f.put("Yetkili", p.staff);
        if (p.timed()) {
            f.put("Süre", p.isPermanent()
                    ? pl.getConfig().getString("texts.permanent", "Kalıcı")
                    : TimeUtil.format(p.expires - p.created));
        }
        f.put("Sebep", p.reason);
        f.put("Ceza ID", "#" + p.id);
        pl.webhook().send(false, p.type.name(), title("broadcast", p.type), f,
                p.uuid != null ? p.name : null);
    }
}
