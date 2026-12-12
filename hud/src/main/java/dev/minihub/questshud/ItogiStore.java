package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiWire;
import dev.minihub.questwire.ItogiWire.Kind;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Client cache of post-match data. Contract file: do not change without the round lead.
 * Panels call {@link #match}, {@link #index}, {@link #profile}; a null result means "requested, still loading"
 * (or not available: check {@link #error}). {@link #version()} grows on every arrival so screens can redraw.
 */
public final class ItogiStore {
    private ItogiStore() {}

    private static final Map<String, ItogiData.Match> MATCHES = new HashMap<>();
    private static final Map<String, ItogiData.Profile> PROFILES = new HashMap<>();
    private static final Map<String, String> ERRORS = new HashMap<>();
    private static final Map<String, byte[][]> PENDING = new HashMap<>();
    private static final Map<String, Long> ASKED = new HashMap<>();
    private static ItogiData.Index index;
    private static final Map<String, ItogiData.CellStats> CELLS = new HashMap<>();
    private static String lastId = "";
    private static int version;
    /** Set by ItogiScreen (task B): called when the server says "open the results" after a match. */
    public static BiConsumer<String, String> onOpen = (matchId, tab) -> {};

    /** Called once from QuestHud.onInitializeClient after ItogiWire.register(). */
    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(ItogiWire.Part.TYPE, (part, context) -> accept(part));
        ClientPlayNetworking.registerGlobalReceiver(ItogiWire.Open.TYPE, (open, context) -> {
            lastId = open.matchId();
            MATCHES.remove(open.matchId());
            index = null;
            CELLS.clear();
            onOpen.accept(open.matchId(), open.tab());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
    }

    public static boolean available() { return ClientPlayNetworking.canSend(ItogiWire.Request.TYPE); }

    /** id "" = last match. */
    public static ItogiData.Match match(String id) {
        var found = MATCHES.get(id.isEmpty() ? lastId : id);
        if (found == null && id.isEmpty()) found = MATCHES.get("");
        if (found == null) ask(Kind.MATCH, id);
        return found;
    }

    public static ItogiData.Index index() {
        if (index == null) ask(Kind.INDEX, "");
        return index;
    }

    /** All-time Bingo cell statistics (idea 18). */
    public static ItogiData.CellStats cells() { return cells(""); }

    /** Cells of one player (arg = uuid string), "" = everyone. */
    public static ItogiData.CellStats cells(String arg) {
        var found = CELLS.get(arg);
        if (found == null) ask(Kind.CELLS, arg);
        return found;
    }

    public static ItogiData.Profile profile(java.util.UUID player) {
        var found = PROFILES.get(player.toString());
        if (found == null) ask(Kind.PROFILE, player.toString());
        return found;
    }

    /** Russian error text for a request, or "" if none. */
    public static String error(Kind kind, String arg) { return ERRORS.getOrDefault(kind + ":" + arg, ""); }

    public static int version() { return version; }

    /** Forget cached index so the next index() call reloads it. */
    public static void refreshIndex() { index = null; ASKED.remove(Kind.INDEX + ":"); }

    private static void ask(Kind kind, String arg) {
        var key = kind + ":" + arg;
        long now = System.currentTimeMillis();
        if (now - ASKED.getOrDefault(key, 0L) < 5000 || !available()) return;
        ASKED.put(key, now);
        ClientPlayNetworking.send(new ItogiWire.Request(kind, arg));
    }

    private static void accept(ItogiWire.Part part) {
        var key = part.kind() + ":" + part.key();
        if (!part.error().isEmpty()) {
            ERRORS.put(key, part.error());
            if (part.kind() == Kind.MATCH) ERRORS.put(Kind.MATCH + ":", part.error());
            version++;
            return;
        }
        var parts = PENDING.computeIfAbsent(key, ignored -> new byte[part.total()][]);
        if (parts.length != part.total()) { PENDING.remove(key); return; }
        parts[part.index()] = part.data();
        for (var p : parts) if (p == null) return;
        PENDING.remove(key);
        var joined = new ByteArrayOutputStream();
        for (var p : parts) joined.writeBytes(p);
        try {
            switch (part.kind()) {
                case INDEX -> index = ItogiWire.decode(joined.toByteArray(), ItogiData.Index.class);
                case MATCH -> {
                    var match = ItogiWire.decode(joined.toByteArray(), ItogiData.Match.class);
                    ObjectiveLabels.learn(match);
                    MATCHES.put(match.id(), match);
                    if (lastId.isEmpty()) lastId = match.id();
                    MATCHES.putIfAbsent("", match);
                }
                case CELLS -> {
                    var decoded = ItogiWire.decode(joined.toByteArray(), ItogiData.CellStats.class);
                    CELLS.put(part.key(), decoded);
                    ObjectiveLabels.learn(decoded);
                }
                case PROFILE -> PROFILES.put(part.key(), ItogiWire.decode(joined.toByteArray(), ItogiData.Profile.class));
            }
            ERRORS.remove(key);
        } catch (Exception e) {
            ERRORS.put(key, "Не удалось прочитать данные матча");
        }
        version++;
    }

    private static void clear() {
        MATCHES.clear(); PROFILES.clear(); ERRORS.clear(); PENDING.clear(); ASKED.clear();
        index = null; CELLS.clear(); lastId = ""; version++;
    }
}
