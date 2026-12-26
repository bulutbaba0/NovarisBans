package com.novaris.bans;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NovarisBans extends JavaPlugin implements Listener {

    private File dataFile;
    private FileConfiguration data;
    private final String PREFIX = color("&#FF5A5A&lNOVARIS &8| &7");
    private final List<String> managedCommands = Arrays.asList(
            "ban", "unban", "banip", "unbanip",
            "mute", "unmute", "muteip", "unmuteip",
            "checkban", "checkmute"
    );

    @Override
    public void onEnable() {
        HandlerList.unregisterAll((org.bukkit.plugin.Plugin) this);
        loadData();
        registerCommandsSafe();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("NovarisBans aktif!");
    }

    @Override
    public void onDisable() {
        saveData();
        HandlerList.unregisterAll((org.bukkit.plugin.Plugin) this);
        unregisterCommandsSafe();
        data = null;
        dataFile = null;
    }

    private void registerCommandsSafe() {
        for (String name : managedCommands) {
            PluginCommand cmd = getCommand(name);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            }
        }
    }

    private void unregisterCommandsSafe() {
        try {
            Field mapField = Bukkit.getServer().getClass().getDeclaredField("commandMap");
            mapField.setAccessible(true);
            CommandMap commandMap = (CommandMap) mapField.get(Bukkit.getServer());

            Field knownField = commandMap.getClass().getDeclaredField("knownCommands");
            knownField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, Command> known = (Map<String, Command>) knownField.get(commandMap);

            for (String name : managedCommands) {
                PluginCommand cmd = getCommand(name);
                if (cmd != null) {
                    cmd.setExecutor(null);
                    cmd.setTabCompleter(null);
                }
                known.entrySet().removeIf(entry ->
                        entry.getKey().equalsIgnoreCase(name)
                                || entry.getKey().equalsIgnoreCase("novarisbans:" + name)
                );
            }
        } catch (ReflectiveOperationException ignored) {
            // Farkli Paper/CraftBukkit yapisinda sessizce gec
        }
    }

    private void loadData() {
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            dataFile.getParentFile().mkdirs();
            try {
                dataFile.createNewFile();
            } catch (IOException e) {
                getLogger().warning("data.yml olusturulamadi: " + e.getMessage());
            }
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
    }

    private void saveData() {
        if (data == null || dataFile == null) return;
        try {
            data.save(dataFile);
        } catch (IOException e) {
            getLogger().warning("data.yml kaydedilemedi: " + e.getMessage());
        }
    }

    private String color(String msg) {
        if (msg == null) return "";
        Pattern pattern = Pattern.compile("&#([A-Fa-f0-9]{6})");
        Matcher matcher = pattern.matcher(msg);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String hex = matcher.group(1);
            StringBuilder replacement = new StringBuilder("§x");
            for (char c : hex.toCharArray()) {
                replacement.append('§').append(c);
            }
            matcher.appendReplacement(buffer, replacement.toString());
        }
        matcher.appendTail(buffer);
        return ChatColor.translateAlternateColorCodes('&', buffer.toString());
    }

    private String sanitizeIp(String ip) {
        return ip.replace('.', '_').replace(':', '_');
    }

    private String getPlayerIp(String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p != null && p.getAddress() != null) {
            return p.getAddress().getAddress().getHostAddress();
        }
        OfflinePlayer op = Bukkit.getOfflinePlayer(name);
        return data != null ? data.getString("ips." + op.getUniqueId(), null) : null;
    }

    private long parseDuration(String input) {
        Pattern p = Pattern.compile("(\\d+)([smhdw])");
        Matcher m = p.matcher(input.toLowerCase());
        long total = 0;
        while (m.find()) {
            long val = Long.parseLong(m.group(1));
            switch (m.group(2)) {
                case "s": total += val * 1000L; break;
                case "m": total += val * 60_000L; break;
                case "h": total += val * 3_600_000L; break;
                case "d": total += val * 86_400_000L; break;
                case "w": total += val * 604_800_000L; break;
            }
        }
        return total;
    }

    private String formatDuration(long millis) {
        if (millis <= 0) return "Kalıcı";
        long days = TimeUnit.MILLISECONDS.toDays(millis);
        millis -= TimeUnit.DAYS.toMillis(days);
        long hours = TimeUnit.MILLISECONDS.toHours(millis);
        millis -= TimeUnit.HOURS.toMillis(hours);
        long minutes = TimeUnit.MILLISECONDS.toMinutes(millis);
        millis -= TimeUnit.MINUTES.toMillis(minutes);
        long seconds = TimeUnit.MILLISECONDS.toSeconds(millis);

        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("g ");
        if (hours > 0) sb.append(hours).append("s ");
        if (minutes > 0) sb.append(minutes).append("dk ");
        if (seconds > 0 && sb.isEmpty()) sb.append(seconds).append("sn");
        return sb.toString().trim();
    }

    private String buildBanScreen(String title, String reason, String by, long end) {
        String kalan = (end == -1) ? "Kalıcı" : formatDuration(Math.max(0, end - System.currentTimeMillis()));
        return color(
                "&#FF5A5A&lNOVARIS CRAFT\n\n" +
                "&c" + title + "\n\n" +
                "&7Sebep: &f" + reason + "\n" +
                "&7Yetkili: &e" + by + "\n" +
                "&7Kalan Süre: &e" + kalan
        );
    }

    private boolean isExpired(String path) {
        if (data == null || !data.contains(path)) return true;
        long end = data.getLong(path + ".end", -1);
        if (end != -1 && System.currentTimeMillis() >= end) {
            data.set(path, null);
            saveData();
            return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (data == null) return;
        String ip = event.getAddress().getHostAddress();
        UUID uuid = event.getUniqueId();
        data.set("ips." + uuid, ip);

        String banPath = "bans." + uuid;
        if (!isExpired(banPath)) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, buildBanScreen(
                    "Sunucudan yasaklandınız!",
                    data.getString(banPath + ".reason", "Belirtilmedi"),
                    data.getString(banPath + ".by", "Konsol"),
                    data.getLong(banPath + ".end", -1)
            ));
            return;
        }

        String ipBanPath = "ipbans." + sanitizeIp(ip);
        if (!isExpired(ipBanPath)) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, buildBanScreen(
                    "IP adresiniz yasaklandı!",
                    data.getString(ipBanPath + ".reason", "Belirtilmedi"),
                    data.getString(ipBanPath + ".by", "Konsol"),
                    data.getLong(ipBanPath + ".end", -1)
            ));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        if (data == null) return;
        Player p = event.getPlayer();
        String mutePath = "mutes." + p.getUniqueId();
        String ip = p.getAddress() != null ? p.getAddress().getAddress().getHostAddress() : null;
        String ipMutePath = ip != null ? "ipmutes." + sanitizeIp(ip) : null;

        String activePath = null;
        if (!isExpired(mutePath)) {
            activePath = mutePath;
        } else if (ipMutePath != null && !isExpired(ipMutePath)) {
            activePath = ipMutePath;
        }

        if (activePath != null) {
            event.setCancelled(true);
            long end = data.getLong(activePath + ".end", -1);
            String reason = data.getString(activePath + ".reason", "Belirtilmedi");
            String kalan = (end == -1) ? "Kalıcı" : formatDuration(Math.max(0, end - System.currentTimeMillis()));
            p.sendMessage(PREFIX + color("&cSusturuldunuz! &7Sebep: &f" + reason + " &8| &7Kalan: &e" + kalan));
        }
    }

    private long resolveEnd(String[] args, int durationIndex, int[] reasonStartHolder) {
        if (args.length > durationIndex) {
            long parsed = parseDuration(args[durationIndex]);
            if (parsed > 0) {
                reasonStartHolder[0] = durationIndex + 1;
                return System.currentTimeMillis() + parsed;
            }
        }
        reasonStartHolder[0] = durationIndex;
        return -1;
    }

    private String joinReason(String[] args, int start) {
        if (args.length <= start) return "Belirtilmedi";
        return String.join(" ", Arrays.copyOfRange(args, start, args.length));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    names.add(p.getName());
                }
            }
            return names;
        }
        return Collections.emptyList();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase();

        switch (cmd) {
            case "ban": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/ban <oyuncu> [süre] [sebep]"));
                    return true;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
                int[] rStart = new int[1];
                long end = resolveEnd(args, 1, rStart);
                String reason = joinReason(args, rStart[0]);

                String path = "bans." + target.getUniqueId();
                data.set(path + ".name", args[0]);
                data.set(path + ".reason", reason);
                data.set(path + ".by", sender.getName());
                data.set(path + ".end", end);
                saveData();

                if (target.isOnline() && target.getPlayer() != null) {
                    target.getPlayer().kickPlayer(buildBanScreen("Sunucudan yasaklandınız!", reason, sender.getName(), end));
                }
                Bukkit.broadcastMessage(PREFIX + color("&e" + args[0] + " &7yasaklandı! &8(&f" + reason + "&8)"));
                return true;
            }
            case "unban": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/unban <oyuncu>"));
                    return true;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
                data.set("bans." + target.getUniqueId(), null);
                saveData();
                sender.sendMessage(PREFIX + color("&a" + args[0] + " &7banı kaldırıldı."));
                return true;
            }
            case "banip": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/banip <oyuncu|ip> [süre] [sebep]"));
                    return true;
                }
                String ip = args[0].contains(".") ? args[0] : getPlayerIp(args[0]);
                if (ip == null) {
                    sender.sendMessage(PREFIX + color("&cOyuncunun IP adresi bulunamadı."));
                    return true;
                }
                int[] rStart = new int[1];
                long end = resolveEnd(args, 1, rStart);
                String reason = joinReason(args, rStart[0]);

                String path = "ipbans." + sanitizeIp(ip);
                data.set(path + ".ip", ip);
                data.set(path + ".reason", reason);
                data.set(path + ".by", sender.getName());
                data.set(path + ".end", end);
                saveData();

                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getAddress() != null && p.getAddress().getAddress().getHostAddress().equals(ip)) {
                        p.kickPlayer(buildBanScreen("IP adresiniz yasaklandı!", reason, sender.getName(), end));
                    }
                }
                sender.sendMessage(PREFIX + color("&cIP banlandı: &e" + ip + " &8(&f" + reason + "&8)"));
                return true;
            }
            case "unbanip": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/unbanip <oyuncu|ip>"));
                    return true;
                }
                String ip = args[0].contains(".") ? args[0] : getPlayerIp(args[0]);
                if (ip == null) {
                    sender.sendMessage(PREFIX + color("&cIP adresi bulunamadı."));
                    return true;
                }
                data.set("ipbans." + sanitizeIp(ip), null);
                saveData();
                sender.sendMessage(PREFIX + color("&aIP banı kaldırıldı: &e" + ip));
                return true;
            }
            case "mute": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/mute <oyuncu> [süre] [sebep]"));
                    return true;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
                int[] rStart = new int[1];
                long end = resolveEnd(args, 1, rStart);
                String reason = joinReason(args, rStart[0]);

                String path = "mutes." + target.getUniqueId();
                data.set(path + ".name", args[0]);
                data.set(path + ".reason", reason);
                data.set(path + ".by", sender.getName());
                data.set(path + ".end", end);
                saveData();

                if (target.isOnline() && target.getPlayer() != null) {
                    target.getPlayer().sendMessage(PREFIX + color("&cSusturuldunuz! &7Sebep: &f" + reason));
                }
                Bukkit.broadcastMessage(PREFIX + color("&e" + args[0] + " &7susturuldu! &8(&f" + reason + "&8)"));
                return true;
            }
            case "unmute": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/unmute <oyuncu>"));
                    return true;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
                data.set("mutes." + target.getUniqueId(), null);
                saveData();
                sender.sendMessage(PREFIX + color("&a" + args[0] + " &7susturması kaldırıldı."));
                return true;
            }
            case "muteip": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/muteip <oyuncu|ip> [süre] [sebep]"));
                    return true;
                }
                String ip = args[0].contains(".") ? args[0] : getPlayerIp(args[0]);
                if (ip == null) {
                    sender.sendMessage(PREFIX + color("&cOyuncunun IP adresi bulunamadı."));
                    return true;
                }
                int[] rStart = new int[1];
                long end = resolveEnd(args, 1, rStart);
                String reason = joinReason(args, rStart[0]);

                String path = "ipmutes." + sanitizeIp(ip);
                data.set(path + ".ip", ip);
                data.set(path + ".reason", reason);
                data.set(path + ".by", sender.getName());
                data.set(path + ".end", end);
                saveData();

                sender.sendMessage(PREFIX + color("&cIP susturuldu: &e" + ip + " &8(&f" + reason + "&8)"));
                return true;
            }
            case "unmuteip": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/unmuteip <oyuncu|ip>"));
                    return true;
                }
                String ip = args[0].contains(".") ? args[0] : getPlayerIp(args[0]);
                if (ip == null) {
                    sender.sendMessage(PREFIX + color("&cIP adresi bulunamadı."));
                    return true;
                }
                data.set("ipmutes." + sanitizeIp(ip), null);
                saveData();
                sender.sendMessage(PREFIX + color("&aIP susturması kaldırıldı: &e" + ip));
                return true;
            }
            case "checkban": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/checkban <oyuncu|ip>"));
                    return true;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
                String banPath = "bans." + target.getUniqueId();
                boolean banned = !isExpired(banPath);

                String ip = args[0].contains(".") ? args[0] : getPlayerIp(args[0]);
                boolean ipBanned = ip != null && !isExpired("ipbans." + sanitizeIp(ip));

                sender.sendMessage(PREFIX + color("&e" + args[0] + " &7Ban Durumu:"));
                sender.sendMessage(color("  &7Hesap Ban: " + (banned ? "&cAktif &8(" + data.getString(banPath + ".reason") + "&8)" : "&aYok")));
                sender.sendMessage(color("  &7IP Ban: " + (ipBanned ? "&cAktif &8(" + data.getString("ipbans." + sanitizeIp(ip) + ".reason") + "&8)" : "&aYok")));
                return true;
            }
            case "checkmute": {
                if (args.length < 1) {
                    sender.sendMessage(PREFIX + color("&eKullanım: &f/checkmute <oyuncu|ip>"));
                    return true;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
                String mutePath = "mutes." + target.getUniqueId();
                boolean muted = !isExpired(mutePath);

                String ip = args[0].contains(".") ? args[0] : getPlayerIp(args[0]);
                boolean ipMuted = ip != null && !isExpired("ipmutes." + sanitizeIp(ip));

                sender.sendMessage(PREFIX + color("&e" + args[0] + " &7Mute Durumu:"));
                sender.sendMessage(color("  &7Hesap Mute: " + (muted ? "&cAktif &8(" + data.getString(mutePath + ".reason") + "&8)" : "&aYok")));
                sender.sendMessage(color("  &7IP Mute: " + (ipMuted ? "&cAktif &8(" + data.getString("ipmutes." + sanitizeIp(ip) + ".reason") + "&8)" : "&aYok")));
                return true;
            }
        }
        return true;
    }
}
