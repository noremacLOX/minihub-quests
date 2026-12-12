package dev.minihub.questwire;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Our own Bingo engine ("Bingo Night"): the full match state for the HUD and the player actions. */
public final class EngineWire {
    public static final int MAX_TEAMS = 8, MAX_MEMBERS = 64, MAX_CELLS = 25, MAX_ITEMS = 32, MAX_FEED = 20, MAX_PLACES = 8,
        MAX_TEXT = 96;
    public static final int PHASE_LOBBY = 0, PHASE_STARTING = 1, PHASE_COUNTDOWN = 2, PHASE_LIVE = 3, PHASE_OVER = 4;
    public static final int KIND_ITEM = 0, KIND_ANY_OF = 1, KIND_TASK = 2;
    public static final int ACTION_JOIN = 0, ACTION_LEAVE = 1, ACTION_START = 2, ACTION_LOBBY = 3;
    /** Lobby ready mark: arg "1" = ready, "0" = not ready. Old servers ignore unknown action kinds. */
    public static final int ACTION_READY = 4;
    public static final int MAX_READY = 512, MAX_OPTIONS = 32;

    private EngineWire() {}

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payload(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("minihub_quests", path));
    }

    private static int count(RegistryFriendlyByteBuf buf, int limit, String what) {
        int count = buf.readVarInt();
        if (count < 0 || count > limit) throw new DecoderException("Invalid " + what + " count");
        return count;
    }

    private static void text(RegistryFriendlyByteBuf buf, String value) {
        String safe = value == null ? "" : value;
        buf.writeUtf(safe.length() > MAX_TEXT ? safe.substring(0, MAX_TEXT) : safe, MAX_TEXT);
    }

    private static String text(RegistryFriendlyByteBuf buf) { return buf.readUtf(MAX_TEXT); }

    private static <T> List<T> capped(List<T> list, int limit) {
        return list.size() > limit ? list.subList(0, limit) : list;
    }

    private static void strings(RegistryFriendlyByteBuf buf, List<String> values, int limit) {
        var list = capped(values, limit);
        buf.writeVarInt(list.size());
        for (String value : list) text(buf, value);
    }

    private static List<String> strings(RegistryFriendlyByteBuf buf, int limit, String what) {
        int size = count(buf, limit, what);
        var list = new ArrayList<String>(size);
        for (int i = 0; i < size; i++) list.add(text(buf));
        return List.copyOf(list);
    }

    public record Member(UUID id, String name) {}

    /** key: preset id ("red"). name: Russian ("Красные"). rgb: 0xRRGGBB. */
    public record Team(String key, String name, int rgb, List<Member> members) {}

    /**
     * kind: {@link #KIND_ITEM}, {@link #KIND_ANY_OF} or {@link #KIND_TASK}. itemId: icon (the item itself for item cells).
     * items: any_of choices, else empty. count: items needed (or the task threshold). name: "" = use the item's own name.
     * captured: team keys in capture order. lockedBy: "" = not locked.
     */
    public record Cell(String id, int kind, String itemId, List<String> items, int count, String name, String lore,
                       List<String> captured, String lockedBy) {}

    /**
     * second: match second. team: team key, "" = a system line. text: Russian, without the team name ("закрыли клетку",
     * "собрали линию"). itemId: icon of the cell, "" = none.
     */
    public record Feed(int second, String team, String text, String itemId) {}

    public record Place(String team, int place, int lines, int cells) {}

    /**
     * phase: PHASE_*. elapsedSec: seconds since the start (0 outside a match). remainingSec: -1 = no time limit.
     * countdownSec: seconds left in the timed phase (COUNTDOWN until start, OVER until the lobby), else 0.
     * goal: Russian ("1 линия"). myTeam: "" = none. teams: all presets in the lobby, the playing teams in a match.
     * cells: empty in the lobby, else 25 row by row. feed: the last 20 lines. places: only when over.
     * canStart: this player may start a match (and send him back to the lobby).
     */
    public record State(int phase, String matchId, int elapsedSec, int remainingSec, int countdownSec, String goal,
                        boolean lockout, String myTeam, List<Team> teams, List<Cell> cells, List<Feed> feed,
                        List<Place> places, boolean canStart) implements CustomPacketPayload {
        public static final Type<State> TYPE = payload("engine_state");
        private static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(State::write, State::read);

        private static void write(RegistryFriendlyByteBuf buf, State state) {
            buf.writeVarInt(state.phase);
            text(buf, state.matchId);
            buf.writeVarInt(state.elapsedSec);
            buf.writeVarInt(state.remainingSec);
            buf.writeVarInt(state.countdownSec);
            text(buf, state.goal);
            buf.writeBoolean(state.lockout);
            text(buf, state.myTeam);
            var teams = capped(state.teams, MAX_TEAMS);
            buf.writeVarInt(teams.size());
            for (var team : teams) {
                text(buf, team.key);
                text(buf, team.name);
                buf.writeInt(team.rgb);
                var members = capped(team.members, MAX_MEMBERS);
                buf.writeVarInt(members.size());
                for (var member : members) {
                    buf.writeUUID(member.id);
                    text(buf, member.name);
                }
            }
            var cells = capped(state.cells, MAX_CELLS);
            buf.writeVarInt(cells.size());
            for (var cell : cells) {
                text(buf, cell.id);
                buf.writeVarInt(cell.kind);
                text(buf, cell.itemId);
                strings(buf, cell.items, MAX_ITEMS);
                buf.writeVarInt(cell.count);
                text(buf, cell.name);
                text(buf, cell.lore);
                strings(buf, cell.captured, MAX_TEAMS);
                text(buf, cell.lockedBy);
            }
            var feed = capped(state.feed, MAX_FEED);
            buf.writeVarInt(feed.size());
            for (var line : feed) {
                buf.writeVarInt(line.second);
                text(buf, line.team);
                text(buf, line.text);
                text(buf, line.itemId);
            }
            var places = capped(state.places, MAX_PLACES);
            buf.writeVarInt(places.size());
            for (var place : places) {
                text(buf, place.team);
                buf.writeVarInt(place.place);
                buf.writeVarInt(place.lines);
                buf.writeVarInt(place.cells);
            }
            buf.writeBoolean(state.canStart);
        }

        private static State read(RegistryFriendlyByteBuf buf) {
            int phase = buf.readVarInt();
            String matchId = text(buf);
            int elapsed = buf.readVarInt();
            int remaining = buf.readVarInt();
            int countdown = buf.readVarInt();
            String goal = text(buf);
            boolean lockout = buf.readBoolean();
            String myTeam = text(buf);
            int teamCount = count(buf, MAX_TEAMS, "team");
            var teams = new ArrayList<Team>(teamCount);
            for (int i = 0; i < teamCount; i++) {
                String key = text(buf), name = text(buf);
                int rgb = buf.readInt();
                int memberCount = count(buf, MAX_MEMBERS, "member");
                var members = new ArrayList<Member>(memberCount);
                for (int m = 0; m < memberCount; m++) members.add(new Member(buf.readUUID(), text(buf)));
                teams.add(new Team(key, name, rgb, List.copyOf(members)));
            }
            int cellCount = count(buf, MAX_CELLS, "cell");
            var cells = new ArrayList<Cell>(cellCount);
            for (int i = 0; i < cellCount; i++) {
                String id = text(buf);
                int kind = buf.readVarInt();
                String item = text(buf);
                var items = strings(buf, MAX_ITEMS, "item");
                int amount = buf.readVarInt();
                String name = text(buf), lore = text(buf);
                var captured = strings(buf, MAX_TEAMS, "capture");
                cells.add(new Cell(id, kind, item, items, amount, name, lore, captured, text(buf)));
            }
            int feedCount = count(buf, MAX_FEED, "feed");
            var feed = new ArrayList<Feed>(feedCount);
            for (int i = 0; i < feedCount; i++) feed.add(new Feed(buf.readVarInt(), text(buf), text(buf), text(buf)));
            int placeCount = count(buf, MAX_PLACES, "place");
            var places = new ArrayList<Place>(placeCount);
            for (int i = 0; i < placeCount; i++) places.add(new Place(text(buf), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
            return new State(phase, matchId, elapsed, remaining, countdown, goal, lockout, myTeam, List.copyOf(teams),
                List.copyOf(cells), List.copyOf(feed), List.copyOf(places), buf.readBoolean());
        }

        @Override public Type<State> type() { return TYPE; }
    }

    /** kind: ACTION_JOIN (arg = team key), ACTION_LEAVE, ACTION_START, ACTION_LOBBY, ACTION_READY (arg "1"/"0"). */
    public record Action(int kind, String arg) implements CustomPacketPayload {
        public static final Type<Action> TYPE = payload("engine_action");
        private static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of(
            (buf, action) -> {
                buf.writeVarInt(action.kind);
                text(buf, action.arg);
            },
            buf -> new Action(buf.readVarInt(), text(buf)));
        @Override public Type<Action> type() { return TYPE; }
    }

    /**
     * Optional lobby extras, sent after the State only to clients that can receive it (new payload type, so old clients
     * and old servers are unaffected). host: name of the player who runs the lobby, "" = nobody online. ready: players who
     * marked themselves ready. options: engine options by EngineConfig name with their raw values (goalLines, fullCard,
     * lockout, timeLimitMin, difficulty, teamSize, spawnDistance, maxTasks, countdownSec).
     */
    public record Lobby(String host, List<UUID> ready, Map<String, String> options) implements CustomPacketPayload {
        public static final Type<Lobby> TYPE = payload("engine_lobby");
        private static final StreamCodec<RegistryFriendlyByteBuf, Lobby> CODEC = StreamCodec.of(Lobby::write, Lobby::read);

        private static void write(RegistryFriendlyByteBuf buf, Lobby lobby) {
            text(buf, lobby.host);
            var ready = capped(lobby.ready == null ? List.<UUID>of() : lobby.ready, MAX_READY);
            buf.writeVarInt(ready.size());
            for (UUID id : ready) buf.writeUUID(id);
            var options = new ArrayList<>((lobby.options == null ? Map.<String, String>of() : lobby.options).entrySet());
            var capped = capped(options, MAX_OPTIONS);
            buf.writeVarInt(capped.size());
            for (var entry : capped) {
                text(buf, entry.getKey());
                text(buf, entry.getValue());
            }
        }

        private static Lobby read(RegistryFriendlyByteBuf buf) {
            String host = text(buf);
            int readyCount = count(buf, MAX_READY, "ready");
            var ready = new ArrayList<UUID>(readyCount);
            for (int i = 0; i < readyCount; i++) ready.add(buf.readUUID());
            int optionCount = count(buf, MAX_OPTIONS, "option");
            var options = new LinkedHashMap<String, String>();
            for (int i = 0; i < optionCount; i++) options.put(text(buf), text(buf));
            return new Lobby(host, List.copyOf(ready), java.util.Collections.unmodifiableMap(options));
        }

        @Override public Type<Lobby> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Lobby.TYPE, Lobby.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Action.TYPE, Action.CODEC);
    }
}
