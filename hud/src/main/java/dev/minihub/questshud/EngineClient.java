package dev.minihub.questshud;

import dev.minihub.questwire.EngineWire;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Own Bingo engine ("Bingo Night") on the server: the last State of this connection and the player actions. */
final class EngineClient {
    private EngineClient() {}

    private static volatile EngineWire.State state;
    private static volatile BingoData.Snapshot snapshot;
    private static volatile EngineWire.State snapshotOf;
    /** Optional lobby extras (host, ready marks, options); null = old server or none received yet. */
    private static volatile EngineWire.Lobby lobby;

    static void register() {
        EngineWire.register();
        ClientPlayNetworking.registerGlobalReceiver(EngineWire.State.TYPE, (payload, context) -> {
            var previous = state;
            state = payload;
            MomentsHud.accept(previous, payload); // popups for what changed (nothing for the first State of a connection)
        });
        ClientPlayNetworking.registerGlobalReceiver(EngineWire.Lobby.TYPE, (payload, context) -> {
            lobby = payload;
            snapshotOf = null; // the ready counts of the snapshot come from it
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { state = null; snapshot = null; snapshotOf = null; lobby = null; MomentsHud.clear(); });
    }

    /** A State arrived in this connection: the server runs the own engine. */
    static boolean active() { return state != null; }

    static EngineWire.State state() { return state; }

    static boolean phase(int phase) {
        var s = state;
        return s != null && s.phase() == phase;
    }

    static boolean canStart() {
        var s = state;
        return s != null && s.canStart();
    }

    /** The State as a Bingo snapshot, built once per received State; null before the first State. */
    static BingoData.Snapshot snapshot() {
        var s = state;
        if (s == null) return null;
        if (snapshotOf != s || snapshot == null) {
            snapshot = EngineSnapshot.build(s);
            snapshotOf = s;
        }
        return snapshot;
    }

    private static void send(int kind, String arg) {
        if (active() && ClientPlayNetworking.canSend(EngineWire.Action.TYPE)) ClientPlayNetworking.send(new EngineWire.Action(kind, arg));
    }

    static void join(String team) { send(EngineWire.ACTION_JOIN, team); }

    static void leave() { send(EngineWire.ACTION_LEAVE, ""); }

    static void start() { send(EngineWire.ACTION_START, ""); }

    static void toLobby() { send(EngineWire.ACTION_LOBBY, ""); }

    /** Lobby extras of the server, null = old server or no payload yet. */
    static EngineWire.Lobby lobby() { return lobby; }

    /** The server understands the ready mark (it sends the lobby payload). */
    static boolean readySupported() { return lobby != null; }

    /** Sends the lobby ready mark; only to servers that support it. */
    static void ready(boolean on) {
        if (readySupported()) send(EngineWire.ACTION_READY, on ? "1" : "0");
    }
}
