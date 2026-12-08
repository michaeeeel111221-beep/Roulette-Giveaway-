package com.example.roulette;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Satu kali jalannya roulette: hitung mundur, putaran 1 (tier), putaran 2 (hadiah),
 * lalu pembagian hadiah. Hasil sudah ditentukan di awal, animasi hanya tampilan.
 */
public final class RouletteSession {

    public static final class Holder implements InventoryHolder {
        private final RouletteSession session;
        private Inventory inventory;

        Holder(RouletteSession session) {
            this.session = session;
        }

        public RouletteSession session() {
            return session;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final RoulettePlugin plugin;
    private final Settings settings;
    private final boolean test;
    private final String starter;
    private final Set<UUID> viewers = new LinkedHashSet<>();
    private final Random random = new Random();
    private final Settings.Tier tier;
    private final Settings.Prize prize;

    private Inventory current;
    private boolean active = true;
    private boolean switching = false;

    public RouletteSession(RoulettePlugin plugin, Settings settings, boolean test,
                           List<Player> players, String starter) {
        this.plugin = plugin;
        this.settings = settings;
        this.test = test;
        this.starter = starter;
        for (Player p : players) viewers.add(p.getUniqueId());
        this.tier = Util.pick(settings.tiers, t -> t.weight, random);
        this.prize = Util.pick(tier.prizes, p -> p.weight, random);
    }

    // ------------------------------------------------------------ kontrol

    public void start() {
        if (test || settings.countdown <= 0) {
            stageTier();
        } else {
            countdown(settings.countdown);
        }
    }

    public void cancel() {
        if (!active) return;
        active = false;
        for (Player p : online()) p.closeInventory();
        plugin.sessionEnded(this);
    }

    public void removeViewer(UUID id) {
        viewers.remove(id);
    }

    public boolean shouldReopen(Player p) {
        return active && !switching && current != null
                && viewers.contains(p.getUniqueId()) && p.isOnline() && !p.isDead();
    }

    public void reopen(Player p) {
        if (shouldReopen(p)) p.openInventory(current);
    }

    private List<Player> online() {
        List<Player> list = new ArrayList<>();
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) list.add(p);
        }
        return list;
    }

    private void later(long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (active) r.run();
        }, Math.max(1L, ticks));
    }

    // ---------------------------------------------------------- hitung mundur

    private void countdown(int n) {
        if (!active) return;
        if (n <= 0) {
            stageTier();
            return;
        }
        for (Player p : online()) {
            p.showTitle(Title.title(
                    plugin.msg("countdown-title", "n", String.valueOf(n)),
                    plugin.msg("countdown-subtitle"),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO)));
            p.playSound(p.getLocation(), "block.note_block.pling", SoundCategory.MASTER,
                    1f, n <= 3 ? 1.7f : 1.0f);
        }
        later(20, () -> countdown(n - 1));
    }

    // ------------------------------------------------------------- putaran

    private void stageTier() {
        List<ItemStack> fill = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            fill.add(tierIcon(Util.pick(settings.tiers, t -> t.weight, random)));
        }
        spin(plugin.msg("gui-title-tier"), fill, tierIcon(tier), this::stagePrize);
    }

    private void stagePrize() {
        List<ItemStack> fill = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            fill.add(prizeIcon(Util.pick(tier.prizes, p -> p.weight, random)));
        }
        spin(plugin.msg("gui-title-prize", "tier", tier.name + "<reset>"), fill, prizeIcon(prize), this::end);
    }

    private ItemStack tierIcon(Settings.Tier t) {
        return Util.icon(t.icon, t.name, null);
    }

    private ItemStack prizeIcon(Settings.Prize p) {
        List<Component> lore = Util.describe(p.items);
        if (p.xp > 0) lore.add(Util.line("<gray>• <green>" + p.xp + " XP"));
        return Util.icon(p.icon, p.name, lore);
    }

    private void spin(Component title, List<ItemStack> fill, ItemStack result, Runnable done) {
        Holder holder = new Holder(this);
        Inventory inv = Bukkit.createInventory(holder, 27, title);
        holder.inventory = inv;

        ItemStack filler = Util.icon(Material.GRAY_STAINED_GLASS_PANE, "<dark_gray> ", null);
        ItemStack pointerTop = Util.icon(Material.END_ROD, "<yellow>▼", null);
        ItemStack pointerBottom = Util.icon(Material.END_ROD, "<yellow>▲", null);
        for (int i = 0; i < 9; i++) {
            inv.setItem(i, filler);
            inv.setItem(18 + i, filler);
        }
        inv.setItem(4, pointerTop);
        inv.setItem(22, pointerBottom);

        int steps = settings.spinSteps;
        ItemStack[] seq = new ItemStack[steps + 9];
        for (int i = 0; i < seq.length; i++) {
            seq[i] = fill.get(random.nextInt(fill.size()));
        }
        seq[steps + 4] = result; // frame terakhir: slot tengah (13) = hasil

        openForAll(inv);
        frame(inv, seq, 0, steps, done);
    }

    private void openForAll(Inventory inv) {
        switching = true;
        current = inv;
        for (Player p : online()) p.openInventory(inv);
        switching = false;
    }

    private void frame(Inventory inv, ItemStack[] seq, int f, int steps, Runnable done) {
        if (!active) return;
        for (int k = 0; k < 9; k++) {
            inv.setItem(9 + k, seq[f + k]);
        }
        if (f >= steps) {
            for (Player p : online()) {
                p.playSound(p.getLocation(), "entity.player.levelup", SoundCategory.MASTER, 0.8f, 1.3f);
            }
            later(settings.holdTicks, done);
            return;
        }
        for (Player p : online()) {
            p.playSound(p.getLocation(), "block.note_block.hat", SoundCategory.MASTER, 0.6f, 1.2f);
        }
        double t = (double) f / steps;
        long delay = Math.round(2 + 8 * t * t); // makin lama makin pelan
        later(delay, () -> frame(inv, seq, f + 1, steps, done));
    }

    // ---------------------------------------------------------------- akhir

    private void end() {
        if (!active) return;
        active = false;
        for (Player p : online()) p.closeInventory();
        plugin.sessionEnded(this);

        if (test) {
            for (Player p : online()) {
                p.sendMessage(plugin.msg("test-result", "tier", tier.name + "<reset>", "prize", prize.name + "<reset>"));
                p.playSound(p.getLocation(), tier.sound, SoundCategory.MASTER, 1f, 1f);
            }
            return;
        }
        award();
    }

    private void award() {
        long id = System.currentTimeMillis();
        List<Settings.BuffSpec> buffs = prize.buffs != null ? prize.buffs : tier.buffs;

        Title title = Title.title(
                RoulettePlugin.MM.deserialize(tier.name),
                RoulettePlugin.MM.deserialize(prize.name),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofSeconds(1)));

        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.give(p, prize.items, prize.xp);
            for (Settings.BuffSpec b : buffs) p.addPotionEffect(b.toEffect());
            p.showTitle(title);
            p.playSound(p.getLocation(), tier.sound, SoundCategory.MASTER, 1f, 1f);
            visuals(p);
        }

        for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
            if (op.isOnline() || !op.hasPlayedBefore()) continue;
            plugin.store().addPending(op.getUniqueId(), new DataStore.Pending(
                    id, id, tier.name, prize.name, prize.icon, prize.items, prize.xp));
        }
        plugin.store().addHistory(new DataStore.Hist(id, tier.name, prize.name));
        plugin.store().save();

        Component announce;
        if (prize.announce != null) {
            announce = RoulettePlugin.MM.deserialize(plugin.fmt(prize.announce,
                    "owner", starter, "tier", tier.name + "<reset>", "prize", prize.name + "<reset>"));
        } else {
            announce = plugin.msg("result",
                    "owner", starter, "tier", tier.name + "<reset>", "prize", prize.name + "<reset>");
        }
        Bukkit.broadcast(announce);
    }

    /** Partikel dan petir visual (tanpa damage) di sekitar pemain. */
    private void visuals(Player p) {
        World w = p.getWorld();
        Location base = p.getLocation().add(0, 1, 0);
        int n = tier.particles;
        if (n > 0) {
            w.spawnParticle(Particle.TOTEM_OF_UNDYING, base, n, 0.6, 0.9, 0.6, 0.35);
            w.spawnParticle(Particle.FIREWORK, base, n, 0.5, 0.8, 0.5, 0.15);
            w.spawnParticle(Particle.END_ROD, base, Math.max(1, n / 2), 0.5, 0.8, 0.5, 0.1);
        }
        if (tier.lightning) {
            Location spot = p.getLocation().add(random.nextInt(9) - 4, 0, random.nextInt(9) - 4);
            w.strikeLightningEffect(spot);
        }
    }
}
