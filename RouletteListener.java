package com.example.roulette;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;

public final class RouletteListener implements Listener {

    private final RoulettePlugin plugin;

    public RouletteListener(RoulettePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        InventoryHolder holder = e.getView().getTopInventory().getHolder();
        if (holder instanceof RouletteSession.Holder) {
            e.setCancelled(true);
        } else if (holder instanceof ClaimMenu.Holder claim) {
            e.setCancelled(true);
            if (e.getWhoClicked() instanceof Player p) {
                ClaimMenu.click(plugin, p, claim, e);
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder holder = e.getView().getTopInventory().getHolder();
        if (holder instanceof RouletteSession.Holder || holder instanceof ClaimMenu.Holder) {
            e.setCancelled(true);
        }
    }

    /** Selama animasi, GUI nggak bisa ditutup: kalau ditutup, dibuka lagi. */
    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof RouletteSession.Holder holder)) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        RouletteSession session = holder.session();
        if (!session.shouldReopen(p)) return;
        Bukkit.getScheduler().runTask(plugin, () -> session.reopen(p));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.removeViewer(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            int count = plugin.store().pending(p.getUniqueId()).size();
            if (count > 0) {
                p.sendMessage(plugin.msg("join-pending", "count", String.valueOf(count)));
            }
        }, 60L);
    }
}
