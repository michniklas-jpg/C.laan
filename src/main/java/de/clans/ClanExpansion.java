package de.clans;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/** PlaceholderAPI: %clan_name%, %clan_tag%, %clan_prefix%, %clan_suffix%, %clan_role%, %clan_members%, %clan_kills%, %clan_wins% */
final class ClanExpansion extends PlaceholderExpansion {

    private final ClanPlugin plugin;

    ClanExpansion(ClanPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "clan";
    }

    @Override
    public @NotNull String getAuthor() {
        return "ClanPlugin";
    }

    @Override
    public @NotNull String getVersion() {
        return "1.1.0";
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) return "";
        Clan c = plugin.clanOf(player.getUniqueId());
        switch (params.toLowerCase()) {
            case "name":
                return c == null ? "Kein Clan" : c.name;
            case "tag":
                return c == null ? "" : c.tag;
            case "prefix":
                return c == null ? "" : ChatColor.DARK_GRAY + "[" + ChatColor.YELLOW + c.tag + ChatColor.DARK_GRAY + "] " + ChatColor.RESET;
            case "suffix":
                return c == null ? "" : " " + ChatColor.DARK_GRAY + "[" + ChatColor.YELLOW + c.tag + ChatColor.DARK_GRAY + "]";
            case "role":
                return c == null ? "" : c.members.get(player.getUniqueId()).label;
            case "members":
                return c == null ? "0" : String.valueOf(c.members.size());
            case "kills":
                return c == null ? "0" : String.valueOf(c.kills);
            case "wins":
                return c == null ? "0" : String.valueOf(c.wins);
            default:
                return null;
        }
    }
}
