package com.example.roulette;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** GUI chest /roulette claim: satu ikon per roulette yang belum diklaim. */
public final class ClaimMenu {

    private static final int PER_PAGE = 45;
    private static final int SLOT_PREV = 45;
    private static final int SLOT_ALL = 49;
    private static final int SLOT_NEXT = 53;

    public static final class Holder implements InventoryHolder {
        final UUID owner;
        final int page;
        final long[] ids = new long[PER_PAGE];
        private Inventory inventory;

        Holder(UUID owner, int page) {
            this.owner = owner;
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private ClaimMenu() {}

    public static void open(RoulettePlugin plugin, Player p, int page) {
        List<DataStore.Pending> list = plugin.store().pending(p.getUniqueId());
        int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.max(0, Math.min(page, pages - 1));

        Holder holder = new Holder(p.getUniqueId(), pg);
        Inventory inv = Bukkit.createInventory(holder, 54,
                plugin.msg("claim-title", "page", String.valueOf(pg + 1), "pages", String.valueOf(pages)));
        holder.inventory = inv;

        int start = pg * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < list.size(); i++) {
            DataStore.Pending pd = list.get(start + i);
            holder.ids[i] = pd.id;
            inv.setItem(i, entryIcon(plugin, pd));
        }

        ItemStack filler = Util.icon(Material.GRAY_STAINED_GLASS_PANE, "<dark_gray> ", null);
        for (int i = PER_PAGE; i < 54; i++) inv.setItem(i, filler);

        if (list.isEmpty()) {
            inv.setItem(22, Util.icon(Material.BARRIER, "<gray>Tidak ada hadiah yang menunggu", null));
        } else {
            inv.setItem(SLOT_ALL, Util.icon(Material.EMERALD, "<green><bold>Klaim semua",
                    List.of(Util.line("<gray>" + list.size() + " hadiah akan masuk inventory"))));
        }
        if (pg > 0) inv.setItem(SLOT_PREV, Util.icon(Material.ARROW, "<yellow>◀ Halaman sebelumnya", null));
        if (pg < pages - 1) inv.setItem(SLOT_NEXT, Util.icon(Material.ARROW, "<yellow>Halaman berikutnya ▶", null));

        p.openInventory(inv);
    }

    private static ItemStack entryIcon(RoulettePlugin plugin, DataStore.Pending pd) {
        List<Component> lore = new ArrayList<>();
        lore.add(Util.line("<gray>Tanggal: <white>" + Util.date(pd.time, plugin.settings().zone)));
        lore.add(Util.line("<gray>Tier: <reset>" + pd.tier));
        lore.add(Util.line("<gray>Isi:"));
        lore.addAll(Util.describe(pd.items));
        if (pd.xp > 0) lore.add(Util.line("<gray>• <green>" + pd.xp + " XP"));
        lore.add(Component.empty());
        lore.add(Util.line("<yellow>Klik kiri untuk klaim"));
        return Util.icon(pd.icon, pd.prize, lore);
    }

    public static void click(RoulettePlugin plugin, Player p, Holder h, InventoryClickEvent e) {
        Inventory clicked = e.getClickedInventory();
        if (clicked == null || !clicked.equals(e.getView().getTopInventory())) return;
        ClickType type = e.getClick();
        if (type != ClickType.LEFT && type != ClickType.SHIFT_LEFT) return;

        int slot = e.getSlot();
        if (slot < PER_PAGE) {
            long id = h.ids[slot];
            if (id == 0) return;
            DataStore.Pending pd = plugin.store().find(p.getUniqueId(), id);
            if (pd == null) return;
            claim(plugin, p, pd);
            plugin.store().save();
            reopen(plugin, p, h.page);
        } else if (slot == SLOT_ALL) {
            List<DataStore.Pending> all = plugin.store().pending(p.getUniqueId());
            if (all.isEmpty()) return;
            for (DataStore.Pending pd : all) claim(plugin, p, pd);
            plugin.store().save();
            p.sendMessage(plugin.msg("claim-all-done", "count", String.valueOf(all.size())));
            reopen(plugin, p, 0);
        } else if (slot == SLOT_PREV && h.page > 0) {
            reopen(plugin, p, h.page - 1);
        } else if (slot == SLOT_NEXT) {
            reopen(plugin, p, h.page + 1);
        }
    }

    private static void claim(RoulettePlugin plugin, Player p, DataStore.Pending pd) {
        plugin.give(p, pd.items, pd.xp);
        plugin.store().remove(p.getUniqueId(), pd.id);
        p.playSound(p.getLocation(), "entity.item.pickup", SoundCategory.MASTER, 1f, 1f);
        p.sendMessage(plugin.msg("claim-done", "prize", pd.prize + "<reset>"));
    }

    private static void reopen(RoulettePlugin plugin, Player p, int page) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) open(plugin, p, page);
        });
    }
}
