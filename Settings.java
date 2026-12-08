package com.example.roulette;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/** Hasil baca config.yml. Dibuat ulang tiap /roulette reload. */
public final class Settings {

    public record BuffSpec(PotionEffectType type, int amplifier, int seconds) {
        public PotionEffect toEffect() {
            return new PotionEffect(type, seconds * 20, amplifier, false, true, true);
        }
    }

    public static final class Prize {
        public final String key;
        public final String name;
        public final Material icon;
        public final double weight;
        public final List<ItemStack> items;
        public final int xp;
        /** null = pakai buff milik tier. */
        public final List<BuffSpec> buffs;
        /** null = pakai pesan standar. */
        public final String announce;

        Prize(String key, String name, Material icon, double weight, List<ItemStack> items,
              int xp, List<BuffSpec> buffs, String announce) {
            this.key = key;
            this.name = name;
            this.icon = icon;
            this.weight = weight;
            this.items = items;
            this.xp = xp;
            this.buffs = buffs;
            this.announce = announce;
        }
    }

    public static final class Tier {
        public final String key;
        public final String name;
        public final Material icon;
        public final double weight;
        public final List<BuffSpec> buffs;
        public final boolean lightning;
        public final int particles;
        public final String sound;
        public final List<Prize> prizes = new ArrayList<>();

        Tier(String key, String name, Material icon, double weight, List<BuffSpec> buffs,
             boolean lightning, int particles, String sound) {
            this.key = key;
            this.name = name;
            this.icon = icon;
            this.weight = weight;
            this.buffs = buffs;
            this.lightning = lightning;
            this.particles = particles;
            this.sound = sound;
        }
    }

    public String owner = "";
    public int countdown = 10;
    public int spinSteps = 30;
    public int holdTicks = 50;
    public int testCooldown = 15;
    public int historyShow = 10;
    public ZoneId zone = ZoneId.of("Asia/Jakarta");
    public final List<Tier> tiers = new ArrayList<>();

    public Tier findTier(String text) {
        for (Tier t : tiers) {
            if (t.key.equalsIgnoreCase(text)) return t;
            if (RoulettePlugin.MM.stripTags(t.name).equalsIgnoreCase(text)) return t;
        }
        return null;
    }

    public static Settings load(RoulettePlugin plugin) {
        Logger log = plugin.getLogger();
        FileConfiguration c = plugin.getConfig();
        Settings s = new Settings();

        s.owner = c.getString("owner", "");
        s.countdown = Math.max(0, c.getInt("countdown-seconds", 10));
        s.spinSteps = Math.max(10, Math.min(80, c.getInt("spin-steps", 30)));
        s.holdTicks = Math.max(10, c.getInt("hold-ticks", 50));
        s.testCooldown = Math.max(0, c.getInt("test-cooldown-seconds", 15));
        s.historyShow = Math.max(1, c.getInt("history-show", 10));
        try {
            s.zone = ZoneId.of(c.getString("timezone", "Asia/Jakarta"));
        } catch (Exception e) {
            log.warning("timezone tidak valid, pakai Asia/Jakarta");
        }

        ConfigurationSection ts = c.getConfigurationSection("tiers");
        if (ts == null) {
            log.severe("Bagian 'tiers' tidak ada di config.yml");
            return s;
        }
        for (String tk : ts.getKeys(false)) {
            ConfigurationSection t = ts.getConfigurationSection(tk);
            if (t == null) continue;

            Tier tier = new Tier(
                    tk,
                    t.getString("name", tk),
                    material(t.getString("icon"), Material.CHEST),
                    Math.max(0.0, t.getDouble("chance", 1)),
                    parseBuffs(t.getStringList("buffs"), log),
                    t.getBoolean("lightning", false),
                    Math.max(0, t.getInt("particles", 20)),
                    t.getString("sound", "entity.player.levelup"));

            ConfigurationSection ps = t.getConfigurationSection("prizes");
            if (ps != null) {
                for (String pk : ps.getKeys(false)) {
                    ConfigurationSection p = ps.getConfigurationSection(pk);
                    if (p == null) continue;

                    List<ItemStack> items = new ArrayList<>();
                    for (String line : p.getStringList("items")) {
                        items.addAll(Util.parseItems(line, log));
                    }
                    int xp = Math.max(0, p.getInt("xp", 0));
                    if (items.isEmpty() && xp == 0) {
                        log.warning("Hadiah '" + tk + "." + pk + "' kosong, dilewati.");
                        continue;
                    }
                    Material fallback = items.isEmpty() ? Material.EXPERIENCE_BOTTLE : items.get(0).getType();
                    List<BuffSpec> buffs = p.isList("buffs") ? parseBuffs(p.getStringList("buffs"), log) : null;
                    tier.prizes.add(new Prize(
                            pk,
                            p.getString("name", pk),
                            material(p.getString("icon"), fallback),
                            Math.max(0.0, p.getDouble("weight", 1)),
                            items, xp, buffs,
                            p.getString("announce")));
                }
            }

            if (tier.prizes.isEmpty() || tier.weight <= 0) {
                log.warning("Tier '" + tk + "' dilewati (tidak ada hadiah valid atau chance 0).");
                continue;
            }
            s.tiers.add(tier);
        }

        if (s.tiers.isEmpty()) {
            log.severe("Tidak ada tier valid di config.yml. Roulette tidak bisa dijalankan.");
        }
        return s;
    }

    private static Material material(String name, Material fallback) {
        if (name == null) return fallback;
        Material m = Material.matchMaterial(name);
        return (m == null || m.isAir()) ? fallback : m;
    }

    /** Format: "efek:level:detik", contoh "haste:2:300". */
    private static List<BuffSpec> parseBuffs(List<String> lines, Logger log) {
        List<BuffSpec> list = new ArrayList<>();
        for (String line : lines) {
            String[] a = line.trim().split(":");
            if (a.length < 3) {
                log.warning("Format buff salah (pakai efek:level:detik): " + line);
                continue;
            }
            PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(a[0].toLowerCase(Locale.ROOT)));
            if (type == null) {
                log.warning("Efek tidak dikenal: " + line);
                continue;
            }
            int level = Util.parseInt(a[1], 1);
            int seconds = Util.parseInt(a[2], 60);
            list.add(new BuffSpec(type, Math.max(0, level - 1), Math.max(1, seconds)));
        }
        return list;
    }
}
