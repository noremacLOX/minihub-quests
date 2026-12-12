package dev.minihub.quests;

import com.mojang.serialization.JsonOps;
import dev.minihub.quests.engine.CellPool;
import dev.minihub.quests.engine.Engine;
import dev.minihub.quests.engine.MatchView;
import dev.minihub.questwire.ItogiData;
import java.io.Closeable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.MinecraftServer;

/** The own engine as a match source for the quest mod: same contract as {@link BingoRoundSource}. */
final class EngineRoundSource implements RoundSource {
    private static boolean inMatch(MatchView view) {
        return view.phase() != Engine.Phase.LOBBY && !view.matchId().isEmpty();
    }

    @Override
    public Sample sample() {
        var view = Engine.view();
        if (view.matchId().isEmpty()) return null;
        boolean playing = view.phase() == Engine.Phase.LIVE;
        boolean inGameWorlds = playing || view.phase() == Engine.Phase.COUNTDOWN || view.phase() == Engine.Phase.OVER;
        return new Sample(view.matchId() + ":" + view.seed(), playing ? view.matchId() : "", playing, inGameWorlds);
    }

    private static Team team(MatchView.TeamView team) {
        return new Team(team.key(), team.members(), team.rgb());
    }

    @Override
    public Team team(UUID player) {
        var team = Engine.view().teamOf(player);
        return team == null ? null : team(team);
    }

    @Override
    public List<Team> allTeams() {
        return Engine.view().teams().stream().filter(team -> !team.members().isEmpty()).map(EngineRoundSource::team).toList();
    }

    @Override
    public Map<String, Integer> teamCells() {
        var view = Engine.view();
        var result = new LinkedHashMap<String, Integer>();
        if (inMatch(view)) for (var team : view.teams()) result.put(team.key(), team.cells());
        return result;
    }

    private static String recorderItem(MatchView.CellView cell) {
        return cell.kind() == CellPool.Kind.ITEM ? cell.itemId() : "";
    }

    @Override
    public List<Capture> captures() {
        var result = new ArrayList<Capture>();
        for (var cell : Engine.view().cells()) {
            for (UUID player : cell.capturers().values()) result.add(new Capture(cell.id(), recorderItem(cell), player));
        }
        return result;
    }

    @Override
    public List<CardCell> cardCells() {
        return Engine.view().cells().stream().map(cell -> new CardCell(cell.id(), recorderItem(cell))).toList();
    }

    @Override
    public FinalResult finalResult(String expectedGame) {
        var result = Engine.result(expectedGame);
        if (result == null) return null;
        var labels = new HashMap<UUID, PlayerLabel>();
        result.names().forEach((id, name) -> labels.put(id, new PlayerLabel(name, result.colors().get(id))));
        var places = new HashMap<UUID, Integer>();
        result.places().forEach((id, place) -> { if (place >= 1 && place <= 3) places.put(id, place); });
        return new FinalResult(Map.copyOf(places), result.cells(), result.participants(), Map.copyOf(labels), result.completed());
    }

    @Override
    public Duration timeRemaining() {
        var view = Engine.view();
        if (view.phase() != Engine.Phase.LIVE) return Duration.ZERO;
        return view.remainingSec() < 0 ? null : Duration.ofSeconds(view.remainingSec());
    }

    @Override
    public String goal() {
        return Engine.goalText();
    }

    @Override
    public Closeable onGameEnded(Consumer<String> complete) {
        return Engine.onMatchEnded(complete);
    }

    @Override
    public ItogiData.Label label(MinecraftServer server, String objective, String item) {
        var cell = Engine.cell(objective);
        if (cell == null) return null;
        String name = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, Engine.cellName(cell)).result()
            .map(Object::toString).orElse(null);
        return new ItogiData.Label(name, cell.itemId());
    }

    @Override
    public String teamLabel(String teamId) {
        return Engine.teamResultName(teamId);
    }

    @Override
    public net.minecraft.core.BlockPos spawn(MinecraftServer server) {
        var centre = Engine.matchCentre();
        return centre == null ? RoundSource.super.spawn(server) : centre;
    }
}
