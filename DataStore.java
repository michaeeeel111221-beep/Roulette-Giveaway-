package com.example.roulette;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Hadiah yang belum diklaim + riwayat roulette, disimpan di data.yml. */
public final class DataStore {

    private static final int MAX_HISTORY = 50;

    public static final class Pending {
        public final long id;
        public final long time;
        public final String tier;
        public final String prize;
        public final Material icon;
        public final List<ItemStack> items;
        public final int xp;

        public Pending(long id, long time, String tier, String prize, Material icon,
                       List<ItemStack> items, int xp) {
            this.id = id;
            this.time = time;
            this.tier = tier;
            this.prize = prize;
            this.icon = icon;
            this.items = items;
            this.xp = xp;
        }
    }

    public record Hist(long time, String tier, String prize) {}

    private final RoulettePlugin plugin;
    private final File file;
    private final Map<UUID, List<Pending>> pending = new HashMap<>();
    private final List<Hist> history = new ArrayList<>();

    public DataStore(RoulettePlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    public void load() {
        pending.clear();
        history.clear();
        if (!file.exists()) return;
        YamlConfiguration yc = YamlConfiguration.loadConfiguration(file);

        for (Map<?, ?> m : yc.getMapList("history")) {
            try {
                long time = ((Number) m.get("time")).longValue();
                history.add(new Hist(time, String.valueOf(m.get("tier")), String.valueOf(m.get("prize"))));
            } catch (Exception ignored) {
                // baris riwayat rusak, lewati
            }
        }

        ConfigurationSection ps = yc.getConfigurationSection("pending");
        if (ps == null) return;
        for (String uk : ps.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(uk);
            } catch (IllegalArgumentException e) {
                continue;
            }
            ConfigurationSection us = ps.getConfigurationSection(uk);
            if (us == null) continue;
            for (String idKey : us.getKeys(false)) {
                ConfigurationSection s = us.getConfigurationSection(idKey);
                if (s == null) continue;
                long id;
                try {
                    id = Long.parseLong(idKey);
                } catch (NumberFormatException e) {
                    continue;
                }
                List<ItemStack> items = new ArrayList<>();
                List<?> raw = s.getList("items");
                if (raw != null) {
                    for (Object o : raw) {
                        if (o instanceof ItemStack is) items.add(is);
                    }
                }
                Material icon = Material.matchMaterial(s.getString("icon", "CHEST"));
                if (icon == null) icon = Material.CHEST;
                pending.computeIfAbsent(uuid, k -> new ArrayList<>()).add(new Pending(
                        id, s.getLong("time", id),
                        s.getString("tier", "?"), s.getString("prize", "?"),
                        icon, items, s.getInt("xp", 0)));
            }
        }
    }

    public void save() {
        YamlConfiguration yc = new YamlConfiguration();

        List<Map<String, Object>> hist = new ArrayList<>();
        for (Hist h : history) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("time", h.time());
            m.put("tier", h.tier());
            m.put("prize", h.prize());
            hist.add(m);
        }
        yc.set("history", hist);

        for (Map.Entry<UUID, List<Pending>> e : pending.entrySet()) {
            for (Pending p : e.getValue()) {
                String base = "pending." + e.getKey() + "." + p.id;
                yc.set(base + ".time", p.time);
                yc.set(base + ".tier", p.tier);
                yc.set(base + ".prize", p.prize);
                yc.set(base + ".icon", p.icon.name());
                yc.set(base + ".xp", p.xp);
                yc.set(base + ".items", p.items);
            }
        }

        try {
            plugin.getDataFolder().mkdirs();
            yc.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Gagal menyimpan data.yml: " + ex.getMessage());
        }
    }

    /** Salinan daftar hadiah belum diklaim, terlama dulu. */
    public List<Pending> pending(UUID uuid) {
        List<Pending> list = new ArrayList<>(pending.getOrDefault(uuid, List.of()));
        list.sort(Comparator.comparingLong(p -> p.id));
        return list;
    }

    public Pending find(UUID uuid, long id) {
        for (Pending p : pending.getOrDefault(uuid, List.of())) {
            if (p.id == id) return p;
        }
        return null;
    }

    public void addPending(UUID uuid, Pending p) {
        pending.computeIfAbsent(uuid, k -> new ArrayList<>()).add(p);
    }

    public void remove(UUID uuid, long id) {
        List<Pending> list = pending.get(uuid);
        if (list == null) return;
        list.removeIf(p -> p.id == id);
        if (list.isEmpty()) pending.remove(uuid);
    }

    public void addHistory(Hist h) {
        history.add(h);
        while (history.size() > MAX_HISTORY) history.remove(0);
    }

    /** Terbaru dulu. */
    public List<Hist> history() {
        List<Hist> copy = new ArrayList<>(history);
        java.util.Collections.reverse(copy);
        return copy;
    }
}
