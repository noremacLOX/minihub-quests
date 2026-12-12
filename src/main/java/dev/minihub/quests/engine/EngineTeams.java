package dev.minihub.quests.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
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

    /**
     * Match line-up from the online players: players without a pick join the smallest picked team; if nobody picked,
     * teams of teamSize are formed in preset order (never more than eight).
     */
    static void form(MinecraftServer server, List<ServerPlayer> players, int teamSize, Random random) {
        var playing = new ArrayList<>(players);
        for (UUID id : List.copyOf(members.keySet())) {
            if (playing.stream().noneMatch(player -> player.getUUID().equals(id))) remove(server, id);
        }
        var free = new ArrayList<ServerPlayer>();
        for (ServerPlayer player : playing) if (of(player.getUUID()) == null) free.add(player);
        Collections.shuffle(free, random);
        if (members.isEmpty()) {
            int teams = Math.min(TeamPreset.values().length, Math.max(1, (free.size() + teamSize - 1) / teamSize));
            for (int i = 0; i < free.size(); i++) put(server, free.get(i), TeamPreset.values()[i % teams]);
            return;
        }
        for (ServerPlayer player : free) {
            var sizes = new EnumMap<TeamPreset, Integer>(TeamPreset.class);
            members.values().forEach(team -> sizes.merge(team, 1, Integer::sum));
            TeamPreset smallest = null;
            for (TeamPreset preset : TeamPreset.values()) {
                Integer size = sizes.get(preset);
                if (size != null && (smallest == null || size < sizes.get(smallest))) smallest = preset;
            }
            put(server, player, smallest);
        }
    }

    /** Teams that have members, in preset order. */
    static List<TeamPreset> playing() {
        return java.util.Arrays.stream(TeamPreset.values()).filter(preset -> members.containsValue(preset)).toList();
    }
}
