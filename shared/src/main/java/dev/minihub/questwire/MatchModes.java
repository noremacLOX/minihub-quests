package dev.minihub.questwire;

import java.util.List;

/** Lobby keys and limits shared by the host console and the engine. */
public final class MatchModes {
    public static final int LIMIT = 8;
    public static final int NAME_LENGTH = 32;
    public static final List<String> OPTIONS = List.of("playMode", "goalLines", "goalCells", "fullCard", "timeLimitMin",
        "difficulty", "cardMix", "teamSize", "spawnDistance", "maxTasks", "kit", "questMode");
    public static final int MAX_TEAM_SIZE = 8;
    public static final int COUNTDOWN_SECONDS = 5;

    private MatchModes() {}
}
