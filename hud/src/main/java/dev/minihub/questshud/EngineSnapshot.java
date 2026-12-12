package dev.minihub.questshud;

import dev.minihub.questshud.BingoData.Feed;
import dev.minihub.questshud.BingoData.Over;
import dev.minihub.questshud.BingoData.Phase;
import dev.minihub.questshud.BingoData.Ready;
import dev.minihub.questshud.BingoData.Score;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questshud.BingoData.Tile;
import dev.minihub.questwire.EngineWire;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The own engine's {@link EngineWire.State} as the plain Bingo snapshot the whole HUD reads. */
final class EngineSnapshot {
    private EngineSnapshot() {}

    /** Tile id prefixes: {@link BingoClassify} sorts the cells by them (item cells use the item id, so they are plain items). */
    static final String ANY_PREFIX = "engine:any/", TASK_PREFIX = "engine:task/";

    private static String overMatch = "";
    private static Object overIdentity = new Object();
    private static ItemStack unknown;

    static Snapshot build(EngineWire.State s) {
        Phase phase = switch (s.phase()) {
            case EngineWire.PHASE_LIVE -> Phase.LIVE;
            case EngineWire.PHASE_OVER -> Phase.OVER;
            default -> Phase.LOBBY;
        };
        // no card before the match (lobby, spawn search): the lobby sidebar reads the team list from the State itself
        List<Team> teams = new ArrayList<>();
        if (!s.cells().isEmpty()) for (var team : s.teams()) teams.add(team(s, team));
        List<Feed> feed = new ArrayList<>();
        for (var line : s.feed()) feed.add(feed(s, line));
        boolean timed = phase != Phase.LOBBY;
        long ingame = timed ? s.elapsedSec() : BingoBridge.NONE;
        long remaining = timed && s.remainingSec() >= 0 ? s.remainingSec() : BingoBridge.NONE;
        return new Snapshot(phase, List.copyOf(teams), s.myTeam(), ingame, remaining, List.copyOf(feed), ready(s),
            phase == Phase.OVER ? over(s, teams) : null);
    }

    private static Ready ready(EngineWire.State s) {
        String status = switch (s.phase()) {
            case EngineWire.PHASE_LOBBY -> "PREGAME";
            case EngineWire.PHASE_LIVE -> "PLAYING";
            case EngineWire.PHASE_OVER -> "POSTGAME";
            default -> "STARTING";
        };
        boolean timed = s.phase() == EngineWire.PHASE_COUNTDOWN || s.phase() == EngineWire.PHASE_OVER;
        var lobby = EngineClient.lobby();
        if (lobby != null) {
            // newer servers: ready marks of the team members (distinct players over all teams)
            var members = new java.util.LinkedHashSet<UUID>();
            for (var team : s.teams()) for (var member : team.members()) members.add(member.id());
            int readyCount = 0;
            for (UUID id : members) if (lobby.ready().contains(id)) readyCount++;
            var player = net.minecraft.client.Minecraft.getInstance().player;
            boolean mine = player != null && lobby.ready().contains(player.getUUID());
            return new Ready(status, timed ? s.countdownSec() : BingoBridge.NONE, readyCount, members.size(), Component.empty(),
                Component.empty(), s.phase() == EngineWire.PHASE_LOBBY, mine, s.phase() == EngineWire.PHASE_LIVE, List.of());
        }
        return new Ready(status, timed ? s.countdownSec() : BingoBridge.NONE, 0, 0, Component.empty(), Component.empty(), false, false,
            s.phase() == EngineWire.PHASE_LIVE, List.of());
    }

    private static Component teamName(EngineWire.Team team) { return Component.literal(team.name()).withColor(team.rgb() & 0xFFFFFF); }

    private static EngineWire.Team find(EngineWire.State s, String key) {
        for (var team : s.teams()) if (team.key().equals(key)) return team;
        return null;
    }

    private static Feed feed(EngineWire.State s, EngineWire.Feed line) {
        var team = find(s, line.team());
        MutableComponent text = Component.empty();
        if (team != null) text.append(teamName(team)).append(" ");
        text.append(line.text());
        return new Feed(line.second(), line.team(), text, "CAPTURE", line.itemId());
    }

    private static Team team(EngineWire.State s, EngineWire.Team team) {
        List<UUID> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (var member : team.members()) { ids.add(member.id()); names.add(member.name()); }
        List<Tile> tiles = new ArrayList<>();
        int items = 0;
        for (var cell : s.cells()) {
            var tile = tile(cell, team.key());
            if (tile.achieved()) items++;
            tiles.add(tile);
        }
        int size = Math.max(1, (int) Math.round(Math.sqrt(tiles.size())));
        return new Team(team.key(), team.rgb() & 0xFFFFFF, teamName(team), team.name(), List.copyOf(ids), List.copyOf(names), size,
            List.copyOf(tiles), items, BingoBridge.countLines(tiles, size, team.key()));
    }

    static ItemStack stack(String id) {
        if (id == null || id.isEmpty()) return null;
        Identifier key = Identifier.tryParse(id);
        return key == null || !BuiltInRegistries.ITEM.containsKey(key) ? null : new ItemStack(BuiltInRegistries.ITEM.getValue(key));
    }

    private static ItemStack unknown() {
        if (unknown == null) unknown = new ItemStack(Items.BOOK);
        return unknown;
    }

    static Tile tile(EngineWire.Cell cell, String teamKey) {
        List<ItemStack> cycle = new ArrayList<>();
        if (cell.kind() == EngineWire.KIND_ANY_OF) {
            for (String id : cell.items()) {
                var stack = stack(id);
                if (stack != null) cycle.add(stack);
            }
        }
        ItemStack icon = stack(cell.itemId());
        if (icon == null) icon = cycle.isEmpty() ? unknown() : cycle.get(0);
        Component name;
        if (!cell.name().isEmpty()) name = Component.literal(cell.name());
        else {
            MutableComponent text = Component.empty();
            if (cell.count() > 1) text.append(cell.count() + " × ");
            name = text.append(icon.getHoverName());
        }
        String id = switch (cell.kind()) {
            case EngineWire.KIND_ITEM -> cell.itemId().isEmpty() ? TASK_PREFIX + cell.id() : cell.itemId();
            case EngineWire.KIND_ANY_OF -> ANY_PREFIX + cell.id();
            default -> TASK_PREFIX + cell.id();
        };
        boolean mine = cell.captured().contains(teamKey);
        boolean locked = !cell.lockedBy().isEmpty() && !cell.lockedBy().equals(teamKey);
        return new Tile(id, icon, List.copyOf(cycle), null, cell.itemId(), "", name,
            cell.lore().isEmpty() ? List.of() : List.of(Component.literal(cell.lore())), cell.id().startsWith("night_hidden_"), locked, 0f, List.copyOf(cell.captured()),
            0L, mine, cell.kind() == EngineWire.KIND_ITEM);
    }

    private static Over over(EngineWire.State s, List<Team> teams) {
        if (!s.matchId().equals(overMatch)) { overMatch = s.matchId(); overIdentity = new Object(); }
        var places = new ArrayList<>(s.places());
        places.sort(Comparator.comparingInt(EngineWire.Place::place));
        // the time limit runs out with nothing left to count (remaining 0); anything else is a finished goal
        boolean completed = s.remainingSec() != 0;
        List<Score> scores = new ArrayList<>();
        for (var place : places) {
            var team = find(s, place.team());
            if (team == null) continue;
            int index = Math.max(0, place.place() - 1);
            scores.add(new Score(index, team.key(), teamName(team), place.cells(), place.lines(), 1,
                Component.literal(place.cells() + " · " + place.lines() + " лин."),
                !completed || index == 0 ? s.elapsedSec() : -1));
        }
        var first = places.isEmpty() ? null : find(s, places.get(0).team());
        String winner = first == null ? "" : first.key();
        MutableComponent title = Component.empty();
        if (first == null) title.append("Матч закончен");
        else if (completed) title.append("Победа: ").append(teamName(first)).append("!");
        else title.append("Время вышло · лидер: ").append(teamName(first));
        Team mine = null;
        for (var t : teams) if (t.key().equals(s.myTeam())) mine = t;
        return new Over(overIdentity, title, Component.literal(s.goal().isEmpty() ? "" : "Цель: " + s.goal()), winner, s.elapsedSec(),
            completed && !winner.isEmpty() && winner.equals(s.myTeam()), BingoBridge.NONE, BingoBridge.NONE, false,
            mine == null ? 0 : mine.items(), 0, false, false, BingoBridge.NONE, BingoBridge.NONE, List.copyOf(scores), false, teams);
    }
}
