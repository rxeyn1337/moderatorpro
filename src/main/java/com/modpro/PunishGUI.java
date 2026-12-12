package com.modpro;

import com.modpro.Punishment.Type;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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

import java.util.*;

public class PunishGUI implements Listener {

    private static final int SLOT_UNBAN = 46;
    private static final int SLOT_UNMUTE = 47;
    private static final int SLOT_HEAD = 49;
    private static final int SLOT_HISTORY = 51;
    private static final int SLOT_CLOSE = 52;

    private record Preset(String name, Type type, long duration, String reason, Material material) { }

    private static class Holder implements InventoryHolder {
        final String playerName;
        final Map<Integer, Preset> presets = new HashMap<>();
        Inventory inv;

        Holder(String playerName) {
            this.playerName = playerName;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final ModeratorPro pl;

    public PunishGUI(ModeratorPro pl) {
        this.pl = pl;
    }

    // ═════════════════ Paneli aç ═════════════════

    public void open(Player staff, Target t) {
        Holder h = new Holder(t.name());
        String title = ModeratorPro.color(pl.getConfig().getString("gui.title", "&8Ceza Paneli &7» &c%player%")
                .replace("%player%", t.name()));
        Inventory inv = Bukkit.createInventory(h, 54, title);
        h.inv = inv;

        ItemStack glass = item(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 45; i < 54; i++) inv.setItem(i, glass);

        int slot = 0;
        for (Preset pr : loadPresets()) {
            if (slot >= 45) break;
            h.presets.put(slot, pr);
            inv.setItem(slot, presetItem(pr));
            slot++;
        }

        inv.setItem(SLOT_UNBAN, item(Material.LIME_DYE, "&aYasağı Kaldır", "&7Oyuncunun aktif yasağını kaldırır."));
        inv.setItem(SLOT_UNMUTE, item(Material.LIME_DYE, "&aSusturmayı Kaldır", "&7Oyuncunun aktif susturmasını kaldırır."));
        inv.setItem(SLOT_HISTORY, item(Material.BOOK, "&eSicil", "&7Ceza geçmişini sohbette gösterir."));
        inv.setItem(SLOT_CLOSE, item(Material.BARRIER, "&cKapat"));

        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta sm) {
            if (t.uuid() != null) sm.setOwningPlayer(Bukkit.getOfflinePlayer(t.uuid()));
            sm.setDisplayName(ModeratorPro.color("&6" + t.name()));
            sm.setLore(List.of(
                    ModeratorPro.color("&7Aktif uyarı: &f" + pl.manager().activeWarns(t.uuid())),
                    ModeratorPro.color("&7Toplam kayıt: &f" + pl.manager().historyOf(t.uuid()).size()),
                    ModeratorPro.color("&7Durum: " + (t.online() != null ? "&aÇevrimiçi" : "&cÇevrimdışı"))));
            head.setItemMeta(sm);
        }
        inv.setItem(SLOT_HEAD, head);

        staff.openInventory(inv);
    }

    private List<Preset> loadPresets() {
        List<Preset> out = new ArrayList<>();
        for (Map<?, ?> m : pl.getConfig().getMapList("gui.presets")) {
            try {
                String name = String.valueOf(m.get("name"));
                Type type = Type.valueOf(String.valueOf(m.get("type")).toUpperCase(Locale.ROOT));
                if (type == Type.IPBAN) continue;
                Object d = m.get("duration");
                long dur = -1;
                if (d != null && !String.valueOf(d).equalsIgnoreCase("perm")) {
                    dur = TimeUtil.parse(String.valueOf(d));
                }
                String reason = String.valueOf(m.get("reason"));
                Material mat = Material.matchMaterial(String.valueOf(m.get("material")));
                out.add(new Preset(name, type, dur, reason, mat != null ? mat : Material.PAPER));
            } catch (Exception ignored) {
                pl.getLogger().warning("gui.presets içinde hatalı bir satır atlandı.");
            }
        }
        return out;
    }

    private ItemStack presetItem(Preset pr) {
        List<String> lore = new ArrayList<>();
        lore.add("&7Tür: &e" + PunishService.typeLabel(pr.type()));
        if (pr.type() == Type.BAN || pr.type() == Type.MUTE) {
            lore.add("&7Süre: &e" + (pr.duration() < 0
                    ? pl.getConfig().getString("texts.permanent", "Kalıcı") : TimeUtil.format(pr.duration())));
        }
        lore.add("&7Sebep: &e" + pr.reason());
        lore.add("");
        lore.add("&aTıkla ve uygula");
        return item(pr.material(), pr.name(), lore.toArray(new String[0]));
    }

    private ItemStack item(Material mat, String name, String... lore) {
        ItemStack it = new ItemStack(mat);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ModeratorPro.color(name));
            if (lore.length > 0) {
                List<String> l = new ArrayList<>();
                for (String s : lore) l.add(ModeratorPro.color(s));
                meta.setLore(l);
            }
            it.setItemMeta(meta);
        }
        return it;
    }

    // ═════════════════ Tıklama ═════════════════

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player staff)) return;

        int slot = e.getRawSlot();
        if (slot < 0 || slot >= 54) return;

        Preset pr = h.presets.get(slot);
        if (pr != null) {
            usePreset(staff, h, pr);
            return;
        }

        Target t = Target.of(pl, h.playerName);
        String name = ModeratorPro.staffName(staff);
        switch (slot) {
            case SLOT_UNBAN -> {
                if (!staff.hasPermission("modpro.unban")) { staff.sendMessage(pl.msg("no-permission")); return; }
                staff.closeInventory();
                if (pl.manager().deactivate(t.uuid(), Type.BAN, name) > 0) {
                    pl.service().announceRemoval(name, Type.BAN, t.name());
                } else {
                    staff.sendMessage(pl.msg("not-banned", "%player%", t.name()));
                }
            }
            case SLOT_UNMUTE -> {
                if (!staff.hasPermission("modpro.unmute")) { staff.sendMessage(pl.msg("no-permission")); return; }
                staff.closeInventory();
                if (pl.manager().deactivate(t.uuid(), Type.MUTE, name) > 0) {
                    pl.service().announceRemoval(name, Type.MUTE, t.name());
                } else {
                    staff.sendMessage(pl.msg("not-muted", "%player%", t.name()));
                }
            }
            case SLOT_HISTORY -> {
                if (!staff.hasPermission("modpro.history")) { staff.sendMessage(pl.msg("no-permission")); return; }
                staff.closeInventory();
                pl.commands().showHistory(staff, t, 1);
            }
            case SLOT_CLOSE -> staff.closeInventory();
            default -> { }
        }
    }

    private void usePreset(Player staff, Holder h, Preset pr) {
        String perm = "modpro." + pr.type().name().toLowerCase(Locale.ROOT);
        if (!staff.hasPermission(perm)) {
            staff.sendMessage(pl.msg("no-permission"));
            return;
        }
        Target t = Target.of(pl, h.playerName);
        staff.closeInventory();
        if (!pl.commands().check(staff, t, pr.type())) return;
        pl.service().apply(ModeratorPro.staffName(staff), pr.type(), t, pr.duration(), pr.reason(), false);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
