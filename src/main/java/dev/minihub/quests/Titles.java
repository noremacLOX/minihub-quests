package dev.minihub.quests;

import dev.minihub.questwire.ItogiData.Stat;
import dev.minihub.questwire.PersonaWire;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToLongFunction;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;

/**
 * Automatic titles shown before the nick ("[Крот] noremac") and optional nick colours. TOP titles belong to the one
 * player who leads all matches ever played in a statistic, PERMANENT ones are earned once. Everything here runs on the
 * server thread except {@link #publish}; the mixins only read {@link #TAGS}.
 */
public final class Titles {
    static final int MIN_MATCHES = 3;
    private static final long COOLDOWN_TICKS = 5;

    record Top(String id, String name, String rule, boolean distance, ToLongFunction<TitleBoard.Entry> value) {}

    record Permanent(String id, String name, String rule, long goal, ToLongFunction<TitleBoard.Entry> value) {}

    record Color(String id, String name, int rgb, String unlock, long goal, ToLongFunction<TitleBoard.Entry> value) {}

    /** Definition order is also the order of the automatic choice. */
    static final List<Top> TOP = List.of(
        new Top("krot", "Крот", "Вскопано блоков за все матчи", false, e -> e.total(Stat.BLOCKS_MINED)),
        new Top("turist", "Турист", "Пройдено блоков за все матчи", true, e -> e.total(Stat.DISTANCE)),
        new Top("hunter", "Охотник", "Убито мобов за все матчи", false, e -> e.total(Stat.MOB_KILLS)),
        new Top("champion", "Чемпион", "Побед за все матчи", false, TitleBoard.Entry::wins),
        new Top("collector", "Коллекционер", "Закрыто клеток за все матчи", false, TitleBoard.Entry::cells),
        new Top("worker", "Трудяга", "Выполнено квестов за все матчи", false, e -> e.total(Stat.QUESTS)),
        new Top("rich", "Богач", "Заработано монет за все матчи", false, e -> e.total(Stat.COINS)),
        new Top("unlucky", "Невезучий", "Смертей за все матчи", false, e -> e.total(Stat.DEATHS)),
        new Top("sailor", "Моряк", "Пройдено по воде, под водой и на лодке", true,
            e -> e.total(Stat.SWIM, Stat.ON_WATER, Stat.UNDERWATER, Stat.BOAT)),
        new Top("jumper", "Кузнечик", "Прыжков за все матчи", false, e -> e.total(Stat.JUMPS)),
        new Top("explorer", "Первооткрыватель", "Открыто чанков за все матчи", false, e -> e.total(Stat.CHUNKS)),
        new Top("climber", "Альпинист", "Пройдено блоков вверх по лестницам", true, e -> e.total(Stat.CLIMB)));

    static final List<Permanent> PERMANENT = List.of(
        new Permanent("veteran", "Ветеран", "Сыграть 25 матчей", 25, TitleBoard.Entry::matches),
        new Permanent("first_win", "Первая победа", "Выиграть матч", 1, TitleBoard.Entry::wins),
        new Permanent("unbeaten", "Непобедимый", "Выиграть 3 матча подряд", 3, TitleBoard.Entry::bestStreak));

    static final List<Color> COLORS = List.of(
        new Color("gold", "Золотой", 0xFFC93C, "5 побед", 5, TitleBoard.Entry::wins),
        new Color("mint", "Мятный", 0x4ADE80, "50 закрытых клеток", 50, TitleBoard.Entry::cells),
        new Color("sky", "Небесный", 0x4CC2FF, "100000 блоков пути", 100000, e -> e.total(Stat.DISTANCE)),
        new Color("pink", "Розовый", 0xFF8AA0, "100 квестов", 100, e -> e.total(Stat.QUESTS)));

    /** Online players that have a title or a colour. Read by the mixins on any thread, no IO. */
    private static final Map<UUID, PersonaWire.Tag> TAGS = new ConcurrentHashMap<>();
    private static final Map<UUID, Set<String>> HAD = new HashMap<>();
    private static final Map<UUID, Long> NEXT_REQUEST = new HashMap<>(), NEXT_CHOOSE = new HashMap<>();
    /** The tab list name last sent for a tagged player, to notice a team or Bingo change that needs a resend. */
    private static final Map<UUID, Component> TAB_SENT = new HashMap<>();
    private static final int TAB_CHECK_TICKS = 20;
    private static volatile TitleBoard.Snapshot board = TitleBoard.Snapshot.EMPTY;

    private Titles() {}

    static void register() {
        PersonaWire.register();
        ServerPlayNetworking.registerGlobalReceiver(PersonaWire.Request.TYPE, (payload, context) -> {
            var player = context.player();
            if (gate(NEXT_REQUEST, player)) sendState(player);
        });
        ServerPlayNetworking.registerGlobalReceiver(PersonaWire.Choose.TYPE, (payload, context) -> {
            var player = context.player();
            if (gate(NEXT_CHOOSE, player)) choose(player, payload);
        });
    }

    /** Server thread, when the server starts: nothing is announced for the first snapshot. */
    static void reset() {
        board = TitleBoard.Snapshot.EMPTY;
        TAGS.clear();
        HAD.clear();
        TAB_SENT.clear();
        NEXT_REQUEST.clear();
        NEXT_CHOOSE.clear();
    }

    /** Any thread: the new board is swapped in and applied on the server thread, so nothing sees it before it is announced. */
    static void publish(MinecraftServer server, TitleBoard.Snapshot snapshot, boolean quiet) {
        server.execute(() -> {
            board = snapshot;
            apply(server, quiet);
        });
    }

    /**
     * Server tick. A tagged player's tab entry carries an explicit name with the team colour baked in, so the client no
     * longer follows team changes by itself: resend the entry when the name it should show has changed.
     */
    static void tick(MinecraftServer server) {
        if (TAGS.isEmpty() || server.getTickCount() % TAB_CHECK_TICKS != 0) return;
        for (var player : server.getPlayerList().getPlayers()) {
            if (!TAGS.containsKey(player.getUUID())) continue;
            var now = tabName(player, player.getTabListDisplayName());
            var sent = TAB_SENT.put(player.getUUID(), now);
            if (sent != null && !sent.equals(now)) {
                server.getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
                    ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, player));
            }
        }
    }

    private static boolean gate(Map<UUID, Long> next, ServerPlayer player) {
        long now = player.level().getServer().getTickCount();
        if (now < next.getOrDefault(player.getUUID(), Long.MIN_VALUE)) return false;
        next.put(player.getUUID(), now + COOLDOWN_TICKS);
        return true;
    }

    // ---- what a player has ----

    private static Set<String> titles(UUID id) {
        var snapshot = board;
        var entry = snapshot.entry(id);
        var owned = new LinkedHashSet<String>();
        for (var top : TOP) if (id.equals(snapshot.holders().get(top.id()))) owned.add(top.id());
        for (var permanent : PERMANENT) if (permanent.value().applyAsLong(entry) >= permanent.goal()) owned.add(permanent.id());
        return owned;
    }

    private static String titleName(String id) {
        for (var top : TOP) if (top.id().equals(id)) return top.name();
        for (var permanent : PERMANENT) if (permanent.id().equals(id)) return permanent.name();
        return "";
    }

    private static boolean unlocked(Color color, UUID id) {
        return color.value().applyAsLong(board.entry(id)) >= color.goal();
    }

    private static Color color(String id) {
        for (var color : COLORS) if (color.id().equals(id)) return color;
        return null;
    }

    /** The worn title id: null in the account = the first one he has, "" = none, an id he no longer has = none. */
    private static String worn(QuestAccounts.Account account, Set<String> owned) {
        String chosen = account == null ? null : account.title();
        if (chosen == null) return owned.isEmpty() ? "" : owned.iterator().next();
        return owned.contains(chosen) ? chosen : "";
    }

    private static int rgb(QuestAccounts.Account account, UUID id) {
        var color = account == null || account.nickColor().isEmpty() ? null : color(account.nickColor());
        return color != null && unlocked(color, id) ? color.rgb() : -1;
    }

    private static QuestAccounts.Account account(ServerPlayer player) {
        return QuestsMod.session(player).account;
    }

    // ---- applying ----

    /** quiet: the board read at server start, nothing to announce. */
    private static void apply(MinecraftServer server, boolean quiet) {
        var changed = new ArrayList<ServerPlayer>();
        for (var player : server.getPlayerList().getPlayers()) if (refresh(player, !quiet)) changed.add(player);
        broadcast(server, changed);
        // An open settings page shows holders and values: keep it current after every match.
        for (var player : server.getPlayerList().getPlayers()) sendState(player);
    }

    /** Recomputes one online player: announces gains and losses, updates his tag. Returns true when the tag changed. */
    private static boolean refresh(ServerPlayer player, boolean announce) {
        UUID id = player.getUUID();
        var account = account(player);
        var owned = titles(id);
        var had = HAD.put(id, owned);
        if (announce && had != null) {
            for (String title : owned) {
                if (!had.contains(title)) {
                    player.sendSystemMessage(Component.literal("Ты получил титул [" + titleName(title)
                        + "]. Выбрать: K, Настройки, Персона").withStyle(ChatFormatting.GOLD));
                }
            }
            for (String title : had) {
                if (owned.contains(title)) continue;
                var holder = board.holders().get(title);
                String name = holder == null ? "" : board.entry(holder).name();
                player.sendSystemMessage(Component.literal("Титул [" + titleName(title) + "] "
                    + (name.isEmpty() ? "больше не твой" : "перешёл к " + name)).withStyle(ChatFormatting.GOLD));
            }
        }
        String title = titleName(worn(account, owned));
        int rgb = rgb(account, id);
        var tag = title.isEmpty() && rgb < 0 ? null : new PersonaWire.Tag(id, title, rgb);
        var old = tag == null ? TAGS.remove(id) : TAGS.put(id, tag);
        return !Objects.equals(old, tag);
    }

    /** Refreshes the tab list entries of the given players and sends everybody the full tag list. */
    private static void broadcast(MinecraftServer server, List<ServerPlayer> changed) {
        if (changed.isEmpty()) return;
        for (var player : changed) {
            // Remember what goes out now, so the next tick check compares with what the clients really have.
            if (TAGS.containsKey(player.getUUID())) TAB_SENT.put(player.getUUID(), tabName(player, player.getTabListDisplayName()));
            else TAB_SENT.remove(player.getUUID());
            server.getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
                ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, player));
        }
        sendTags(server, null);
    }

    private static PersonaWire.Tags tags(MinecraftServer server) {
        var list = new ArrayList<PersonaWire.Tag>();
        for (var tag : TAGS.values()) {
            if (list.size() < PersonaWire.MAX_TAGS && server.getPlayerList().getPlayer(tag.player()) != null) list.add(tag);
        }
        return new PersonaWire.Tags(List.copyOf(list));
    }

    private static void sendTags(MinecraftServer server, UUID except) {
        var payload = tags(server);
        for (var player : server.getPlayerList().getPlayers()) {
            if (!player.getUUID().equals(except) && ServerPlayNetworking.canSend(player, PersonaWire.Tags.TYPE)) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    // ---- connection ----

    /** After his account is loaded. Titles won or lost while he was away are announced now (HAD outlives a disconnect). */
    static void join(ServerPlayer player) {
        var server = player.level().getServer();
        if (refresh(player, true)) {
            broadcast(server, List.of(player));
        } else if (ServerPlayNetworking.canSend(player, PersonaWire.Tags.TYPE)) {
            ServerPlayNetworking.send(player, tags(server));
        }
    }

    static void disconnect(ServerPlayer player) {
        UUID id = player.getUUID();
        TAB_SENT.remove(id);
        NEXT_REQUEST.remove(id);
        NEXT_CHOOSE.remove(id);
        if (TAGS.remove(id) != null) sendTags(player.level().getServer(), id);
    }

    // ---- requests ----

    private static void choose(ServerPlayer player, PersonaWire.Choose choose) {
        var account = account(player);
        if (account == null) return;
        UUID id = player.getUUID();
        String title = choose.title(), colorId = PersonaWire.KEEP.equals(choose.color()) ? account.nickColor() : choose.color();
        String nextTitle;
        if (PersonaWire.KEEP.equals(title)) nextTitle = account.title();
        else if (PersonaWire.AUTO.equals(title)) nextTitle = null;
        else if (title.isEmpty() || titles(id).contains(title)) nextTitle = title;
        else {
            sendState(player);
            return;
        }
        var color = colorId.isEmpty() ? null : color(colorId);
        if (!PersonaWire.KEEP.equals(choose.color()) && !colorId.isEmpty() && (color == null || !unlocked(color, id))) {
            sendState(player);
            return;
        }
        var next = account.withTitle(nextTitle).withNickColor(colorId);
        if (!next.equals(account) && !QuestsMod.update(player, next)) {
            sendState(player);
            return;
        }
        if (refresh(player, false)) broadcast(player.level().getServer(), List.of(player));
        sendState(player);
    }

    private static void sendState(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, PersonaWire.State.TYPE)) return;
        UUID id = player.getUUID();
        var snapshot = board;
        var mine = snapshot.entry(id);
        var account = account(player);
        var owned = titles(id);
        var rows = new ArrayList<PersonaWire.TitleRow>();
        for (var top : TOP) {
            var holder = snapshot.holders().get(top.id());
            var holderEntry = holder == null ? null : snapshot.entry(holder);
            rows.add(new PersonaWire.TitleRow(top.id(), top.name(), top.rule(), false, owned.contains(top.id()),
                holderEntry == null ? "" : holderEntry.name(), holderEntry == null ? 0 : top.value().applyAsLong(holderEntry),
                top.value().applyAsLong(mine), 0, top.distance()));
        }
        for (var permanent : PERMANENT) {
            rows.add(new PersonaWire.TitleRow(permanent.id(), permanent.name(), permanent.rule(), true, owned.contains(permanent.id()),
                "", 0, permanent.value().applyAsLong(mine), permanent.goal(), false));
        }
        var colors = new ArrayList<PersonaWire.ColorRow>();
        for (var color : COLORS) colors.add(new PersonaWire.ColorRow(color.id(), color.name(), color.rgb(), unlocked(color, id), color.unlock()));
        String wornColor = account != null && color(account.nickColor()) != null && rgb(account, id) >= 0 ? account.nickColor() : "";
        ServerPlayNetworking.send(player, new PersonaWire.State(List.copyOf(rows), worn(account, owned), account == null || account.title() == null,
            List.copyOf(colors), wornColor, MIN_MATCHES, mine.matches()));
    }

    // ---- display, called from the mixins ----

    /** Chat and every server-built message: "[Титул] " in gold before the original name, the name in his colour. */
    public static Component displayName(UUID id, Component original) {
        var tag = TAGS.get(id);
        return tag == null ? original : decorate(original, tag);
    }

    /** Tab list: the original is whatever Bingo or vanilla returned (null = the team-formatted name). */
    public static Component tabName(ServerPlayer player, Component original) {
        var tag = TAGS.get(player.getUUID());
        if (tag == null) return original;
        if (original != null && !tag.title().isEmpty() && original.getString().startsWith("[" + tag.title() + "] ")) return original;
        return decorate(original != null ? original : PlayerTeam.formatNameForTeam(player.getTeam(), player.getName()), tag);
    }

    private static Component decorate(Component base, PersonaWire.Tag tag) {
        var name = base.copy();
        // A team colour (Bingo teams) stays: the nick colour only fills in when the name has no colour of its own.
        if (tag.rgb() >= 0 && name.getStyle().getColor() == null) name.withStyle(style -> style.withColor(tag.rgb()));
        if (tag.title().isEmpty()) return name;
        return Component.empty().append(Component.literal("[" + tag.title() + "] ").withStyle(ChatFormatting.GOLD)).append(name);
    }
}
