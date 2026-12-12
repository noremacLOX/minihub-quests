package dev.minihub.quests;

import dev.minihub.questwire.ItogiData;
import java.io.Closeable;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;

/** Where matches come from: the third-party Bingo mod ({@link BingoRoundSource}) or our own engine ({@link EngineRoundSource}). */
interface RoundSource {
    record Sample(String fingerprint, String game, boolean playing, boolean inGameWorlds) {}
    record Team(String id, List<UUID> members, Integer color) {}
    record PlayerLabel(String name, Integer color) {}
    record FinalResult(Map<UUID, Integer> places, Map<UUID, Integer> cells, Set<UUID> participants,
                       Map<UUID, PlayerLabel> labels, boolean completed) {}
    /** One captured card objective: who captured it and the item registry id when it is an item cell. */
    record Capture(String objective, String item, UUID player) {}
    /** One objective of the active card: objective id and item registry id ("" when not an item cell). */
    record CardCell(String objective, String item) {}

    /** Null when there is no card. */
    Sample sample() throws ReflectiveOperationException;

    Team team(UUID player);

    /** All teams that have members right now. */
    List<Team> allTeams();

    /** Current cell count of every team (team id -> cells). */
    Map<String, Integer> teamCells();

    List<Capture> captures();

    /** All objectives of the active card in card order, captured or not. */
    List<CardCell> cardCells();

    /** Final placements of the finished game, null while it is not over (or not readable). */
    FinalResult finalResult(String expectedGame);

    /** Null for matches with no time limit, ZERO outside a running match. */
    Duration timeRemaining() throws ReflectiveOperationException;

    /** Russian description of the win condition, "" when unknown. */
    String goal();

    Closeable onGameEnded(Consumer<String> complete) throws ReflectiveOperationException;

    /** Display of one card objective for the results archive, null when unknown. */
    ItogiData.Label label(MinecraftServer server, String objective, String item);

    /** Russian team name for the results ("Красная"), null when unknown. */
    String teamLabel(String teamId);

    /** Centre of the match area for the results map and distances: the world spawn unless the source knows better. */
    default net.minecraft.core.BlockPos spawn(MinecraftServer server) {
        return server.overworld().getRespawnData().pos();
    }
}
