package com.example.roulette;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class RoulettePlugin extends JavaPlugin implements CommandExecutor, TabCompleter {

    public static final MiniMessage MM = MiniMessage.miniMessage();

    private Settings settings;
    private DataStore store;
    private RouletteSession realSession;
    private final Map<UUID, RouletteSession> testSessions = new HashMap<>();
    private final Map<UUID, Long> lastTest = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = Settings.load(this);
        store = new DataStore(this);
        store.load();

        getServer().getPluginManager().registerEvents(new RouletteListener(this), this);

        PluginCommand command = getCommand("roulette");
        if (command != null) {
            command.setExecutor(this);
            command.setTabCompleter(this);
        }

        if (settings.owner.isBlank() || settings.owner.equals("GANTI_NAMA_KAMU")) {
            getLogger().warning("Isi 'owner' di config.yml dengan nama Minecraft kamu, lalu /roulette reload.");
        }
    }

    @Override
    public void onDisable() {
        if (realSession != null) realSession.cancel();
        for (RouletteSession s : new ArrayList<>(testSessions.values())) s.cancel();
        if (store != null) store.save();
    }

    // -------------------------------------------------------------- akses

    public Settings settings() {
        return settings;
    }

    public DataStore store() {
        return store;
    }

    public void sessionEnded(RouletteSession s) {
        if (realSession == s) realSession = null;
        testSessions.values().removeIf(t -> t == s);
    }

    public void removeViewer(UUID id) {
        if (realSession != null) realSession.removeViewer(id);
        RouletteSession t = testSessions.get(id);
        if (t != null) t.cancel();
    }

    // ------------------------------------------------------------- pesan

    public String fmt(String raw, String... pairs) {
        String out = raw;
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            out = out.replace("{" + pairs[i] + "}", pairs[i + 1]);
        }
        return out;
    }

    public Component msg(String key, String... pairs) {
        return MM.deserialize(fmt(getConfig().getString("messages." + key, key), pairs));
    }

    // ------------------------------------------------------------ hadiah

    /** Masukkan ke inventory; kalau penuh, sisanya jatuh dari badan pemain. */
    public void give(Player p, List<ItemStack> items, int xp) {
        for (ItemStack item : items) {
            Map<Integer, ItemStack> left = p.getInventory().addItem(item.clone());
            for (ItemStack rest : left.values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), rest);
            }
        }
        if (xp > 0) p.giveExp(xp);
    }

    // ----------------------------------------------------------- command

    private boolean isOwner(CommandSender sender) {
        if (sender instanceof ConsoleCommandSender) return true;
        return sender instanceof Player p && p.getName().equalsIgnoreCase(settings.owner);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (!isOwner(sender)) {
                sender.sendMessage(msg("no-permission"));
                return true;
            }
            startReal(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                if (!isOwner(sender)) {
                    sender.sendMessage(msg("no-permission"));
                } else if (realSession != null) {
                    sender.sendMessage(msg("reload-blocked"));
                } else {
                    reloadConfig();
                    settings = Settings.load(this);
                    store.load();
                    sender.sendMessage(msg("reloaded"));
                }
            }
            case "chances" -> showChances(sender, args.length > 1 ? String.join(" ", List.of(args).subList(1, args.length)) : null);
            case "test" -> startTest(sender);
            case "history" -> showHistory(sender);
            case "claim" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(msg("player-only"));
                } else if (store.pending(p.getUniqueId()).isEmpty()) {
                    sender.sendMessage(msg("claim-empty"));
                } else {
                    ClaimMenu.open(this, p, 0);
                }
            }
            default -> sender.sendMessage(msg("usage"));
        }
        return true;
    }

    private void startReal(CommandSender sender) {
        if (settings.tiers.isEmpty()) {
            sender.sendMessage(msg("config-invalid"));
            return;
        }
        if (realSession != null) {
            sender.sendMessage(msg("running"));
            return;
        }
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (players.isEmpty()) {
            sender.sendMessage(msg("no-players"));
            return;
        }
        for (RouletteSession t : new ArrayList<>(testSessions.values())) t.cancel();

        realSession = new RouletteSession(this, settings, false, players, sender.getName());
        realSession.start();
        sender.sendMessage(msg("started"));
    }

    private void startTest(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(msg("player-only"));
            return;
        }
        if (settings.tiers.isEmpty()) {
            sender.sendMessage(msg("config-invalid"));
            return;
        }
        if (realSession != null) {
            sender.sendMessage(msg("running"));
            return;
        }
        if (testSessions.containsKey(p.getUniqueId())) {
            sender.sendMessage(msg("test-running"));
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastTest.get(p.getUniqueId());
        long cooldownMs = settings.testCooldown * 1000L;
        if (last != null && now - last < cooldownMs) {
            long left = (cooldownMs - (now - last) + 999) / 1000;
            sender.sendMessage(msg("test-cooldown", "seconds", String.valueOf(left)));
            return;
        }
        lastTest.put(p.getUniqueId(), now);

        RouletteSession session = new RouletteSession(this, settings, true, List.of(p), p.getName());
        testSessions.put(p.getUniqueId(), session);
        session.start();
    }

    private void showChances(CommandSender sender, String arg) {
        if (settings.tiers.isEmpty()) {
            sender.sendMessage(msg("config-invalid"));
            return;
        }
        if (arg == null) {
            double total = 0;
            for (Settings.Tier t : settings.tiers) total += t.weight;
            sender.sendMessage(msg("chances-header"));
            for (Settings.Tier t : settings.tiers) {
                sender.sendMessage(msg("chances-tier-line",
                        "tier", t.name + "<reset>",
                        "chance", Util.percent(t.weight, total),
                        "count", String.valueOf(t.prizes.size())));
            }
            sender.sendMessage(msg("chances-footer"));
            return;
        }

        Settings.Tier tier = settings.findTier(arg);
        if (tier == null) {
            sender.sendMessage(msg("unknown-tier"));
            return;
        }
        double total = 0;
        for (Settings.Prize p : tier.prizes) total += p.weight;
        sender.sendMessage(msg("chances-prize-header", "tier", tier.name + "<reset>"));
        for (Settings.Prize p : tier.prizes) {
            List<Component> lines = new ArrayList<>(Util.describe(p.items));
            if (p.xp > 0) lines.add(Util.line("<gray>• <green>" + p.xp + " XP"));
            Component line = msg("chances-prize-line",
                    "prize", p.name + "<reset>",
                    "chance", Util.percent(p.weight, total));
            sender.sendMessage(line.hoverEvent(HoverEvent.showText(
                    Component.join(JoinConfiguration.newlines(), lines))));
        }
    }

    private void showHistory(CommandSender sender) {
        List<DataStore.Hist> list = store.history();
        if (list.isEmpty()) {
            sender.sendMessage(msg("history-empty"));
            return;
        }
        sender.sendMessage(msg("history-header"));
        int shown = 0;
        for (DataStore.Hist h : list) {
            if (shown++ >= settings.historyShow) break;
            sender.sendMessage(msg("history-line",
                    "date", Util.date(h.time(), settings.zone),
                    "tier", h.tier() + "<reset>",
                    "prize", h.prize() + "<reset>"));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            List<String> base = new ArrayList<>(List.of("chances", "test", "history", "claim"));
            if (isOwner(sender)) base.add("reload");
            for (String s : base) {
                if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(s);
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("chances")) {
            for (Settings.Tier t : settings.tiers) {
                if (t.key.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(t.key);
            }
        }
        return out;
    }
}
