package com.example.roulette;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.ToDoubleFunction;
import java.util.logging.Logger;

public final class Util {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    private Util() {}

    /** Pilih satu elemen berdasarkan bobot. */
    public static <T> T pick(List<T> list, ToDoubleFunction<T> weight, Random random) {
        double total = 0;
        for (T t : list) total += weight.applyAsDouble(t);
        double x = random.nextDouble() * total;
        for (T t : list) {
            x -= weight.applyAsDouble(t);
            if (x < 0) return t;
        }
        return list.get(list.size() - 1);
    }

    public static Component line(String mini) {
        return RoulettePlugin.MM.deserialize(mini)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static ItemStack icon(Material material, String mini, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(line(mini));
            if (lore != null && !lore.isEmpty()) meta.lore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    public static String pretty(Material m) {
        String[] words = m.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    /** Daftar isi hadiah, digabung per jenis item. */
    public static List<Component> describe(List<ItemStack> items) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : items) {
            String label = pretty(it.getType()) + (it.getEnchantments().isEmpty()
                    && !(it.getItemMeta() instanceof EnchantmentStorageMeta) ? "" : " (enchant)");
            counts.merge(label, it.getAmount(), Integer::sum);
        }
        List<Component> lines = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            lines.add(line("<gray>• <white>" + e.getKey() + " <gray>x" + e.getValue()));
        }
        return lines;
    }

    public static String percent(double part, double total) {
        if (total <= 0) return "0%";
        return String.format(Locale.US, "%.1f%%", part * 100.0 / total);
    }

    public static String date(long millis, ZoneId zone) {
        return DATE.format(Instant.ofEpochMilli(millis).atZone(zone));
    }

    public static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /**
     * Format: "MATERIAL [jumlah] [enchant:level ...]"
     * Contoh: "DIAMOND_PICKAXE 1 efficiency:5 unbreaking:3 mending:1"
     * Jumlah di atas ukuran stack otomatis dipecah jadi beberapa stack.
     */
    public static List<ItemStack> parseItems(String line, Logger log) {
        String[] parts = line.trim().split("\\s+");
        Material m = Material.matchMaterial(parts[0]);
        if (m == null || m.isAir() || !m.isItem()) {
            log.warning("Item tidak dikenal: " + line);
            return List.of();
        }
        int amount = 1;
        int idx = 1;
        if (parts.length > 1 && parts[1].matches("\\d+")) {
            amount = Math.max(1, Integer.parseInt(parts[1]));
            idx = 2;
        }

        Map<Enchantment, Integer> enchants = new LinkedHashMap<>();
        for (int i = idx; i < parts.length; i++) {
            String[] kv = parts[i].split(":");
            Enchantment e = null;
            int level = 0;
            if (kv.length == 2) {
                e = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(kv[0].toLowerCase(Locale.ROOT)));
                level = parseInt(kv[1], 0);
            }
            if (e == null || level <= 0) {
                log.warning("Enchant tidak valid '" + parts[i] + "' di baris: " + line);
                continue;
            }
            enchants.put(e, level);
        }

        List<ItemStack> result = new ArrayList<>();
        int maxStack = Math.max(1, m.getMaxStackSize());
        while (amount > 0) {
            int n = Math.min(amount, maxStack);
            ItemStack stack = new ItemStack(m, n);
            if (!enchants.isEmpty()) {
                if (m == Material.ENCHANTED_BOOK && stack.getItemMeta() instanceof EnchantmentStorageMeta meta) {
                    for (Map.Entry<Enchantment, Integer> e : enchants.entrySet()) {
                        meta.addStoredEnchant(e.getKey(), e.getValue(), true);
                    }
                    stack.setItemMeta(meta);
                } else {
                    stack.addUnsafeEnchantments(enchants);
                }
            }
            result.add(stack);
            amount -= n;
        }
        return result;
    }
}
