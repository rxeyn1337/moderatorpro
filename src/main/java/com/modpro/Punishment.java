package com.modpro;

import java.util.UUID;

public class Punishment {

    public enum Type { BAN, IPBAN, MUTE, WARN, KICK }

    public final int id;
    public final Type type;
    public final UUID uuid;      // IP banlarında null olabilir
    public final String name;
    public final String ip;
    public final String staff;
    public final String reason;
    public final long created;
    public final long expires;   // -1 = kalıcı
    public volatile boolean active = true;
    public volatile String removedBy;

    public Punishment(int id, Type type, UUID uuid, String name, String ip,
                      String staff, String reason, long created, long expires) {
        this.id = id;
        this.type = type;
        this.uuid = uuid;
        this.name = name == null ? "?" : name;
        this.ip = ip;
        this.staff = staff == null ? "Konsol" : staff;
        this.reason = reason == null ? "-" : reason;
        this.created = created;
        this.expires = expires;
    }

    public boolean isPermanent() { return expires < 0; }

    public boolean isExpired() { return expires >= 0 && System.currentTimeMillis() >= expires; }

    public boolean isActive() { return active && !isExpired(); }

    public long remaining() {
        return isPermanent() ? -1 : Math.max(0, expires - System.currentTimeMillis());
    }

    /** Süresi olan ceza türleri */
    public boolean timed() { return type == Type.BAN || type == Type.IPBAN || type == Type.MUTE; }
}
