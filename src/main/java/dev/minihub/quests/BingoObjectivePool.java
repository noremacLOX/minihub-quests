package dev.minihub.quests;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.minihub.questwire.AdminWire;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * The pool of Bingo card objectives as it is loaded at run time (datapacks, config files and in-game edits already
 * merged), and the operator's switches for single objectives.
 *
 * <p>Bingo keeps its tier lists in {@code ScopedData.tierLists} and re-reads them on every reload, so the pool is read
 * from there and never from the jar. A switched-off id is removed from every tier list of that map. Bingo draws each new
 * card from the live map, so the change applies to the next card without any reload. The removal is redone whenever the
 * map is replaced (a datapack reload, a Bingo data command), see {@link #refresh}.
 */
final class BingoObjectivePool {
    /** Cards need 25 cells. Below that a list cannot fill a card on its own. */
    static final int MIN_POOL = 25;
    private static final List<String> TIERS = AdminWire.POOL_TIERS;
    private static final List<String> STANDARD = List.of("items", "advancements", "challenge", "simplified");
    private static final Map<String, String> LABELS = Map.of("items", "Предметы", "advancements", "Достижения",
        "challenge", "Испытания", "simplified", "Наборы");

    /** The reflective view of one Bingo server scope. Rebuilt when Bingo starts a new scope. */
    private record Link(Object data, Object cardService, Object tagExpansion, Method getTierLists, Method setTierLists,
                        Method getObjectives, Method expandTags, Method filter, Method entryItem, Class<?> function1) {}

    private record Resolved(Component name, String icon) {}

    private static Link link;
    /** Whatever Bingo loaded last, untouched. */
    private static Map<?, ?> source;
    /** The same lists with tags expanded to item ids. Built on demand. */
    private static Map<String, Object> expanded;
    /** The map this class put into Bingo (or the source map when nothing is switched off). */
    private static Map<?, ?> installed;
    private static Set<String> installedFor = Set.of();
    private static Map<String, String> installedMoves = Map.of();
    private static List<Object> installedVariety = List.of();
    private static String lastGame = "";
    private static final Map<String, Resolved> NAMES = new java.util.HashMap<>();
    private static boolean supportedHooked;
    private static boolean failureLogged;

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> refresh(server, true));
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> refresh(server, true));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> reset());
        // Catches replacements that do not go through a datapack reload (Bingo data commands, other mods).
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 == 0) {
                refresh(server, false);
                trackGames(server);
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.PoolRequest.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            respond(player, payload.category(), payload.tier(), "");
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.PoolSetting.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            String message = setting(player.level().getServer(), payload);
            QuestAdmin.acknowledge(player);
            respond(player, payload.category(), payload.tier(), message);
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.PoolEdit.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            String message = edit(player.level().getServer(), payload);
            QuestAdmin.acknowledge(player);
            respond(player, payload.category(), payload.tier(), message);
        });
    }

    private static void reset() {
        link = null;
        source = null;
        expanded = null;
        installed = null;
        installedFor = Set.of();
        installedMoves = Map.of();
        installedVariety = List.of();
        lastGame = "";
        supportedHooked = false;
        NAMES.clear();
    }

    // ---------------------------------------------------------------- Bingo access

    private static Link connect() {
        if (!FabricLoader.getInstance().isModLoaded(BingoRoundSource.MOD_ID)) return null;
        try {
            Object api = Class.forName("me.jfenn.bingo.api.BingoApi").getMethod("getINSTANCE").invoke(null);
            if (api == null) return null;
            Object cardService = field(field(api, "cards"), "cardService");
            Object data = field(cardService, "data");
            Object tagExpansion = field(cardService, "tagExpansionService");
            if (link != null && link.data == data) return link;
            Class<?> config = Class.forName("me.jfenn.bingo.common.card.tierlist.TierListConfig");
            Class<?> function1 = Class.forName("kotlin.jvm.functions.Function1");
            return new Link(data, cardService, tagExpansion, data.getClass().getMethod("getTierLists"),
                data.getClass().getMethod("setTierLists", Map.class), data.getClass().getMethod("getObjectives"),
                config.getMethod("expandTags$me_jfenn_common_bingo_common", tagExpansion.getClass()),
                config.getMethod("filter", function1),
                Class.forName("me.jfenn.bingo.common.card.tierlist.TierListEntry").getMethod("getItem"), function1);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (!failureLogged) QuestsMod.LOG.warn("Bingo tier lists are not readable, the objective pool window is off", failure);
            failureLogged = true;
            return null;
        }
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(owner);
            } catch (NoSuchFieldException next) {
                // look in the superclass
            }
        }
        throw new NoSuchFieldException(owner.getClass().getName() + "." + name);
    }

    /**
     * Makes Bingo's live tier lists match the switches. Cheap when nothing changed: it compares map identities.
     * Called after reloads, every second, and after each edit.
     */
    static synchronized void refresh(MinecraftServer server, boolean forced) {
        Link now = connect();
        if (now == null) return;
        try {
            if (link == null || link.data != now.data) {
                reset();
                link = now;
            }
            Map<?, ?> live = (Map<?, ?>) link.getTierLists.invoke(link.data);
            if (live != installed) {
                // Bingo replaced its lists: this is new data, start from it.
                if (!QuestAdmin.disabledObjectives().isEmpty() || !QuestAdmin.tierOverrides().isEmpty()) {
                    QuestsMod.LOG.info("Bingo tier lists were (re)loaded, applying {} switched-off objectives and {} tier moves",
                        QuestAdmin.disabledObjectives().size(), QuestAdmin.tierOverrides().size());
                }
                source = live;
                expanded = null;
                installed = null;
                NAMES.clear();
            } else if (!forced && installedFor.equals(QuestAdmin.disabledObjectives())
                    && installedMoves.equals(QuestAdmin.tierOverrides()) && installedVariety.equals(varietyKey())) {
                return;
            }
            hookSupportedIds();
            install();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (!failureLogged) QuestsMod.LOG.warn("Could not apply the switched-off Bingo objectives", failure);
            failureLogged = true;
        }
    }

    private static void install() throws ReflectiveOperationException {
        Set<String> disabled = QuestAdmin.disabledObjectives();
        Map<String, String> moves = QuestAdmin.tierOverrides();
        Map<?, ?> next;
        if (disabled.isEmpty() && moves.isEmpty()) {
            next = source;
        } else {
            var changed = new LinkedHashMap<String, Object>();
            Object keep = keepEnabled(disabled);
            for (var entry : expanded().entrySet()) {
                Object config = moved(entry.getValue(), entry.getKey(), moves);
                changed.put(entry.getKey(), disabled.isEmpty() ? config : link.filter.invoke(config, keep));
            }
            next = changed;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> base = (Map<String, Object>) next;
        if (varietyActive()) next = new PoolMap(base);
        if (next != source) link.setTierLists.invoke(link.data, next);
        else if (link.getTierLists.invoke(link.data) != source) link.setTierLists.invoke(link.data, source);
        installed = (Map<?, ?>) link.getTierLists.invoke(link.data);
        installedFor = disabled;
        installedMoves = moves;
        installedVariety = varietyKey();
    }

    // ---------------------------------------------------------------- variety between matches

    /** Weight of the previous matches: 1.0 = as usual. Index 0 is the last match. */
    static double weight(int strength, int matchesAgo) {
        double base = switch (strength) { case 1 -> .4; case 2 -> .15; default -> 1.0; };
        double[] fade = {1, .7, .35};
        return 1 - (1 - base) * fade[Math.min(matchesAgo, fade.length - 1)];
    }

    private static boolean varietyActive() {
        return QuestAdmin.repeatStrength() > 0 && !QuestAdmin.recentObjectives().isEmpty();
    }

    private static List<Object> varietyKey() {
        return varietyActive() ? List.of(QuestAdmin.recentObjectives(), QuestAdmin.repeatStrength()) : List.of();
    }

    /** Weight per id over the recent matches (the lowest wins when an id was in several). */
    static Map<String, Double> recentWeights() {
        var weights = new HashMap<String, Double>();
        var history = QuestAdmin.recentObjectives();
        for (int ago = 0; ago < history.size() && ago < AdminWire.POOL_HISTORY; ago++) {
            double w = weight(QuestAdmin.repeatStrength(), ago);
            for (String id : history.get(ago)) weights.merge(id, w, Math::min);
        }
        return weights;
    }

    /** How many matches ago an id was used (1 = last match), 0 when it is not in the history. */
    private static int matchesAgo(String id) {
        var history = QuestAdmin.recentObjectives();
        for (int ago = 0; ago < history.size() && ago < AdminWire.POOL_HISTORY; ago++) if (history.get(ago).contains(id)) return ago + 1;
        return 0;
    }

    /** The largest number of objectives any card in the options takes from each tier. */
    private static int[] tierNeeds() {
        int[] needs = {25, 25, 25, 25, 25};
        try {
            Object options = field(link.cardService, "options");
            var cards = (List<?>) options.getClass().getMethod("getCards").invoke(options);
            int[] max = new int[TIERS.size()];
            for (Object card : cards) {
                var spread = (List<?>) card.getClass().getMethod("getItemDistribution").invoke(card);
                for (int i = 0; i < Math.min(spread.size(), max.length); i++) max[i] = Math.max(max[i], (Integer) spread.get(i));
            }
            return max;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return needs;
        }
    }

    /** What the last draw of PoolMap left out. Bingo would otherwise take those ids back as "uncategorized". */
    private static volatile Set<String> lastDropped = Set.of();

    private static boolean generating() {
        return StackWalker.getInstance().walk(frames -> frames.limit(14).anyMatch(frame ->
            frame.getClassName().equals("me.jfenn.bingo.common.card.CardService")
                && (frame.getMethodName().equals("assembleTierList") || frame.getMethodName().equals("getTierLists"))));
    }

    /**
     * The live tier list map while variety is on. Reads made while Bingo generates a card get lists from which each
     * recently used objective was left out with probability 1 - weight, so it is picked less often. Every read is a
     * fresh draw, nothing is stored, and any other reader sees the full lists. Tiers keep enough objectives for the
     * card's tier spread, and a list never drops below a card's 25 objectives.
     */
    private static final class PoolMap extends java.util.AbstractMap<String, Object> {
        private final Map<String, Object> base;

        PoolMap(Map<String, Object> base) { this.base = base; }

        private Map<String, Object> view() {
            if (!generating()) return base;
            try {
                return sample();
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return base;
            }
        }

        @Override public Set<Map.Entry<String, Object>> entrySet() { return view().entrySet(); }
        @Override public Object get(Object key) { return view().get(key); }
        @Override public boolean containsKey(Object key) { return base.containsKey(key); }
        @Override public int size() { return base.size(); }
        @Override public boolean isEmpty() { return base.isEmpty(); }
        @Override public Set<String> keySet() { return base.keySet(); }

        private Map<String, Object> sample() throws ReflectiveOperationException {
            var weights = recentWeights();
            var random = java.util.concurrent.ThreadLocalRandom.current();
            var leftOut = new HashSet<String>();
            for (var entry : weights.entrySet()) if (random.nextDouble() >= entry.getValue()) leftOut.add(entry.getKey());
            if (leftOut.isEmpty()) return base;
            int[] needs = tierNeeds();
            var result = new LinkedHashMap<String, Object>();
            var allDropped = new HashSet<String>();
            for (var entry : base.entrySet()) {
                Object config = entry.getValue();
                var drop = new HashSet<String>();
                int listTotal = 0;
                var tiers = new ArrayList<List<String>>();
                for (String tier : TIERS) {
                    var ids = tier(config, tier);
                    tiers.add(ids);
                    listTotal += ids.size();
                }
                int listBudget = Math.max(0, listTotal - MIN_POOL);
                for (int t = 0; t < tiers.size() && listBudget > 0; t++) {
                    var ids = tiers.get(t);
                    int budget = Math.min(listBudget, Math.max(0, ids.size() - Math.max(needs[t] + 2, 1)));
                    var candidates = new ArrayList<String>();
                    for (String id : ids) if (leftOut.contains(id)) candidates.add(id);
                    java.util.Collections.shuffle(candidates, random);
                    for (int i = 0; i < Math.min(budget, candidates.size()); i++) {
                        drop.add(candidates.get(i));
                        listBudget--;
                    }
                }
                allDropped.addAll(drop);
                result.put(entry.getKey(), drop.isEmpty() ? config : link.filter.invoke(config, keepEnabled(drop)));
            }
            lastDropped = allDropped;
            return result;
        }
    }

    /** Records the card(s) of a game that has actually started (not lobby re-rolls). */
    static void trackGames(MinecraftServer server) {
        if (link == null) return;
        try {
            Object api = Class.forName("me.jfenn.bingo.api.BingoApi").getMethod("getINSTANCE").invoke(null);
            if (api == null) return;
            Object game = api.getClass().getMethod("getGame").invoke(api);
            Object state = game.getClass().getMethod("getState").invoke(game);
            if (!state.toString().equalsIgnoreCase("PLAYING")) {
                lastGame = "";
                return;
            }
            String id = String.valueOf(game.getClass().getMethod("getId").invoke(game));
            if (id.equals(lastGame)) return;
            lastGame = id;
            var ids = new java.util.LinkedHashSet<String>();
            Object bingoState = field(api, "state");
            List<?> cards = (List<?>) bingoState.getClass().getMethod("getCards$me_jfenn_common_bingo_common").invoke(bingoState);
            for (Object card : cards) {
                for (Object entry : (List<?>) card.getClass().getMethod("getEntries").invoke(card)) {
                    ids.add(bare((String) entry.getClass().getMethod("getObjectiveId").invoke(entry)));
                }
            }
            recordMatch(server, new ArrayList<>(ids));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (!failureLogged) QuestsMod.LOG.warn("Could not read the started Bingo game for the repeat history", failure);
            failureLogged = true;
        }
    }

    /** Objective ids as they are in the tier lists ("item!minecraft:coal" becomes "minecraft:coal"). */
    static String bare(String objectiveId) {
        int bang = objectiveId.indexOf('!');
        return bang >= 0 ? objectiveId.substring(bang + 1) : objectiveId;
    }

    /** Puts the objectives of a started match at the front of the history. */
    static synchronized void recordMatch(MinecraftServer server, List<String> ids) {
        if (ids.isEmpty()) return;
        var history = new ArrayList<List<String>>(QuestAdmin.recentObjectives());
        if (!history.isEmpty() && new HashSet<>(history.getFirst()).equals(new HashSet<>(ids))) return;
        history.addFirst(List.copyOf(ids));
        while (history.size() > AdminWire.POOL_HISTORY) history.removeLast();
        if (QuestAdmin.setVariety(history, QuestAdmin.repeatStrength())) {
            QuestsMod.LOG.info("Bingo repeat history: recorded a started match with {} objectives", ids.size());
            refresh(server, true);
        }
    }

    static String setting(MinecraftServer server, AdminWire.PoolSetting setting) {
        if (setting.key().equals(AdminWire.POOL_SETTING_REPEAT)) {
            if (setting.value() < 0 || setting.value() > 2) return "Неизвестная сила повторов";
            if (!QuestAdmin.setVariety(QuestAdmin.recentObjectives(), setting.value())) return "Не удалось сохранить настройки";
            refresh(server, true);
            return switch (setting.value()) {
                case 0 -> "Повторы цели из прошлых матчей: как обычно";
                case 1 -> "Цели из прошлых матчей будут выпадать реже";
                default -> "Цели из прошлых матчей будут выпадать намного реже";
            } + ". Со следующей карточки.";
        }
        if (setting.key().equals(AdminWire.POOL_SETTING_RESET_HISTORY)) {
            if (QuestAdmin.recentObjectives().isEmpty()) return "История повторов уже пуста";
            if (!QuestAdmin.setVariety(List.of(), QuestAdmin.repeatStrength())) return "Не удалось сохранить настройки";
            refresh(server, true);
            return "История повторов сброшена";
        }
        return "Неизвестная настройка";
    }

    private static String moveKey(String category, String id) { return category + "|" + id; }

    /** The moves of one list as id to target tier. */
    private static Map<String, String> movesOf(String category, Map<String, String> moves) {
        var result = new HashMap<String, String>();
        String prefix = category + "|";
        for (var entry : moves.entrySet()) {
            if (entry.getKey().startsWith(prefix) && TIERS.contains(entry.getValue())) result.put(entry.getKey().substring(prefix.length()), entry.getValue());
        }
        return result;
    }

    /** A copy of the list with the moved entries taken out of their tier and put into the target tier. */
    private static Object moved(Object config, String category, Map<String, String> moves) throws ReflectiveOperationException {
        var wanted = movesOf(category, moves);
        if (wanted.isEmpty()) return config;
        var kept = new LinkedHashMap<String, Set<Object>>();
        var incoming = new LinkedHashMap<String, Set<Object>>();
        for (String tier : TIERS) {
            kept.put(tier, new java.util.LinkedHashSet<>());
            incoming.put(tier, new java.util.LinkedHashSet<>());
        }
        for (String tier : TIERS) {
            for (Object entry : (Iterable<?>) config.getClass().getMethod("get" + tier).invoke(config)) {
                String target = wanted.get((String) link.entryItem.invoke(entry));
                if (target == null || target.equals(tier)) kept.get(tier).add(entry);
                else incoming.get(target).add(entry);
            }
        }
        var sets = new ArrayList<Object>();
        for (String tier : TIERS) {
            var all = new java.util.LinkedHashSet<>(kept.get(tier));
            all.addAll(incoming.get(tier));
            sets.add(all);
        }
        Method copy = config.getClass().getMethod("copy", boolean.class, Set.class, Set.class, Set.class, Set.class, Set.class,
            Set.class, List.class);
        return copy.invoke(config, config.getClass().getMethod("getReplace").invoke(config),
            config.getClass().getMethod("getValues").invoke(config), sets.get(0), sets.get(1), sets.get(2), sets.get(3),
            sets.get(4), config.getClass().getMethod("getGroups").invoke(config));
    }

    /** Where every id of a list originally is, tier by tier. */
    private static Map<String, String> origin(String category) throws ReflectiveOperationException {
        var result = new HashMap<String, String>();
        for (String tier : TIERS) for (String id : tier(expanded().get(category), tier)) result.putIfAbsent(id, tier);
        return result;
    }

    /** Ids per tier after the moves, sorted. */
    private static Map<String, List<String>> effective(String category, Map<String, String> moves) throws ReflectiveOperationException {
        var wanted = movesOf(category, moves);
        var result = new LinkedHashMap<String, List<String>>();
        for (String tier : TIERS) result.put(tier, new ArrayList<>());
        for (String tier : TIERS) {
            for (String id : tier(expanded().get(category), tier)) {
                String target = wanted.get(id);
                result.get(target == null ? tier : target).add(id);
            }
        }
        for (var ids : result.values()) ids.sort(Comparator.naturalOrder());
        return result;
    }

    private static Object keepEnabled(Set<String> disabled) {
        InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
            case "invoke" -> {
                try {
                    yield !disabled.contains((String) link.entryItem.invoke(args[0]));
                } catch (ReflectiveOperationException failure) {
                    yield true;
                }
            }
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> "keepEnabled";
        };
        return Proxy.newProxyInstance(link.function1.getClassLoader(), new Class<?>[]{link.function1}, handler);
    }

    /** Tier lists with every tag replaced by the items in it, so single items of a tag can be switched off. */
    private static Map<String, Object> expanded() throws ReflectiveOperationException {
        if (expanded == null) {
            var result = new LinkedHashMap<String, Object>();
            for (var entry : source.entrySet()) {
                result.put((String) entry.getKey(), link.expandTags.invoke(entry.getValue(), link.tagExpansion));
            }
            expanded = result;
        }
        return expanded;
    }

    /**
     * Bingo's "uncategorized" pool is everything it knows minus the tier lists, so a switched-off objective would
     * move there. Take the switches out of that set as well.
     */
    private static void hookSupportedIds() {
        if (supportedHooked) return;
        supportedHooked = true;
        try {
            Field holder = null;
            for (Class<?> type = link.cardService.getClass(); type != null && holder == null; type = type.getSuperclass()) {
                try {
                    holder = type.getDeclaredField("supportedObjectiveIds");
                } catch (NoSuchFieldException next) {
                    // look in the superclass
                }
            }
            if (holder == null) return;
            holder.setAccessible(true);
            Object original = holder.get(link.cardService);
            Method get = original.getClass().getMethod("get", Object.class);
            InvocationHandler handler = (proxy, method, args) -> {
                if (!method.getName().equals("invoke")) return method.getName().equals("hashCode") ? System.identityHashCode(proxy)
                    : method.getName().equals("equals") ? proxy == args[0] : "supportedWithoutSwitchedOff";
                var ids = (Set<?>) get.invoke(original, args[0]);
                var disabled = QuestAdmin.disabledObjectives();
                var drawn = lastDropped.isEmpty() || !varietyActive() || !generating() ? Set.<String>of() : lastDropped;
                if (disabled.isEmpty() && drawn.isEmpty()) return ids;
                var rest = new HashSet<Object>(ids);
                rest.removeAll(disabled);
                rest.removeAll(drawn);
                return rest;
            };
            Object getter = Proxy.newProxyInstance(link.function1.getClassLoader(), new Class<?>[]{link.function1}, handler);
            Object wrapped = original.getClass().getConstructor(Duration.class, link.function1).newInstance(Duration.ZERO, getter);
            holder.set(link.cardService, wrapped);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            QuestsMod.LOG.warn("Could not hook the uncategorized Bingo pool, switched-off objectives may stay there", failure);
        }
    }

    // ---------------------------------------------------------------- reading the pool

    /** Entries of one tier as {@code id}, in a stable order. Empty when the list or tier does not exist. */
    private static List<String> tier(Object config, String tier) throws ReflectiveOperationException {
        Method getter = config.getClass().getMethod("get" + tier);
        var ids = new ArrayList<String>();
        for (Object entry : (Iterable<?>) getter.invoke(config)) ids.add((String) link.entryItem.invoke(entry));
        ids.sort(Comparator.naturalOrder());
        return ids;
    }

    private static List<String> categoryIds() throws ReflectiveOperationException {
        var all = new ArrayList<String>();
        for (String id : STANDARD) if (expanded().containsKey(id)) all.add(id);
        var extra = new TreeMap<String, Object>(expanded());
        for (String id : extra.keySet()) if (!all.contains(id)) all.add(id);
        var populated = new ArrayList<String>();
        for (String id : all) {
            for (String tier : TIERS) {
                if (!tier(expanded().get(id), tier).isEmpty()) {
                    populated.add(id);
                    break;
                }
            }
        }
        all = populated;
        return all;
    }

    private static String label(String category) { return LABELS.getOrDefault(category, category); }

    /** Counters for every list. The sets are parameters so that an edit can be checked before it is saved. */
    private static List<AdminWire.PoolCategory> categories(Set<String> disabled, Map<String, String> moves) throws ReflectiveOperationException {
        var result = new ArrayList<AdminWire.PoolCategory>();
        for (String id : categoryIds()) {
            var enabled = new ArrayList<Integer>();
            var total = new ArrayList<Integer>();
            var tiers = effective(id, moves);
            for (String tier : TIERS) {
                var ids = tiers.get(tier);
                total.add(ids.size());
                enabled.add((int) ids.stream().filter(entry -> !disabled.contains(entry)).count());
            }
            result.add(new AdminWire.PoolCategory(id, label(id), List.copyOf(enabled), List.copyOf(total)));
        }
        return result;
    }

    // ---------------------------------------------------------------- names and icons

    private static Resolved resolve(MinecraftServer server, String id) {
        return NAMES.computeIfAbsent(id, key -> {
            try {
                return describe(server, key);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return new Resolved(Component.literal(pretty(key)), "minecraft:barrier");
            }
        });
    }

    private static Resolved describe(MinecraftServer server, String id) throws ReflectiveOperationException {
        Object data = ((Map<?, ?>) link.getObjectives.invoke(link.data)).get(id);
        if (data != null) return describeObjective(server, id, data);
        Identifier key = Identifier.tryParse(id);
        if (key != null && BuiltInRegistries.ITEM.containsKey(key)) {
            var item = BuiltInRegistries.ITEM.getValue(key);
            return new Resolved(item.getName(new ItemStack(item)), id);
        }
        var advancement = key == null ? null : advancement(server, key);
        if (advancement != null) return advancement;
        return new Resolved(Component.literal(pretty(id)), "minecraft:barrier");
    }

    private static Resolved advancement(MinecraftServer server, Identifier key) {
        var holder = server.getAdvancements().get(key);
        if (holder == null || holder.value().display().isEmpty()) return null;
        var display = holder.value().display().get();
        var icon = BuiltInRegistries.ITEM.getKey(display.icon().create().getItem()).toString();
        return new Resolved(display.title(), icon);
    }

    private static Resolved describeObjective(MinecraftServer server, String id, Object data) throws ReflectiveOperationException {
        var resolved = describeData(server, data, 0);
        Component name = resolved.name();
        if (name == null) name = Component.literal(pretty(id));
        return new Resolved(name, validIcon(resolved.icon()));
    }

    /** Name and icon of one objective definition. The name may be null when nothing sensible is known. */
    private static Resolved describeData(MinecraftServer server, Object data, int depth) throws ReflectiveOperationException {
        Object display = data.getClass().getMethod("getDisplay").invoke(data);
        Object jsonName = display == null ? null : display.getClass().getMethod("getName").invoke(display);
        String icon = display == null ? null : (String) display.getClass().getMethod("getItem").invoke(display);
        String kind = data.getClass().getSimpleName();
        Component name = null;
        if (jsonName != null) {
            String json = jsonName.toString();
            if (kind.equals("Stats")) {
                String min = range(data.getClass().getMethod("getMin").invoke(data));
                String max = range(data.getClass().getMethod("getMax").invoke(data));
                json = json.replace("%min%", min).replace("%max%", max);
            } else if (kind.equals("Item")) {
                json = json.replace("%count%", range(data.getClass().getMethod("getCount").invoke(data)));
            }
            name = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).result().orElse(null);
        }
        switch (kind) {
            case "Item" -> {
                String itemId = (String) data.getClass().getMethod("getItem").invoke(data);
                Identifier key = Identifier.tryParse(itemId);
                if (key != null && BuiltInRegistries.ITEM.containsKey(key)) {
                    var item = BuiltInRegistries.ITEM.getValue(key);
                    if (name == null) {
                        String amount = range(data.getClass().getMethod("getCount").invoke(data));
                        name = Component.empty().append(item.getName(new ItemStack(item)))
                            .append(Component.literal(amount.isEmpty() ? "" : " ×" + amount));
                    }
                    if (icon == null) icon = itemId;
                }
            }
            case "Advancement" -> {
                Identifier key = Identifier.tryParse((String) data.getClass().getMethod("getAdvancement").invoke(data));
                var advancement = key == null ? null : advancement(server, key);
                if (advancement != null) {
                    if (name == null) name = advancement.name();
                    if (icon == null) icon = advancement.icon();
                }
            }
            case "Stats" -> {
                String type = (String) data.getClass().getMethod("getStatType").invoke(data);
                String stat = (String) data.getClass().getMethod("getStatName").invoke(data);
                Identifier statKey = Identifier.tryParse(stat);
                if (name == null && statKey != null) name = statName(type, statKey, data);
                if (icon == null && statKey != null) icon = statIcon(type, statKey);
            }
            case "Inverse" -> {
                var inner = reference(server, data.getClass().getMethod("getObjective").invoke(data), depth);
                if (inner != null) {
                    if (name == null && inner.name() != null) {
                        name = Component.translatableWithFallback("bingo.objective.inverse", "Never get %s", inner.name());
                    }
                    if (icon == null) icon = inner.icon();
                }
            }
            case "AllOf", "OneOf", "SomeOf" -> {
                var parts = new ArrayList<Resolved>();
                for (Object reference : (Iterable<?>) data.getClass().getMethod("getObjectives").invoke(data)) {
                    var inner = reference(server, reference, depth);
                    if (inner != null) parts.add(inner);
                }
                if (icon == null) icon = parts.stream().map(Resolved::icon).filter(i -> i != null && !i.equals("minecraft:barrier")).findFirst().orElse(null);
                if (name == null && !parts.isEmpty()) {
                    var list = Component.empty();
                    for (int i = 0; i < Math.min(3, parts.size()); i++) {
                        if (i > 0) list.append(Component.literal(", "));
                        list.append(parts.get(i).name() == null ? Component.literal("?") : parts.get(i).name());
                    }
                    if (parts.size() > 3) list.append(Component.literal("…"));
                    String key = kind.equals("AllOf") ? "all_of" : "one_of";
                    name = kind.equals("SomeOf") ? Component.translatableWithFallback("bingo.objective.some_of", "%s of: %s",
                        Component.literal("…"), list) : Component.translatableWithFallback("bingo.objective." + key,
                        kind.equals("AllOf") ? "All of: %s" : "One of: %s", list);
                }
            }
            default -> { }
        }
        return new Resolved(name, icon);
    }

    private static Resolved reference(MinecraftServer server, Object reference, int depth) throws ReflectiveOperationException {
        if (depth > 3 || reference == null) return null;
        if (reference.getClass().getSimpleName().equals("Id")) {
            String id = (String) reference.getClass().getMethod("getId").invoke(reference);
            Object data = ((Map<?, ?>) link.getObjectives.invoke(link.data)).get(id);
            return data == null ? describe(server, id) : describeData(server, data, depth + 1);
        }
        return describeData(server, reference.getClass().getMethod("getData").invoke(reference), depth + 1);
    }

    private static Component statName(String type, Identifier stat, Object data) throws ReflectiveOperationException {
        Component base;
        if (type.equals("minecraft:custom")) {
            base = Component.translatable("stat." + stat.getNamespace() + "." + stat.getPath().replace('/', '.'));
        } else {
            Component object;
            if (BuiltInRegistries.ITEM.containsKey(stat)) {
                var item = BuiltInRegistries.ITEM.getValue(stat);
                object = item.getName(new ItemStack(item));
            } else if (BuiltInRegistries.ENTITY_TYPE.containsKey(stat)) {
                object = BuiltInRegistries.ENTITY_TYPE.getValue(stat).getDescription();
            } else {
                object = Component.literal(pretty(stat.getPath()));
            }
            Identifier typeKey = Identifier.tryParse(type);
            base = Component.empty().append(typeKey == null ? Component.literal(pretty(type))
                : Component.translatable("stat_type." + typeKey.getNamespace() + "." + typeKey.getPath())).append(": ").append(object);
        }
        String min = range(data.getClass().getMethod("getMin").invoke(data));
        return min.equals("1") || min.equals("0") || min.isEmpty() ? base : Component.empty().append(base).append(": " + min);
    }

    private static String statIcon(String type, Identifier stat) {
        if (type.equals("minecraft:killed") || type.equals("minecraft:killed_by")) {
            Identifier egg = Identifier.tryParse(stat.getNamespace() + ":" + stat.getPath() + "_spawn_egg");
            return egg != null && BuiltInRegistries.ITEM.containsKey(egg) ? egg.toString() : null;
        }
        return BuiltInRegistries.ITEM.containsKey(stat) ? stat.toString() : null;
    }

    private static String validIcon(String icon) {
        Identifier key = icon == null ? null : Identifier.tryParse(icon);
        return key == null || !BuiltInRegistries.ITEM.containsKey(key) ? "minecraft:paper" : icon;
    }

    /** "id tail with spaces", never the namespaced id. */
    private static String pretty(String id) {
        String tail = id.substring(Math.max(id.lastIndexOf('/'), id.lastIndexOf(':')) + 1).replace('_', ' ').strip();
        return tail.isEmpty() ? id : Character.toUpperCase(tail.charAt(0)) + tail.substring(1);
    }

    /** "4–16" for a random amount, "8" for a fixed one, empty when unknown. */
    private static String range(Object provider) throws ReflectiveOperationException {
        if (provider == null) return "";
        String type = provider.getClass().getSimpleName();
        if (type.equals("Random")) {
            return provider.getClass().getMethod("getMin").invoke(provider) + "–" + provider.getClass().getMethod("getMax").invoke(provider);
        }
        if (type.equals("Constant")) return String.valueOf(provider.getClass().getMethod("getValue").invoke(provider));
        if (type.equals("Options")) {
            var options = (List<?>) provider.getClass().getMethod("getOptions").invoke(provider);
            if (options.isEmpty()) return "";
            int low = options.stream().mapToInt(o -> (Integer) o).min().getAsInt();
            int high = options.stream().mapToInt(o -> (Integer) o).max().getAsInt();
            return low == high ? String.valueOf(low) : low + "–" + high;
        }
        return "";
    }

    // ---------------------------------------------------------------- operator requests

    /** Applies one edit and returns the message for the operator. */
    static String edit(MinecraftServer server, AdminWire.PoolEdit edit) {
        refresh(server, false);
        if (link == null) return "";
        try {
            var config = expanded().get(edit.category());
            if (config == null || !TIERS.contains(edit.tier())) return "Такого списка нет";
            var shown = effective(edit.category(), QuestAdmin.tierOverrides()).get(edit.tier());
            var disabled = new HashSet<>(QuestAdmin.disabledObjectives());
            var moves = new HashMap<>(QuestAdmin.tierOverrides());
            String done;
            if (!edit.move().isEmpty()) {
                done = move(edit, config, shown, moves);
                if (done.startsWith("!")) return done.substring(1);
            } else if (edit.id().isEmpty()) {
                if (!edit.enabled()) return "Отключать весь тир сразу нельзя";
                if (!disabled.removeAll(shown)) return "В этом тире всё уже включено";
                done = "Все цели тира включены";
            } else {
                if (!shown.contains(edit.id())) return "Этой цели нет в выбранном тире";
                if (edit.enabled() ? !disabled.remove(edit.id()) : !disabled.add(edit.id())) {
                    return edit.enabled() ? "Цель уже включена" : "Цель уже отключена";
                }
                done = edit.enabled() ? "Цель включена" : "Цель отключена";
            }
            var problem = problem(disabled, moves);
            if (problem != null) return problem;
            if (!QuestAdmin.setPoolSettings(disabled, moves)) return "Не удалось сохранить настройки";
            refresh(server, true);
            return done + ". Состав изменится со следующей карточки.";
        } catch (ReflectiveOperationException | RuntimeException failure) {
            QuestsMod.LOG.warn("Bingo pool edit failed", failure);
            return "Не удалось изменить пул Бинго";
        }
    }

    /** Changes {@code moves} for a move or reset request. A leading "!" in the answer marks a refusal. */
    private static String move(AdminWire.PoolEdit edit, Object config, List<String> shown, Map<String, String> moves)
            throws ReflectiveOperationException {
        String category = edit.category();
        if (edit.move().equals(AdminWire.POOL_RESET_MOVE)) {
            if (edit.id().isEmpty()) {
                int before = moves.size();
                movesOf(category, moves).entrySet().stream().filter(e -> e.getValue().equals(edit.tier()))
                    .forEach(e -> moves.remove(moveKey(category, e.getKey())));
                return moves.size() == before ? "!В этом тире нет перенесённых целей" : "Переносы в тире сброшены";
            }
            if (moves.remove(moveKey(category, edit.id())) == null) return "!Эта цель не перенесена";
            return "Перенос сброшен";
        }
        if (!TIERS.contains(edit.move())) return "!Неизвестный тир";
        if (edit.id().isEmpty() || !shown.contains(edit.id())) return "!Этой цели нет в выбранном тире";
        if (edit.move().equals(edit.tier())) return "!Цель уже в этом тире";
        String home = origin(category).get(edit.id());
        if (home == null) return "!Этой цели нет в списке";
        if (edit.move().equals(home)) moves.remove(moveKey(category, edit.id()));
        else moves.put(moveKey(category, edit.id()), edit.move());
        return "Цель перенесена в тир " + edit.move();
    }

    /**
     * A message when the next state would leave a tier empty or a list or the whole pool shorter than a card, unless the
     * pool already was that way before the edit. Null when the change is fine.
     */
    static String problem(Set<String> disabled, Map<String, String> moves) throws ReflectiveOperationException {
        var before = problems(QuestAdmin.disabledObjectives(), QuestAdmin.tierOverrides());
        for (String text : problems(disabled, moves)) if (!before.contains(text)) return text;
        return null;
    }

    private static Set<String> problems(Set<String> disabled, Map<String, String> moves) throws ReflectiveOperationException {
        var found = new java.util.LinkedHashSet<String>();
        var everything = new HashSet<String>();
        var enabledEverything = new HashSet<String>();
        for (var category : categories(disabled, moves)) {
            int enabled = 0;
            int total = 0;
            for (int tier = 0; tier < TIERS.size(); tier++) {
                int originalTotal = tier(expanded().get(category.id()), TIERS.get(tier)).size();
                int tierEnabled = category.enabled().get(tier);
                enabled += tierEnabled;
                total += category.total().get(tier);
                if (originalTotal > 0 && tierEnabled == 0) {
                    found.add("В списке «" + category.label() + "» тир " + TIERS.get(tier) + " остался бы пустым");
                }
            }
            if (total >= MIN_POOL && enabled < MIN_POOL) {
                found.add("В списке «" + category.label() + "» должно остаться минимум " + MIN_POOL + " целей");
            }
            for (String tier : TIERS) {
                for (String id : tier(expanded().get(category.id()), tier)) {
                    everything.add(id);
                    if (!disabled.contains(id)) enabledEverything.add(id);
                }
            }
        }
        if (everything.size() >= MIN_POOL && enabledEverything.size() < MIN_POOL) {
            found.add("Во всех списках вместе должно остаться минимум " + MIN_POOL + " целей");
        }
        return found;
    }

    private static void respond(ServerPlayer player, String category, String tier, String message) {
        if (!ServerPlayNetworking.canSend(player, AdminWire.PoolPage.TYPE)) return;
        ServerPlayNetworking.send(player, page(player.level().getServer(), category, tier, message));
    }

    /** The answer for one request: counters of every list and the rows of one tier. */
    static AdminWire.PoolPage page(MinecraftServer server, String category, String tier, String message) {
        refresh(server, false);
        if (link == null) {
            return new AdminWire.PoolPage("", "", List.of(), List.of(), false,
                "Бинго не загружен на сервере или его версия не поддерживается.");
        }
        try {
            var disabled = QuestAdmin.disabledObjectives();
            var moves = QuestAdmin.tierOverrides();
            var all = categories(disabled, moves);
            if (all.isEmpty()) {
                return new AdminWire.PoolPage("", "", all, List.of(), true, "В загруженных списках Бинго нет целей.");
            }
            var chosen = all.stream().filter(c -> c.id().equals(category)).findFirst().orElse(all.getFirst());
            int tierIndex = TIERS.indexOf(tier);
            if (tierIndex < 0 || chosen.total().get(tierIndex) == 0) {
                tierIndex = 0;
                while (tierIndex < TIERS.size() - 1 && chosen.total().get(tierIndex) == 0) tierIndex++;
            }
            var rows = new ArrayList<AdminWire.PoolEntry>();
            var home = origin(chosen.id());
            for (String id : effective(chosen.id(), moves).get(TIERS.get(tierIndex))) {
                if (rows.size() >= AdminWire.POOL_ROW_LIMIT) break;
                var shown = resolve(server, id);
                String from = home.getOrDefault(id, TIERS.get(tierIndex));
                rows.add(new AdminWire.PoolEntry(id, shown.name(), shown.icon(), !disabled.contains(id),
                    from.equals(TIERS.get(tierIndex)) ? "" : from, matchesAgo(id)));
            }
            return new AdminWire.PoolPage(chosen.id(), TIERS.get(tierIndex), all, rows, true, message, QuestAdmin.repeatStrength());
        } catch (ReflectiveOperationException | RuntimeException failure) {
            QuestsMod.LOG.warn("Could not read the Bingo objective pool", failure);
            return new AdminWire.PoolPage("", "", List.of(), List.of(), false,
                "Не удалось прочитать цели Бинго. Подробности в логе сервера.");
        }
    }

    /**
     * Bingo's display of one card objective, to be archived with the match. {@code objectiveId} is the Bingo objective
     * id (possibly "item!minecraft:coal"), {@code itemId} the registry id of the cell icon or empty. Null when Bingo is
     * not reachable.
     */
    static dev.minihub.questwire.ItogiData.Label label(MinecraftServer server, String objectiveId, String itemId) {
        refresh(server, false);
        if (link == null) return null;
        try {
            Resolved shown = null;
            for (String id : new String[] {bare(objectiveId), itemId}) {
                if (id == null || id.isEmpty()) continue;
                var found = resolve(server, id);
                shown = found;
                if (!found.icon().equals("minecraft:barrier")) break;
            }
            if (shown == null) return null;
            String name = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, shown.name()).result()
                .map(Object::toString).orElse(null);
            return new dev.minihub.questwire.ItogiData.Label(name, shown.icon().equals("minecraft:barrier") ? null : shown.icon());
        } catch (RuntimeException failure) {
            return null;
        }
    }

    /** For tests: every id of one list, in all tiers, enabled or not. */
    static List<String> allIds(String category) throws ReflectiveOperationException {
        var config = expanded().get(category);
        var ids = new ArrayList<String>();
        if (config != null) for (String tier : TIERS) ids.addAll(tier(config, tier));
        return ids;
    }

    private BingoObjectivePool() {}
}
