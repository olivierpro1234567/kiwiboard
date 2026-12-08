package pl.kiwihub.board;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class KiwiBoard extends JavaPlugin implements Listener {

    private final Map<UUID, Scoreboard> boards = new HashMap<>();

    private Object economy;          // Vault Economy (przez refleksję)
    private Method ecoGetBalance;
    private Method papiSet;          // PlaceholderAPI (przez refleksję)

    private String title;
    private List<String> lines;
    private String clanPlaceholder;
    private String clanNone;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        hookVault();
        hookPapi();

        Bukkit.getPluginManager().registerEvents(this, this);

        for (Player p : Bukkit.getOnlinePlayers()) {
            createBoard(p);
        }

        int interval = Math.max(1, getConfig().getInt("update-interval", 20));
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                updateBoard(p);
            }
        }, interval, interval);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
        boards.clear();
    }

    private void loadSettings() {
        reloadConfig();
        title = color(getConfig().getString("title", "&a&lKIWI&f&lHUB&a&l.PL"));
        lines = getConfig().getStringList("lines");
        if (lines.size() > 15) lines = lines.subList(0, 15);
        clanPlaceholder = getConfig().getString("clan-placeholder", "");
        clanNone = color(getConfig().getString("clan-none", "Brak"));
    }

    private void hookVault() {
        try {
            Class<?> ecoClass = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(ecoClass);
            if (rsp != null) {
                economy = rsp.getProvider();
                ecoGetBalance = ecoClass.getMethod("getBalance", OfflinePlayer.class);
                getLogger().info("Połączono z Vault.");
            }
        } catch (Exception ignored) {
            getLogger().info("Vault nie znaleziony - Stan konta będzie wynosił 0.");
        }
    }

    private void hookPapi() {
        try {
            Class<?> papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
            papiSet = papi.getMethod("setPlaceholders", Player.class, String.class);
        } catch (Exception ignored) {
            papiSet = null;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        createBoard(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        boards.remove(e.getPlayer().getUniqueId());
    }

    private void createBoard(Player p) {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = board.registerNewObjective("kiwiboard", "dummy", title);
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);

        for (int i = 0; i < lines.size(); i++) {
            String entry = ChatColor.COLOR_CHAR + Integer.toHexString(i) + ChatColor.RESET;
            Team team = board.registerNewTeam("line" + i);
            team.addEntry(entry);
            obj.getScore(entry).setScore(lines.size() - i);
        }

        boards.put(p.getUniqueId(), board);
        p.setScoreboard(board);
        updateBoard(p);
    }

    private void updateBoard(Player p) {
        Scoreboard board = boards.get(p.getUniqueId());
        if (board == null) {
            createBoard(p);
            return;
        }
        // Gdy inny plugin podmieni scoreboard - przywróć nasz
        if (p.getScoreboard() != board) {
            p.setScoreboard(board);
        }

        for (int i = 0; i < lines.size(); i++) {
            Team team = board.getTeam("line" + i);
            if (team == null) continue;
            String text = color(replace(p, lines.get(i)));
            if (text.length() > 64) text = text.substring(0, 64);
            team.setPrefix(text);
        }
    }

    private String replace(Player p, String s) {
        long ticks = p.getStatistic(Statistic.PLAY_ONE_MINUTE);
        long totalMinutes = ticks / 20 / 60;
        long days = totalMinutes / 1440;
        long hours = (totalMinutes % 1440) / 60;
        long minutes = totalMinutes % 60;
        String playtime = days + "d " + hours + "h " + minutes + "m";

        return s.replace("{player}", p.getName())
                .replace("{clan}", getClan(p))
                .replace("{hearts}", String.valueOf((int) Math.round(p.getHealth())))
                .replace("{playtime}", playtime)
                .replace("{balance}", getBalance(p))
                .replace("{kills}", String.valueOf(p.getStatistic(Statistic.PLAYER_KILLS)))
                .replace("{deaths}", String.valueOf(p.getStatistic(Statistic.DEATHS)));
    }

    private String getClan(Player p) {
        if (papiSet == null || clanPlaceholder == null || clanPlaceholder.isEmpty()) {
            return clanNone;
        }
        try {
            String result = (String) papiSet.invoke(null, p, clanPlaceholder);
            if (result == null || result.isEmpty() || result.equals(clanPlaceholder)) {
                return clanNone;
            }
            return result;
        } catch (Exception e) {
            return clanNone;
        }
    }

    private String getBalance(Player p) {
        if (economy == null) return "0";
        try {
            double bal = (double) ecoGetBalance.invoke(economy, p);
            return String.valueOf((long) bal);
        } catch (Exception e) {
            return "0";
        }
    }

    private static String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("kiwiboard.admin")) {
                sender.sendMessage(ChatColor.RED + "Brak uprawnień.");
                return true;
            }
            loadSettings();
            boards.clear();
            for (Player p : Bukkit.getOnlinePlayers()) {
                createBoard(p);
            }
            sender.sendMessage(ChatColor.GREEN + "KiwiBoard przeładowany.");
            return true;
        }
        sender.sendMessage(ChatColor.YELLOW + "Użycie: /kiwiboard reload");
        return true;
    }
}
