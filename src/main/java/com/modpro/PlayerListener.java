package com.modpro;

import com.modpro.Punishment.Type;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class PlayerListener implements Listener {

    private final ModeratorPro pl;
    private final Map<UUID, Long> lastChat = new ConcurrentHashMap<>();

    public PlayerListener(ModeratorPro pl) {
        this.pl = pl;
    }

    // ═════════════════ Giriş kontrolü (ban / ipban) ═════════════════

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        Punishment p = pl.manager().activeOf(e.getUniqueId(), Type.BAN);
        if (p == null && e.getAddress() != null) {
            p = pl.manager().activeIp(e.getAddress().getHostAddress());
        }
        if (p != null) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, pl.service().screen(p));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        pl.manager().setPlayer(p.getUniqueId(), p.getName(), Target.ip(p));

        // Görünmez yetkilileri gizle
        if (!p.hasPermission("modpro.vanish.see")) {
            for (UUID u : pl.vanished) {
                Player v = Bukkit.getPlayer(u);
                if (v != null) p.hidePlayer(pl, v);
            }
        }

        // Yasaklı alt hesap uyarısı
        List<String> banned = pl.manager().alts(p.getUniqueId()).stream()
                .filter(u -> pl.manager().activeOf(u, Type.BAN) != null)
                .map(u -> {
                    String n = pl.manager().nameOf(u);
                    return n != null ? n : u.toString().substring(0, 8);
                }).collect(Collectors.toList());
        if (!banned.isEmpty()) {
            pl.notifyStaff(pl.msg("alt-alert", "%player%", p.getName(), "%alts%", String.join(", ", banned)));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();

        if (pl.frozen.remove(u)) {
            pl.notifyStaff(pl.msg("freeze-quit", "%player%", p.getName()));
            long d = TimeUtil.parse(pl.getConfig().getString("freeze.logout-ban-duration", ""));
            if (d > 0 && pl.manager().activeOf(u, Type.BAN) == null) {
                Target t = new Target(u, p.getName(), Target.ip(p), null);
                pl.service().apply("Sistem", Type.BAN, t, d, "Dondurulmuşken oyundan çıkmak", false);
            }
        }
        if (pl.vanished.remove(u)) e.setQuitMessage(null);
        pl.staffChat.remove(u);
        pl.invseeReadOnly.remove(u);
        lastChat.remove(u);
    }

    // ═════════════════ Sohbet ═════════════════

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();

        // Yetkili sohbeti
        if (pl.staffChat.contains(u) && p.hasPermission("modpro.staffchat")) {
            e.setCancelled(true);
            pl.sendStaffChat(p.getName(), e.getMessage());
            return;
        }

        // Susturma
        Punishment m = pl.manager().activeOf(u, Type.MUTE);
        if (m != null) {
            e.setCancelled(true);
            p.sendMessage(pl.msg("muted-chat", "%reason%", m.reason,
                    "%remaining%", pl.service().remainingText(m)));
            return;
        }

        boolean bypass = p.hasPermission("modpro.chat.bypass");

        // Sohbet kilidi
        if (pl.chatLocked && !bypass) {
            e.setCancelled(true);
            p.sendMessage(pl.msg("chat-locked"));
            return;
        }

        // Yavaş mod
        int slow = pl.slowmode;
        if (slow > 0 && !bypass) {
            long now = System.currentTimeMillis();
            Long last = lastChat.get(u);
            if (last != null && now - last < slow * 1000L) {
                e.setCancelled(true);
                long left = (slow * 1000L - (now - last)) / 1000 + 1;
                p.sendMessage(pl.msg("slowmode-wait", "%seconds%", String.valueOf(left)));
                return;
            }
            lastChat.put(u, now);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        String raw = e.getMessage().length() > 1 ? e.getMessage().substring(1).trim() : "";
        String first = raw.split(" ")[0].toLowerCase(Locale.ROOT);
        if (first.contains(":")) first = first.substring(first.indexOf(':') + 1);

        if (pl.frozen.contains(p.getUniqueId())
                && !pl.getConfig().getStringList("freeze.allowed-commands").contains(first)) {
            e.setCancelled(true);
            p.sendMessage(pl.msg("frozen-cmd"));
            return;
        }

        if (pl.getConfig().getStringList("mute.blocked-commands").contains(first)
                && pl.manager().activeOf(p.getUniqueId(), Type.MUTE) != null) {
            e.setCancelled(true);
            p.sendMessage(pl.msg("muted-cmd"));
        }
    }

    // ═════════════════ Dondurma ═════════════════

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!pl.frozen.contains(e.getPlayer().getUniqueId())) return;
        Location f = e.getFrom();
        Location t = e.getTo();
        if (t == null) return;
        if (f.getBlockX() != t.getBlockX() || f.getBlockY() != t.getBlockY() || f.getBlockZ() != t.getBlockZ()) {
            e.setTo(f);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (pl.frozen.contains(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    // ═════════════════ Invsee (salt okunur) ═════════════════

    @EventHandler
    public void onInvClick(InventoryClickEvent e) {
        if (pl.invseeReadOnly.contains(e.getWhoClicked().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onInvDrag(InventoryDragEvent e) {
        if (pl.invseeReadOnly.contains(e.getWhoClicked().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onInvClose(InventoryCloseEvent e) {
        pl.invseeReadOnly.remove(e.getPlayer().getUniqueId());
    }
}
