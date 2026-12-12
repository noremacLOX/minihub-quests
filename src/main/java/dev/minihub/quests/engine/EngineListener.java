package dev.minihub.quests.engine;

import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/** Hooks for add-ons of the engine (chest-menu card, boss bar, action bar). All calls are on the server thread. */
public interface EngineListener {
    /** Every server tick while the engine is active, after the engine's own tick. */
    default void tick(MinecraftServer server, MatchView view) {}

    /** Something visible changed (phase, team, capture, option); called before the state broadcast. */
    default void changed(MinecraftServer server, MatchView view) {}

    default void phaseChanged(MinecraftServer server, Engine.Phase from, Engine.Phase to) {}

    default void captured(MinecraftServer server, MatchView.TeamView team, MatchView.CellView cell, UUID player) {}
}
