package de.clans;

import de.clans.Clan.Role;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class ClanPlugin extends JavaPlugin implements Listener, TabExecutor {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]+");
    private static final Pattern TAG = Pattern.compile("[A-Za-z0-9]{2,5}");

    private static final List<String> SUBS = Arrays.asList(
            "help", "create", "disband", "invite", "invites", "accept", "deny", "leave", "kick", "promote",
            "demote", "transfer", "sethome", "home", "delhome", "settings", "info", "list", "members", "chat",
            "rename", "tag", "description", "motd", "join", "top");

    private final Map<String, Clan> clans = new LinkedHashMap<>();
    private final Map<UUID, Clan> byPlayer = new HashMap<>();
    /** Spieler -> (Clan-Schlüssel -> Ablaufzeit) */
    private final Map<UUID, Map<String, Long>> invites = new HashMap<>();
    private final Set<UUID> chatToggle = new HashSet<>();
    private final Map<UUID, BukkitTask> warmups = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, String> pendingTransfer = new HashMap<>();
    private File dataFile;

    // ------------------------------------------------------------------
    // Start / Stop
    // ------------------------------------------------------------------

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "clans.yml");
        load();
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("clan") != null) {
            getCommand("clan").setExecutor(this);
            getCommand("clan").setTabCompleter(this);
        }
        if (getCommand("cc") != null) {
            getCommand("cc").setExecutor(this);
            getCommand("cc").setTabCompleter(this);
        }
        getLogger().info(clans.size() + " Clans geladen.");
    }

    @Override
    public void onDisable() {
        save();
    }

    // ------------------------------------------------------------------
    // Speichern / Laden
    // ------------------------------------------------------------------

    private void load() {
        clans.clear();
        byPlayer.clear();
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection root = y.getConfigurationSection("clans");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) continue;
            try {
                UUID owner = UUID.fromString(s.getString("owner", ""));
                Clan c = new Clan(s.getString("name", key), s.getString("tag", "CLAN"), owner);
                c.description = s.getString("description", "");
                c.motd = s.getString("motd", "");
                c.open = s.getBoolean("open", false);
                c.friendlyFire = s.getBoolean("friendly-fire", false);
                c.kills = s.getInt("kills", 0);
                c.created = s.getLong("created", System.currentTimeMillis());
                ConfigurationSection h = s.getConfigurationSection("home");
                if (h != null) {
                    World w = Bukkit.getWorld(h.getString("world", ""));
                    if (w != null) {
                        c.home = new Location(w, h.getDouble("x"), h.getDouble("y"), h.getDouble("z"),
                                (float) h.getDouble("yaw"), (float) h.getDouble("pitch"));
                    }
                }
                c.members.clear();
                ConfigurationSection m = s.getConfigurationSection("members");
                if (m != null) {
                    for (String u : m.getKeys(false)) {
                        try {
                            c.members.put(UUID.fromString(u), Role.valueOf(m.getString(u, "MEMBER")));
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                }
                if (!c.members.containsKey(owner)) c.members.put(owner, Role.OWNER);
                clans.put(c.key(), c);
                for (UUID u : c.members.keySet()) byPlayer.put(u, c);
            } catch (Exception ex) {
                getLogger().warning("Clan '" + key + "' konnte nicht geladen werden: " + ex);
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Clan c : clans.values()) {
            String p = "clans." + c.key() + ".";
            y.set(p + "name", c.name);
            y.set(p + "tag", c.tag);
            y.set(p + "owner", c.owner.toString());
            y.set(p + "description", c.description);
            y.set(p + "motd", c.motd);
            y.set(p + "open", c.open);
            y.set(p + "friendly-fire", c.friendlyFire);
            y.set(p + "kills", c.kills);
            y.set(p + "created", c.created);
            if (c.home != null && c.home.getWorld() != null) {
                y.set(p + "home.world", c.home.getWorld().getName());
                y.set(p + "home.x", c.home.getX());
                y.set(p + "home.y", c.home.getY());
                y.set(p + "home.z", c.home.getZ());
                y.set(p + "home.yaw", c.home.getYaw());
                y.set(p + "home.pitch", c.home.getPitch());
            }
            for (Map.Entry<UUID, Role> e : c.members.entrySet()) {
                y.set(p + "members." + e.getKey(), e.getValue().name());
            }
        }
        try {
            getDataFolder().mkdirs();
            y.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("clans.yml konnte nicht gespeichert werden: " + ex);
        }
    }

    // ------------------------------------------------------------------
    // Hilfen
    // ------------------------------------------------------------------

    private static String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    private String prefix() {
        return color(getConfig().getString("prefix", "&8[&6Clan&8] &7"));
    }

    private void msg(CommandSender to, String text) {
        to.sendMessage(prefix() + color(text));
    }

    private void err(CommandSender to, String text) {
        to.sendMessage(prefix() + ChatColor.RED + color(text));
    }

    private void tell(Clan c, String text) {
        for (UUID u : c.members.keySet()) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) msg(p, text);
        }
    }

    private String nameOf(UUID u) {
        OfflinePlayer op = Bukkit.getOfflinePlayer(u);
        return op.getName() == null ? u.toString().substring(0, 8) : op.getName();
    }

    private UUID findMember(Clan c, String name) {
        for (UUID u : c.members.keySet()) {
            if (nameOf(u).equalsIgnoreCase(name)) return u;
        }
        return null;
    }

    private Clan clanByName(String name) {
        return clans.get(name.toLowerCase(Locale.ROOT));
    }

    private boolean tagTaken(String tag, Clan except) {
        for (Clan c : clans.values()) {
            if (c != except && c.tag.equalsIgnoreCase(tag)) return true;
        }
        return false;
    }

    private String validName(String n) {
        int min = getConfig().getInt("name-min", 3);
        int max = getConfig().getInt("name-max", 16);
        if (n.length() < min || n.length() > max) return "Der Name muss " + min + "-" + max + " Zeichen lang sein.";
        if (!NAME.matcher(n).matches()) return "Erlaubt sind nur Buchstaben, Zahlen und _.";
        return null;
    }

    private void removeClan(Clan c) {
        clans.remove(c.key());
        for (UUID u : new ArrayList<>(c.members.keySet())) {
            byPlayer.remove(u);
            chatToggle.remove(u);
        }
    }

    // ------------------------------------------------------------------
    // Befehle
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (cmd.getName().equalsIgnoreCase("cc")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Nur für Spieler.");
                return true;
            }
            chat(p, args);
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);

        if (sub.equals("forcedisband")) {
            if (!sender.hasPermission("clan.admin")) {
                err(sender, "Dafür fehlt dir die Berechtigung.");
                return true;
            }
            if (rest.length < 1) {
                err(sender, "/clan forcedisband <Clan>");
                return true;
            }
            Clan c = clanByName(rest[0]);
            if (c == null) {
                err(sender, "Diesen Clan gibt es nicht.");
                return true;
            }
            tell(c, "&cDein Clan wurde von einem Admin aufgelöst.");
            removeClan(c);
            save();
            msg(sender, "Clan &e" + c.name + " &7wurde gelöscht.");
            return true;
        }
        if (sub.equals("info") && !(sender instanceof Player) && rest.length == 1) {
            Clan c = clanByName(rest[0]);
            if (c == null) err(sender, "Diesen Clan gibt es nicht.");
            else info(sender, c);
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Nur für Spieler.");
            return true;
        }

        switch (sub) {
            case "create" -> create(p, rest);
            case "disband" -> disband(p, rest);
            case "invite" -> invite(p, rest);
            case "invites" -> listInvites(p);
            case "accept" -> accept(p, rest);
            case "deny" -> deny(p, rest);
            case "leave" -> leave(p);
            case "kick" -> kick(p, rest);
            case "promote" -> promote(p, rest, true);
            case "demote" -> promote(p, rest, false);
            case "transfer" -> transfer(p, rest);
            case "sethome" -> setHome(p);
            case "home" -> home(p);
            case "delhome" -> delHome(p);
            case "settings" -> settings(p);
            case "info" -> {
                Clan c = rest.length > 0 ? clanByName(rest[0]) : byPlayer.get(p.getUniqueId());
                if (c == null) err(p, rest.length > 0 ? "Diesen Clan gibt es nicht." : "Du bist in keinem Clan.");
                else info(p, c);
            }
            case "list" -> list(p);
            case "members" -> members(p, rest);
            case "chat" -> chat(p, rest);
            case "rename" -> rename(p, rest);
            case "tag" -> tag(p, rest);
            case "description", "desc" -> description(p, rest);
            case "motd" -> motd(p, rest);
            case "join" -> join(p, rest);
            case "top" -> top(p);
            default -> err(p, "Unbekannter Befehl. Mit &e/clan help &cbekommst du alle Befehle.");
        }
        return true;
    }

    private void help(CommandSender s) {
        s.sendMessage(color("&8&m          &r &6&lClan-Befehle &8&m          "));
        String[][] h = {
                {"create <Name> [Tag]", "Clan gründen"},
                {"disband", "Clan auflösen (Leader)"},
                {"invite <Spieler>", "Spieler einladen"},
                {"invites", "Offene Einladungen"},
                {"accept [Clan]", "Einladung annehmen"},
                {"deny [Clan]", "Einladung ablehnen"},
                {"join <Clan>", "Offenem Clan beitreten"},
                {"leave", "Clan verlassen"},
                {"kick <Spieler>", "Mitglied rauswerfen"},
                {"promote / demote <Spieler>", "Co-Leader ernennen/entfernen"},
                {"transfer <Spieler>", "Leader übergeben"},
                {"sethome / home / delhome", "Clan-Home"},
                {"settings", "Einstellungen (Menü)"},
                {"info [Clan]", "Clan-Infos"},
                {"members [Clan]", "Mitgliederliste"},
                {"list", "Alle Clans"},
                {"top", "Beste Clans (Kills)"},
                {"chat [Nachricht]", "Clan-Chat (auch /cc)"},
                {"rename <Name>", "Clan umbenennen"},
                {"tag <Tag>", "Kürzel ändern"},
                {"description <Text>", "Beschreibung setzen"},
                {"motd <Text>", "Nachricht beim Joinen"},
        };
        for (String[] e : h) s.sendMessage(color("&e/clan " + e[0] + " &8- &7" + e[1]));
    }

    private void create(Player p, String[] a) {
        if (byPlayer.containsKey(p.getUniqueId())) {
            err(p, "Du bist schon in einem Clan.");
            return;
        }
        if (a.length < 1) {
            err(p, "/clan create <Name> [Tag]");
            return;
        }
        String bad = validName(a[0]);
        if (bad != null) {
            err(p, bad);
            return;
        }
        if (clanByName(a[0]) != null) {
            err(p, "Diesen Namen gibt es schon.");
            return;
        }
        String tag = a.length > 1 ? a[1] : a[0].substring(0, Math.min(4, a[0].length()));
        if (!TAG.matcher(tag).matches()) {
            err(p, "Das Kürzel braucht 2-5 Buchstaben/Zahlen.");
            return;
        }
        if (tagTaken(tag, null)) {
            err(p, "Dieses Kürzel ist schon vergeben.");
            return;
        }
        Clan c = new Clan(a[0], tag.toUpperCase(Locale.ROOT), p.getUniqueId());
        clans.put(c.key(), c);
        byPlayer.put(p.getUniqueId(), c);
        save();
        Bukkit.broadcastMessage(prefix() + color("&e" + p.getName() + " &7hat den Clan &6" + c.name + " &8[&e" + c.tag + "&8] &7gegründet!"));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
    }

    private void disband(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (!c.owner.equals(p.getUniqueId())) {
            err(p, "Nur der Leader kann den Clan auflösen.");
            return;
        }
        if (a.length < 1 || !a[0].equalsIgnoreCase("confirm")) {
            err(p, "Wirklich auflösen? Gib &e/clan disband confirm &cein.");
            return;
        }
        tell(c, "&cDer Clan wurde vom Leader aufgelöst.");
        removeClan(c);
        save();
        Bukkit.broadcastMessage(prefix() + color("&7Der Clan &e" + c.name + " &7wurde aufgelöst."));
    }

    private void invite(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (!c.isLead(p.getUniqueId())) {
            err(p, "Nur Leader und Co-Leader dürfen einladen.");
            return;
        }
        if (a.length < 1) {
            err(p, "/clan invite <Spieler>");
            return;
        }
        Player t = Bukkit.getPlayerExact(a[0]);
        if (t == null) {
            err(p, "Dieser Spieler ist nicht online.");
            return;
        }
        if (byPlayer.containsKey(t.getUniqueId())) {
            err(p, t.getName() + " ist schon in einem Clan.");
            return;
        }
        if (c.members.size() >= getConfig().getInt("max-members", 20)) {
            err(p, "Dein Clan ist voll.");
            return;
        }
        long secs = getConfig().getLong("invite-expire-seconds", 60);
        invites.computeIfAbsent(t.getUniqueId(), k -> new HashMap<>()).put(c.key(), System.currentTimeMillis() + secs * 1000L);
        msg(p, "Du hast &e" + t.getName() + " &7eingeladen.");
        TextComponent line = new TextComponent(prefix() + color("&7Einladung vom Clan &6" + c.name + "&7! "));
        TextComponent yes = new TextComponent(color("&a&l[ANNEHMEN]"));
        yes.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/clan accept " + c.name));
        yes.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text("Klicken zum Beitreten")));
        TextComponent no = new TextComponent(color(" &c&l[ABLEHNEN]"));
        no.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/clan deny " + c.name));
        no.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text("Klicken zum Ablehnen")));
        line.addExtra(yes);
        line.addExtra(no);
        t.spigot().sendMessage(line);
        t.playSound(t.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
    }

    /** Gültige Einladungen eines Spielers (abgelaufene werden entfernt). */
    private List<Clan> validInvites(UUID u) {
        Map<String, Long> m = invites.get(u);
        List<Clan> out = new ArrayList<>();
        if (m == null) return out;
        long now = System.currentTimeMillis();
        m.entrySet().removeIf(e -> e.getValue() < now || clans.get(e.getKey()) == null);
        for (String k : m.keySet()) out.add(clans.get(k));
        return out;
    }

    private void listInvites(Player p) {
        List<Clan> l = validInvites(p.getUniqueId());
        if (l.isEmpty()) {
            msg(p, "Du hast keine offenen Einladungen.");
            return;
        }
        msg(p, "&6Offene Einladungen:");
        for (Clan c : l) p.sendMessage(color("&8 - &e" + c.name + " &8[&7" + c.tag + "&8] &7(/clan accept " + c.name + ")"));
    }

    private Clan pickInvite(Player p, String[] a) {
        List<Clan> l = validInvites(p.getUniqueId());
        if (l.isEmpty()) {
            err(p, "Du hast keine offenen Einladungen.");
            return null;
        }
        if (a.length > 0) {
            for (Clan c : l) if (c.name.equalsIgnoreCase(a[0])) return c;
            err(p, "Von diesem Clan hast du keine Einladung.");
            return null;
        }
        if (l.size() == 1) return l.get(0);
        err(p, "Du hast mehrere Einladungen. Nutze &e/clan accept <Clan>&c.");
        return null;
    }

    private void accept(Player p, String[] a) {
        if (byPlayer.containsKey(p.getUniqueId())) {
            err(p, "Du bist schon in einem Clan.");
            return;
        }
        Clan c = pickInvite(p, a);
        if (c == null) return;
        joinClan(p, c);
    }

    private void joinClan(Player p, Clan c) {
        if (c.members.size() >= getConfig().getInt("max-members", 20)) {
            err(p, "Dieser Clan ist voll.");
            return;
        }
        c.members.put(p.getUniqueId(), Role.MEMBER);
        byPlayer.put(p.getUniqueId(), c);
        invites.remove(p.getUniqueId());
        save();
        tell(c, "&a" + p.getName() + " &7ist dem Clan beigetreten!");
        if (!c.motd.isEmpty()) msg(p, "&6MOTD: &f" + c.motd);
    }

    private void deny(Player p, String[] a) {
        Clan c = pickInvite(p, a);
        if (c == null) return;
        Map<String, Long> m = invites.get(p.getUniqueId());
        if (m != null) m.remove(c.key());
        msg(p, "Einladung von &e" + c.name + " &7abgelehnt.");
        Player inviter = Bukkit.getPlayer(c.owner);
        if (inviter != null) msg(inviter, "&e" + p.getName() + " &7hat die Einladung abgelehnt.");
    }

    private void join(Player p, String[] a) {
        if (byPlayer.containsKey(p.getUniqueId())) {
            err(p, "Du bist schon in einem Clan.");
            return;
        }
        if (a.length < 1) {
            err(p, "/clan join <Clan>");
            return;
        }
        Clan c = clanByName(a[0]);
        if (c == null) {
            err(p, "Diesen Clan gibt es nicht.");
            return;
        }
        if (!c.open) {
            err(p, "Dieser Clan ist nur mit Einladung beitretbar.");
            return;
        }
        joinClan(p, c);
    }

    private void leave(Player p) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (c.owner.equals(p.getUniqueId())) {
            err(p, "Der Leader kann nicht gehen. Nutze &e/clan transfer &coder &e/clan disband&c.");
            return;
        }
        c.members.remove(p.getUniqueId());
        byPlayer.remove(p.getUniqueId());
        chatToggle.remove(p.getUniqueId());
        save();
        msg(p, "Du hast den Clan &e" + c.name + " &7verlassen.");
        tell(c, "&c" + p.getName() + " &7hat den Clan verlassen.");
    }

    private void kick(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (!c.isLead(p.getUniqueId())) {
            err(p, "Nur Leader und Co-Leader dürfen kicken.");
            return;
        }
        if (a.length < 1) {
            err(p, "/clan kick <Spieler>");
            return;
        }
        UUID t = findMember(c, a[0]);
        if (t == null) {
            err(p, "Dieser Spieler ist nicht in deinem Clan.");
            return;
        }
        Role tr = c.members.get(t);
        Role mr = c.members.get(p.getUniqueId());
        if (t.equals(p.getUniqueId())) {
            err(p, "Dich selbst kannst du nicht kicken. Nutze /clan leave.");
            return;
        }
        if (tr == Role.OWNER || (tr == Role.ADMIN && mr != Role.OWNER)) {
            err(p, "Du darfst diesen Spieler nicht kicken.");
            return;
        }
        c.members.remove(t);
        byPlayer.remove(t);
        chatToggle.remove(t);
        save();
        tell(c, "&c" + nameOf(t) + " &7wurde von &e" + p.getName() + " &7gekickt.");
        Player tp = Bukkit.getPlayer(t);
        if (tp != null) msg(tp, "&cDu wurdest aus dem Clan &e" + c.name + " &cgeworfen.");
    }

    private void promote(Player p, String[] a, boolean up) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (!c.owner.equals(p.getUniqueId())) {
            err(p, "Nur der Leader kann Ränge ändern.");
            return;
        }
        if (a.length < 1) {
            err(p, up ? "/clan promote <Spieler>" : "/clan demote <Spieler>");
            return;
        }
        UUID t = findMember(c, a[0]);
        if (t == null) {
            err(p, "Dieser Spieler ist nicht in deinem Clan.");
            return;
        }
        Role r = c.members.get(t);
        if (up) {
            if (r != Role.MEMBER) {
                err(p, "Dieser Spieler ist schon Co-Leader oder Leader.");
                return;
            }
            c.members.put(t, Role.ADMIN);
            tell(c, "&e" + nameOf(t) + " &7ist jetzt &6Co-Leader&7.");
        } else {
            if (r != Role.ADMIN) {
                err(p, "Dieser Spieler ist kein Co-Leader.");
                return;
            }
            c.members.put(t, Role.MEMBER);
            tell(c, "&e" + nameOf(t) + " &7ist wieder normales Mitglied.");
        }
        save();
    }

    private void transfer(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (!c.owner.equals(p.getUniqueId())) {
            err(p, "Nur der Leader kann den Clan übergeben.");
            return;
        }
        if (a.length < 1) {
            err(p, "/clan transfer <Spieler>");
            return;
        }
        UUID t = findMember(c, a[0]);
        if (t == null || t.equals(p.getUniqueId())) {
            err(p, "Wähle ein anderes Clan-Mitglied.");
            return;
        }
        String want = nameOf(t);
        if (a.length < 2 || !a[1].equalsIgnoreCase("confirm")) {
            pendingTransfer.put(p.getUniqueId(), want);
            err(p, "Wirklich an &e" + want + " &cübergeben? Gib &e/clan transfer " + want + " confirm &cein.");
            return;
        }
        c.owner = t;
        c.members.put(t, Role.OWNER);
        c.members.put(p.getUniqueId(), Role.ADMIN);
        pendingTransfer.remove(p.getUniqueId());
        save();
        tell(c, "&e" + want + " &7ist jetzt der neue &6Leader &7von &e" + c.name + "&7!");
    }

    private void setHome(Player p) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (!c.isLead(p.getUniqueId())) {
            err(p, "Nur Leader und Co-Leader dürfen das Home setzen.");
            return;
        }
        c.home = p.getLocation().clone();
        save();
        tell(c, "&e" + p.getName() + " &7hat das Clan-Home gesetzt.");
    }

    private void delHome(Player p) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (!c.isLead(p.getUniqueId())) {
            err(p, "Nur Leader und Co-Leader dürfen das Home löschen.");
            return;
        }
        if (c.home == null) {
            err(p, "Es ist kein Home gesetzt.");
            return;
        }
        c.home = null;
        save();
        msg(p, "Clan-Home gelöscht.");
    }

    private void home(Player p) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (c.home == null || c.home.getWorld() == null) {
            err(p, "Dein Clan hat noch kein Home. Ein Leader setzt es mit &e/clan sethome&c.");
            return;
        }
        UUID id = p.getUniqueId();
        long cd = getConfig().getLong("home-cooldown-seconds", 30) * 1000L;
        Long last = cooldowns.get(id);
        if (last != null && System.currentTimeMillis() - last < cd && !p.hasPermission("clan.admin")) {
            long left = (cd - (System.currentTimeMillis() - last)) / 1000L + 1;
            err(p, "Bitte warte noch &e" + left + "s&c.");
            return;
        }
        BukkitTask old = warmups.remove(id);
        if (old != null) old.cancel();
        int warm = getConfig().getInt("home-warmup-seconds", 3);
        if (warm <= 0) {
            doTeleport(p, c);
            return;
        }
        msg(p, "Teleport in &e" + warm + " Sekunden&7. Nicht bewegen!");
        warmups.put(id, Bukkit.getScheduler().runTaskLater(this, () -> {
            warmups.remove(id);
            Clan now = byPlayer.get(id);
            if (p.isOnline() && now != null) doTeleport(p, now);
        }, warm * 20L));
    }

    private void doTeleport(Player p, Clan c) {
        if (c.home == null || c.home.getWorld() == null) return;
        p.teleport(c.home);
        cooldowns.put(p.getUniqueId(), System.currentTimeMillis());
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
        msg(p, "Willkommen am Clan-Home!");
    }

    private void info(CommandSender s, Clan c) {
        int online = 0;
        for (UUID u : c.members.keySet()) if (Bukkit.getPlayer(u) != null) online++;
        s.sendMessage(color("&8&m        &r &6&l" + c.name + " &8[&e" + c.tag + "&8] &8&m        "));
        s.sendMessage(color("&7Leader: &f" + nameOf(c.owner)));
        s.sendMessage(color("&7Mitglieder: &f" + c.members.size() + "&7/" + getConfig().getInt("max-members", 20)
                + " &8(&a" + online + " online&8)"));
        s.sendMessage(color("&7Kills: &f" + c.kills));
        s.sendMessage(color("&7Beitritt: " + (c.open ? "&aoffen" : "&cnur mit Einladung")
                + " &8| &7Friendly Fire: " + (c.friendlyFire ? "&can" : "&aaus")));
        s.sendMessage(color("&7Home: " + (c.home == null ? "&cnicht gesetzt" : "&agesetzt")));
        if (!c.description.isEmpty()) s.sendMessage(color("&7Beschreibung: &f" + c.description));
    }

    private void list(Player p) {
        if (clans.isEmpty()) {
            msg(p, "Es gibt noch keine Clans.");
            return;
        }
        List<Clan> l = new ArrayList<>(clans.values());
        l.sort((x, y) -> Integer.compare(y.members.size(), x.members.size()));
        msg(p, "&6Clans (&e" + l.size() + "&6):");
        int i = 0;
        for (Clan c : l) {
            if (i++ >= 20) break;
            p.sendMessage(color("&8 - &e" + c.name + " &8[&7" + c.tag + "&8] &7" + c.members.size() + " Mitglieder"
                    + (c.open ? " &a(offen)" : "")));
        }
    }

    private void members(Player p, String[] a) {
        Clan c = a.length > 0 ? clanByName(a[0]) : byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, a.length > 0 ? "Diesen Clan gibt es nicht." : "Du bist in keinem Clan.");
            return;
        }
        msg(p, "&6Mitglieder von &e" + c.name + "&6:");
        List<Map.Entry<UUID, Role>> l = new ArrayList<>(c.members.entrySet());
        l.sort((x, y) -> x.getValue().compareTo(y.getValue()));
        for (Map.Entry<UUID, Role> e : l) {
            boolean on = Bukkit.getPlayer(e.getKey()) != null;
            p.sendMessage(color((on ? "&a● " : "&7● ") + "&f" + nameOf(e.getKey()) + " &8- &7" + e.getValue().label));
        }
    }

    private void chat(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (a.length == 0) {
            if (chatToggle.remove(p.getUniqueId())) msg(p, "Clan-Chat &causgeschaltet&7. Du schreibst wieder öffentlich.");
            else {
                chatToggle.add(p.getUniqueId());
                msg(p, "Clan-Chat &aeingeschaltet&7. Alles, was du schreibst, sehen nur Clan-Mitglieder.");
            }
            return;
        }
        sendClanChat(p, c, String.join(" ", a));
    }

    private void sendClanChat(Player p, Clan c, String text) {
        String line = color("&8[&6Clan&8] &e" + p.getName() + " &8» &f") + text;
        for (UUID u : c.members.keySet()) {
            Player m = Bukkit.getPlayer(u);
            if (m != null) m.sendMessage(line);
        }
        getLogger().info("[ClanChat " + c.name + "] " + p.getName() + ": " + text);
    }

    private void rename(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null || !c.owner.equals(p.getUniqueId())) {
            err(p, "Nur der Leader kann den Clan umbenennen.");
            return;
        }
        if (a.length < 1) {
            err(p, "/clan rename <Name>");
            return;
        }
        String bad = validName(a[0]);
        if (bad != null) {
            err(p, bad);
            return;
        }
        Clan other = clanByName(a[0]);
        if (other != null && other != c) {
            err(p, "Diesen Namen gibt es schon.");
            return;
        }
        clans.remove(c.key());
        c.name = a[0];
        clans.put(c.key(), c);
        save();
        tell(c, "Der Clan heißt jetzt &6" + c.name + "&7.");
    }

    private void tag(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null || !c.owner.equals(p.getUniqueId())) {
            err(p, "Nur der Leader kann das Kürzel ändern.");
            return;
        }
        if (a.length < 1 || !TAG.matcher(a[0]).matches()) {
            err(p, "/clan tag <2-5 Buchstaben/Zahlen>");
            return;
        }
        if (tagTaken(a[0], c)) {
            err(p, "Dieses Kürzel ist schon vergeben.");
            return;
        }
        c.tag = a[0].toUpperCase(Locale.ROOT);
        save();
        tell(c, "Das Kürzel ist jetzt &e" + c.tag + "&7.");
    }

    private void description(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null || !c.isLead(p.getUniqueId())) {
            err(p, "Nur Leader und Co-Leader dürfen die Beschreibung ändern.");
            return;
        }
        String text = String.join(" ", a);
        if (text.length() > 80) {
            err(p, "Maximal 80 Zeichen.");
            return;
        }
        c.description = text;
        save();
        msg(p, text.isEmpty() ? "Beschreibung entfernt." : "Beschreibung gesetzt.");
    }

    private void motd(Player p, String[] a) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null || !c.isLead(p.getUniqueId())) {
            err(p, "Nur Leader und Co-Leader dürfen die MOTD ändern.");
            return;
        }
        String text = String.join(" ", a);
        if (text.length() > 100) {
            err(p, "Maximal 100 Zeichen.");
            return;
        }
        c.motd = text;
        save();
        msg(p, text.isEmpty() ? "MOTD entfernt." : "MOTD gesetzt.");
    }

    private void top(Player p) {
        if (clans.isEmpty()) {
            msg(p, "Es gibt noch keine Clans.");
            return;
        }
        List<Clan> l = new ArrayList<>(clans.values());
        l.sort((x, y) -> Integer.compare(y.kills, x.kills));
        msg(p, "&6Top-Clans nach Kills:");
        int i = 1;
        for (Clan c : l) {
            if (i > 10) break;
            p.sendMessage(color("&e" + i + ". &f" + c.name + " &8[&7" + c.tag + "&8] &7- &c" + c.kills + " Kills"));
            i++;
        }
    }

    // ------------------------------------------------------------------
    // Einstellungen (Menü)
    // ------------------------------------------------------------------

    private static final class SettingsHolder implements InventoryHolder {
        private Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private ItemStack item(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.setDisplayName(color(name));
        List<String> l = new ArrayList<>();
        for (String s : lore) l.add(color(s));
        meta.setLore(l);
        it.setItemMeta(meta);
        return it;
    }

    private void settings(Player p) {
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            err(p, "Du bist in keinem Clan.");
            return;
        }
        if (!c.isLead(p.getUniqueId())) {
            err(p, "Nur Leader und Co-Leader dürfen die Einstellungen ändern.");
            return;
        }
        render(p, c);
    }

    private void render(Player p, Clan c) {
        SettingsHolder h = new SettingsHolder();
        Inventory inv = Bukkit.createInventory(h, 27, color("&6Clan &8» &0" + c.name));
        h.inv = inv;
        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 27; i++) inv.setItem(i, pane);
        inv.setItem(10, item(c.open ? Material.LIME_DYE : Material.GRAY_DYE, "&eBeitritt: " + (c.open ? "&aoffen" : "&cnur Einladung"),
                "&7Offen: jeder kann mit", "&7/clan join beitreten.", "", "&eKlicken zum Wechseln"));
        inv.setItem(12, item(c.friendlyFire ? Material.IRON_SWORD : Material.SHIELD, "&eFriendly Fire: " + (c.friendlyFire ? "&can" : "&aaus"),
                "&7An: Clan-Mitglieder können", "&7sich gegenseitig schlagen.", "", "&eKlicken zum Wechseln"));
        inv.setItem(14, item(Material.RED_BED, "&eClan-Home setzen", "&7Setzt das Home auf deine", "&7aktuelle Position.", "", "&eKlicken zum Setzen"));
        inv.setItem(16, item(Material.BARRIER, "&cClan-Home löschen", c.home == null ? "&7Kein Home gesetzt." : "&7Entfernt das aktuelle Home.", "", "&eKlicken zum Löschen"));
        inv.setItem(22, item(Material.OAK_DOOR, "&7Schließen"));
        p.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof SettingsHolder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getInventory()) return;
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null || !c.isLead(p.getUniqueId())) {
            p.closeInventory();
            return;
        }
        int slot = e.getRawSlot();
        switch (slot) {
            case 10 -> {
                c.open = !c.open;
                save();
                render(p, c);
            }
            case 12 -> {
                c.friendlyFire = !c.friendlyFire;
                save();
                render(p, c);
                tell(c, "Friendly Fire ist jetzt " + (c.friendlyFire ? "&can" : "&aaus") + "&7.");
            }
            case 14 -> {
                c.home = p.getLocation().clone();
                save();
                render(p, c);
                tell(c, "&e" + p.getName() + " &7hat das Clan-Home gesetzt.");
            }
            case 16 -> {
                c.home = null;
                save();
                render(p, c);
            }
            case 22 -> p.closeInventory();
            default -> {
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof SettingsHolder) e.setCancelled(true);
    }

    // ------------------------------------------------------------------
    // Ereignisse
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = null;
        if (e.getDamager() instanceof Player a) attacker = a;
        else if (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player a) attacker = a;
        if (attacker == null || attacker.equals(victim)) return;
        Clan ca = byPlayer.get(attacker.getUniqueId());
        Clan cv = byPlayer.get(victim.getUniqueId());
        if (ca != null && ca == cv && !ca.friendlyFire) {
            e.setCancelled(true);
            attacker.sendMessage(prefix() + ChatColor.RED + "Du darfst Clan-Mitglieder nicht schlagen. " + ChatColor.GRAY
                    + "(Friendly Fire ist aus)");
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer == null) return;
        Clan ck = byPlayer.get(killer.getUniqueId());
        Clan cv = byPlayer.get(e.getEntity().getUniqueId());
        if (ck != null && ck != cv) {
            ck.kills++;
            save();
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        if (warmups.isEmpty() || e.getTo() == null) return;
        if (e.getFrom().getBlockX() == e.getTo().getBlockX() && e.getFrom().getBlockY() == e.getTo().getBlockY()
                && e.getFrom().getBlockZ() == e.getTo().getBlockZ()) return;
        BukkitTask t = warmups.remove(e.getPlayer().getUniqueId());
        if (t != null) {
            t.cancel();
            err(e.getPlayer(), "Teleport abgebrochen, du hast dich bewegt.");
        }
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        if (!chatToggle.contains(p.getUniqueId())) return;
        Clan c = byPlayer.get(p.getUniqueId());
        if (c == null) {
            chatToggle.remove(p.getUniqueId());
            return;
        }
        e.setCancelled(true);
        final String text = e.getMessage();
        Bukkit.getScheduler().runTask(this, () -> sendClanChat(p, c, text));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Clan c = byPlayer.get(e.getPlayer().getUniqueId());
        if (c == null) return;
        if (!c.motd.isEmpty()) msg(e.getPlayer(), "&6Clan-MOTD: &f" + c.motd);
        for (UUID u : c.members.keySet()) {
            Player m = Bukkit.getPlayer(u);
            if (m != null && !m.equals(e.getPlayer())) msg(m, "&a" + e.getPlayer().getName() + " &7ist online.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        BukkitTask t = warmups.remove(id);
        if (t != null) t.cancel();
        Clan c = byPlayer.get(id);
        if (c == null) return;
        for (UUID u : c.members.keySet()) {
            Player m = Bukkit.getPlayer(u);
            if (m != null && !m.equals(e.getPlayer())) msg(m, "&c" + e.getPlayer().getName() + " &7ist offline.");
        }
    }

    // ------------------------------------------------------------------
    // Tab-Completion
    // ------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (cmd.getName().equalsIgnoreCase("cc")) return Collections.emptyList();
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(SUBS);
            if (sender.hasPermission("clan.admin")) subs.add("forcedisband");
            return filter(subs, args[0]);
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            Clan mine = sender instanceof Player p ? byPlayer.get(p.getUniqueId()) : null;
            switch (sub) {
                case "invite" -> {
                    List<String> names = new ArrayList<>();
                    for (Player o : Bukkit.getOnlinePlayers()) {
                        if (!byPlayer.containsKey(o.getUniqueId())) names.add(o.getName());
                    }
                    return filter(names, args[1]);
                }
                case "kick", "promote", "demote", "transfer" -> {
                    List<String> names = new ArrayList<>();
                    if (mine != null) for (UUID u : mine.members.keySet()) names.add(nameOf(u));
                    return filter(names, args[1]);
                }
                case "info", "members", "join", "forcedisband" -> {
                    return filter(clanNames(), args[1]);
                }
                case "accept", "deny" -> {
                    List<String> names = new ArrayList<>();
                    if (sender instanceof Player p) for (Clan c : validInvites(p.getUniqueId())) names.add(c.name);
                    return filter(names, args[1]);
                }
                case "disband" -> {
                    return filter(Collections.singletonList("confirm"), args[1]);
                }
                default -> {
                    return Collections.emptyList();
                }
            }
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("transfer")) return filter(Collections.singletonList("confirm"), args[2]);
        return Collections.emptyList();
    }

    private List<String> clanNames() {
        List<String> l = new ArrayList<>();
        for (Clan c : clans.values()) l.add(c.name);
        return l;
    }

    private static List<String> filter(List<String> in, String start) {
        String s = start.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String x : in) if (x.toLowerCase(Locale.ROOT).startsWith(s)) out.add(x);
        return out;
    }
}
