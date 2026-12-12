package dev.minihub.quests.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;

/** Team membership (lobby picks, then the match line-up), mirrored into the vanilla scoreboard teams. */
final class EngineTeams {
    /** Player -> team, in join order. */
    private static final Map<UUID, TeamPreset> members = new LinkedHashMap<>();
    private static final Map<UUID, String> names = new LinkedHashMap<>();

    private EngineTeams() {}

    static TeamPreset of(UUID player) { return members.get(player); }

    static String name(UUID player) { return names.getOrDefault(player, player.toString().substring(0, 8)); }

    static List<UUID> members(TeamPreset preset) {
        var list = new ArrayList<UUID>();
        members.forEach((player, team) -> { if (team == preset) list.add(player); });
        return list;
    }

    static boolean any() { return !members.isEmpty(); }

    /** Removes everyone from our scoreboard teams (server start: picks are not kept across a restart). */
    static void reset(MinecraftServer server) {
        members.clear();
        names.clear();
        var board = server.getScoreboard();
        for (TeamPreset preset : TeamPreset.values()) {
            PlayerTeam team = ensure(server, preset);
            for (String entry : List.copyOf(team.getPlayers())) board.removePlayerFromTeam(entry, team);
        }
    }

    static PlayerTeam ensure(MinecraftServer server, TeamPreset preset) {
        var board = server.getScoreboard();
        PlayerTeam team = board.getPlayerTeam(preset.scoreboardName());
        if (team == null) {
            team = board.addPlayerTeam(preset.scoreboardName());
            team.setDisplayName(Component.literal(preset.title));
            team.setColor(Optional.of(preset.color));
            team.setAllowFriendlyFire(false);
            team.setSeeFriendlyInvisibles(true);
        }
        return team;
    }

    static void put(MinecraftServer server, ServerPlayer player, TeamPreset preset) {
        put(server, player.getUUID(), player.getScoreboardName(), preset);
    }

    static void put(MinecraftServer server, UUID player, String name, TeamPreset preset) {
        members.remove(player);
        members.put(player, preset);
        names.put(player, name);
        server.getScoreboard().addPlayerToTeam(name, ensure(server, preset));
    }

    static void remove(MinecraftServer server, UUID player) {
        var preset = members.remove(player);
        String name = names.remove(player);
        if (preset == null || name == null) return;
        var team = server.getScoreboard().getPlayerTeam(preset.scoreboardName());
        if (team != null && team.getPlayers().contains(name)) server.getScoreboard().removePlayerFromTeam(name, team);
    }

    static int capacity(int teamSize) {
        return TeamPreset.values().length * teamSize;
    }

    /** Preserve lobby picks where they fit, then balance free players across enough teams. */
    static void form(MinecraftServer server, List<ServerPlayer> players, int teamSize, Random random) {
        var ids = players.stream().map(ServerPlayer::getUUID).toList();
        var lineup = plan(ids, members, teamSize, random);
        if (lineup == null) throw new IllegalArgumentException("Match roster exceeds team capacity");
        for (UUID id : List.copyOf(members.keySet())) {
            if (!lineup.containsKey(id)) remove(server, id);
        }
        for (var player : players) {
            var preset = lineup.get(player.getUUID());
            if (of(player.getUUID()) != preset) put(server, player, preset);
        }
    }

    static Map<UUID, TeamPreset> plan(List<UUID> players, Map<UUID, TeamPreset> picks, int teamSize, Random random) {
        if (players.size() > capacity(teamSize)) return null;
        var available = new HashSet<>(players);
        var lineup = new LinkedHashMap<UUID, TeamPreset>();
        var sizes = new EnumMap<TeamPreset, Integer>(TeamPreset.class);
        // Keep earlier choices first if the host reduced the limit after players picked teams.
        picks.forEach((id, team) -> {
            int size = sizes.getOrDefault(team, 0);
            if (available.contains(id) && size < teamSize) {
                lineup.put(id, team);
                sizes.put(team, size + 1);
            }
        });
        int needed = Math.ceilDiv(players.size(), teamSize);
        for (TeamPreset team : TeamPreset.values()) {
            if (sizes.size() >= needed) break;
            sizes.putIfAbsent(team, 0);
        }
        var free = new ArrayList<>(players);
        free.removeAll(lineup.keySet());
        Collections.shuffle(free, random);
        for (UUID id : free) {
            TeamPreset smallest = null;
            int fewest = teamSize;
            for (var entry : sizes.entrySet()) {
                if (entry.getValue() < fewest) {
                    smallest = entry.getKey();
                    fewest = entry.getValue();
                }
            }
            if (smallest == null) throw new IllegalStateException("No free team slot");
            lineup.put(id, smallest);
            sizes.put(smallest, fewest + 1);
        }
        return lineup;
    }

    /** Teams that have members, in preset order. */
    static List<TeamPreset> playing() {
        return java.util.Arrays.stream(TeamPreset.values()).filter(preset -> members.containsValue(preset)).toList();
    }
}
