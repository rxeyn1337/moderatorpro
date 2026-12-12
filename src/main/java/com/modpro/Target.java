package com.modpro;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Ceza verilecek oyuncu (çevrimiçi, çevrimdışı veya ham IP). */
public record Target(UUID uuid, String name, String ip, Player online) {

    public static Target of(ModeratorPro pl, String input) {
        Player p = Bukkit.getPlayerExact(input);
        if (p != null) {
            return new Target(p.getUniqueId(), p.getName(), ip(p), p);
        }
        UUID known = pl.manager().uuidByName(input);
        if (known != null) {
            return new Target(known, pl.manager().nameOf(known), pl.manager().getIp(known), null);
        }
        OfflinePlayer op = Bukkit.getOfflinePlayer(input);
        String name = op.getName() != null ? op.getName() : input;
        return new Target(op.getUniqueId(), name, pl.manager().getIp(op.getUniqueId()), null);
    }

    public static String ip(Player p) {
        if (p.getAddress() == null || p.getAddress().getAddress() == null) return null;
        return p.getAddress().getAddress().getHostAddress();
    }
}
