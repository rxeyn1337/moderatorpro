package com.modpro;

import com.modpro.Punishment.Type;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

public class PunishmentManager {

    private final ModeratorPro plugin;
    private final File file;
    private final List<Punishment> list = new CopyOnWriteArrayList<>();
    private final Map<UUID, String> ips = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final AtomicInteger seq = new AtomicInteger(0);
    private final Object ioLock = new Object();
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ModeratorPro-IO");
        t.setDaemon(true);
        return t;
    });

    public PunishmentManager(ModeratorPro plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    // ───────────── Yükle / Kaydet ─────────────

    public void load() {
        list.clear();
        ips.clear();
        names.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        int max = 0;

        ConfigurationSection ps = y.getConfigurationSection("punishments");
        if (ps != null) {
            for (String k : ps.getKeys(false)) {
                ConfigurationSection c = ps.getConfigurationSection(k);
                if (c == null) continue;
                try {
                    int id = Integer.parseInt(k);
                    String u = c.getString("uuid", "");
                    Punishment p = new Punishment(id, Type.valueOf(c.getString("type", "BAN")),
                            u.isEmpty() ? null : UUID.fromString(u),
                            c.getString("name"), c.getString("ip"), c.getString("staff"),
                            c.getString("reason"), c.getLong("created"), c.getLong("expires", -1));
                    p.active = c.getBoolean("active", true);
                    p.removedBy = c.getString("removedBy");
                    list.add(p);
                    max = Math.max(max, id);
                } catch (Exception ex) {
                    plugin.getLogger().warning("Bozuk ceza kaydı atlandı: " + k);
                }
            }
        }
        list.sort(Comparator.comparingInt(p -> p.id));

        ConfigurationSection pl = y.getConfigurationSection("players");
        if (pl != null) {
            for (String k : pl.getKeys(false)) {
                try {
                    UUID u = UUID.fromString(k);
                    String n = pl.getString(k + ".name");
                    String ip = pl.getString(k + ".ip");
                    if (n != null) names.put(u, n);
                    if (ip != null) ips.put(u, ip);
                } catch (IllegalArgumentException ignored) { }
            }
        }
        seq.set(max);
    }

    private YamlConfiguration snapshot() {
        YamlConfiguration y = new YamlConfiguration();
        for (Punishment p : list) {
            String k = "punishments." + p.id;
            y.set(k + ".type", p.type.name());
            y.set(k + ".uuid", p.uuid == null ? "" : p.uuid.toString());
            y.set(k + ".name", p.name);
            y.set(k + ".ip", p.ip);
            y.set(k + ".staff", p.staff);
            y.set(k + ".reason", p.reason);
            y.set(k + ".created", p.created);
            y.set(k + ".expires", p.expires);
            y.set(k + ".active", p.active);
            if (p.removedBy != null) y.set(k + ".removedBy", p.removedBy);
        }
        for (Map.Entry<UUID, String> e : names.entrySet()) {
            y.set("players." + e.getKey() + ".name", e.getValue());
            String ip = ips.get(e.getKey());
            if (ip != null) y.set("players." + e.getKey() + ".ip", ip);
        }
        return y;
    }

    public void saveAsync() {
        if (io.isShutdown()) return;
        final String data = snapshot().saveToString();
        io.submit(() -> write(data));
    }

    public void shutdown() {
        io.shutdown();
        try {
            io.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) { }
        write(snapshot().saveToString());
    }

    private void write(String data) {
        synchronized (ioLock) {
            try {
                file.getParentFile().mkdirs();
                Files.writeString(file.toPath(), data, StandardCharsets.UTF_8);
            } catch (IOException e) {
                plugin.getLogger().log(Level.SEVERE, "data.yml kaydedilemedi!", e);
            }
        }
    }

    // ───────────── Ceza işlemleri ─────────────

    public Punishment add(Type type, UUID uuid, String name, String ip, String staff,
                          String reason, long durationMs) {
        long now = System.currentTimeMillis();
        Punishment p = new Punishment(seq.incrementAndGet(), type, uuid, name, ip, staff, reason,
                now, durationMs < 0 ? -1 : now + durationMs);
        if (type == Type.KICK) p.active = false; // sadece sicil kaydı
        list.add(p);
        saveAsync();
        return p;
    }

    public Punishment activeOf(UUID uuid, Type type) {
        if (uuid == null) return null;
        for (Punishment p : list) {
            if (p.type == type && uuid.equals(p.uuid) && p.isActive()) return p;
        }
        return null;
    }

    public Punishment activeIp(String ip) {
        if (ip == null) return null;
        for (Punishment p : list) {
            if (p.type == Type.IPBAN && ip.equals(p.ip) && p.isActive()) return p;
        }
        return null;
    }

    public int deactivate(UUID uuid, Type type, String by) {
        if (uuid == null) return 0;
        int c = 0;
        for (Punishment p : list) {
            if (p.type == type && uuid.equals(p.uuid) && p.isActive()) {
                p.active = false;
                p.removedBy = by;
                c++;
            }
        }
        if (c > 0) saveAsync();
        return c;
    }

    public int deactivateIp(String ip, String by) {
        if (ip == null) return 0;
        int c = 0;
        for (Punishment p : list) {
            if (p.type == Type.IPBAN && ip.equals(p.ip) && p.isActive()) {
                p.active = false;
                p.removedBy = by;
                c++;
            }
        }
        if (c > 0) saveAsync();
        return c;
    }

    public Punishment deactivateLastWarn(UUID uuid, String by) {
        if (uuid == null) return null;
        for (int i = list.size() - 1; i >= 0; i--) {
            Punishment p = list.get(i);
            if (p.type == Type.WARN && uuid.equals(p.uuid) && p.isActive()) {
                p.active = false;
                p.removedBy = by;
                saveAsync();
                return p;
            }
        }
        return null;
    }

    public int deactivateWarns(UUID uuid, String by) {
        return deactivate(uuid, Type.WARN, by);
    }

    public int activeWarns(UUID uuid) {
        if (uuid == null) return 0;
        int c = 0;
        for (Punishment p : list) {
            if (p.type == Type.WARN && uuid.equals(p.uuid) && p.isActive()) c++;
        }
        return c;
    }

    /** En yeniden eskiye */
    public List<Punishment> historyOf(UUID uuid) {
        List<Punishment> out = new ArrayList<>();
        if (uuid == null) return out;
        for (Punishment p : list) if (uuid.equals(p.uuid)) out.add(p);
        out.sort((a, b) -> Integer.compare(b.id, a.id));
        return out;
    }

    public List<Punishment> activeList(Type type) {
        List<Punishment> out = new ArrayList<>();
        for (Punishment p : list) if (p.type == type && p.isActive()) out.add(p);
        out.sort((a, b) -> Integer.compare(b.id, a.id));
        return out;
    }

    // ───────────── Oyuncu bilgisi (isim / IP) ─────────────

    public void setPlayer(UUID uuid, String name, String ip) {
        boolean changed = false;
        String oldName = names.put(uuid, name);
        if (!name.equals(oldName)) changed = true;
        if (ip != null) {
            String oldIp = ips.put(uuid, ip);
            if (!ip.equals(oldIp)) changed = true;
        }
        if (changed) saveAsync();
    }

    public String getIp(UUID uuid) { return uuid == null ? null : ips.get(uuid); }

    public String nameOf(UUID uuid) { return names.get(uuid); }

    public UUID uuidByName(String name) {
        for (Map.Entry<UUID, String> e : names.entrySet()) {
            if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        }
        return null;
    }

    /** Aynı IP'yi kullanan diğer hesaplar */
    public List<UUID> alts(UUID uuid) {
        List<UUID> out = new ArrayList<>();
        String ip = ips.get(uuid);
        if (ip == null) return out;
        for (Map.Entry<UUID, String> e : ips.entrySet()) {
            if (!e.getKey().equals(uuid) && ip.equals(e.getValue())) out.add(e.getKey());
        }
        return out;
    }
}
