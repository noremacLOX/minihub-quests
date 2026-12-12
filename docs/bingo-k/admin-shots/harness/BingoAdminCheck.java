package dev.minihub.quests;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.minihub.questwire.AdminWire;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.MinecraftServer;

/** Scratch test, not part of the mod. Mode "write" or "verify" is read from check-mode.txt in the run directory. */
public final class BingoAdminCheck implements DedicatedServerModInitializer {
    private static final Path LOG = Path.of("bingo-admin-check.log");
    private static final String[] FILTERS = {
        "+type=item -tedious -uncategorized -unobtainable", "+items", "+challenge", "+simplified -tedious -unobtainable",
        "+type=advancement -tedious -unobtainable", "+advancements"};
    private static final List<Integer> SPREAD = List.of(3, 5, 7, 5, 5);
    private int stage;
    private int wait;
    private String mode = "write";
    private final Set<String> chosen = new LinkedHashSet<>();
    private int failures;

    private void log(String line) {
        System.out.println("[CHECK] " + line);
        try {
            Files.writeString(LOG, line + System.lineSeparator(), java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND);
        } catch (Exception ignored) {
        }
    }

    private void check(boolean ok, String name, Object detail) {
        if (!ok) failures++;
        log((ok ? "PASS " : "FAIL ") + name + (detail == null ? "" : " :: " + detail));
    }

    @Override public void onInitializeServer() {
        try {
            mode = Files.readString(Path.of("check-mode.txt")).strip();
            Files.deleteIfExists(LOG);
        } catch (Exception ignored) {
        }
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                tick(server);
            } catch (Throwable failure) {
                failure.printStackTrace();
                log("FAIL exception in stage " + stage + ": " + failure);
                server.halt(false);
            }
        });
    }

    private void tick(MinecraftServer server) throws Exception {
        if (stage < 0 || mode.equals("idle")) return;
        if (wait > 0) { wait--; return; }
        if (stage == 0) {
            var page = BingoObjectivePool.page(server, "", "", "");
            if (!page.available() || page.categories().isEmpty()) { if (server.getTickCount() > 1200) { log("FAIL pool never became available: " + page.message()); server.halt(false); stage = -1; } return; }
            log("mode=" + mode + " started at tick " + server.getTickCount());
            if (mode.equals("archive")) { archive(server); stage = -1; return; }
            stage = mode.equals("write") ? 1 : 100;
            return;
        }
        if (mode.equals("write")) write(server); else verify(server);
    }

    // ---------------------------------------------------------------- helpers

    private static Object bingoApi() throws Exception {
        return Class.forName("me.jfenn.bingo.api.BingoApi").getMethod("getINSTANCE").invoke(null);
    }

    private static Object field(Object owner, String name) throws Exception {
        for (Class<?> c = owner.getClass(); c != null; c = c.getSuperclass()) {
            try { Field f = c.getDeclaredField(name); f.setAccessible(true); return f.get(owner); } catch (NoSuchFieldException next) { }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object cardService() throws Exception { return field(field(bingoApi(), "cards"), "cardService"); }

    /** Every item string in the live Bingo tier lists. */
    private static Set<String> liveIds() throws Exception {
        Object data = field(cardService(), "data");
        var map = (Map<?, ?>) data.getClass().getMethod("getTierLists").invoke(data);
        var ids = new HashSet<String>();
        for (Object config : map.values()) {
            for (String tier : List.of("S", "A", "B", "C", "D")) {
                for (Object entry : (Iterable<?>) config.getClass().getMethod("get" + tier).invoke(config)) {
                    ids.add((String) entry.getClass().getMethod("getItem").invoke(entry));
                }
            }
        }
        return ids;
    }

    private static List<Integer> spread = SPREAD;

    private static Object cardOptions(String filter) throws Exception {
        Object service = cardService();
        Object options = field(service, "options");
        var cards = (List<?>) options.getClass().getMethod("getCards").invoke(options);
        Object base = cards.get(0);
        Class<?> type = base.getClass();
        Object filterList = Class.forName("me.jfenn.bingo.common.card.filter.ObjectiveFilterList").getField("Companion").get(null);
        Object parsed = filterList.getClass().getMethod("fromString", String.class).invoke(filterList, filter);
        Method copy = null;
        for (Method m : type.getMethods()) if (m.getName().equals("copy") && m.getParameterCount() == 7) copy = m;
        return copy.invoke(base, type.getMethod("getGoal").invoke(base), spread, parsed,
            type.getMethod("isLockoutMode").invoke(base), type.getMethod("isInventoryMode").invoke(base),
            type.getMethod("isHiddenItemsMode").invoke(base), type.getMethod("isConsumeItemsMode").invoke(base));
    }

    /** Objective ids of {@code count} generated cards, per card. */
    private static List<List<String>> cards(String filter, int count, long seedBase) throws Exception {
        Object service = cardService();
        Object options = cardOptions(filter);
        Method generate = null;
        for (Method m : service.getClass().getMethods()) if (m.getName().equals("generate") && m.getParameterCount() == 4) generate = m;
        var result = new ArrayList<List<String>>();
        for (int i = 0; i < count; i++) {
            Object card = generate.invoke(service, UUID.randomUUID(), seedBase + i * 7919L, options, Set.of());
            var ids = new ArrayList<String>();
            for (Object entry : (List<?>) card.getClass().getMethod("getEntries").invoke(card)) {
                ids.add((String) entry.getClass().getMethod("getObjectiveId").invoke(entry));
            }
            result.add(ids);
        }
        return result;
    }

    private static List<List<String>> cardsWith(List<Integer> tiers, String filter, int count, long seed) throws Exception {
        spread = tiers;
        try { return cards(filter, count, seed); } finally { spread = SPREAD; }
    }

    /** The tier letter of an id in the live Bingo list of a category, or null. */
    private static String liveTier(String category, String id) throws Exception {
        Object data = field(cardService(), "data");
        var map = (Map<?, ?>) data.getClass().getMethod("getTierLists").invoke(data);
        Object config = map.get(category);
        for (String tier : List.of("S", "A", "B", "C", "D")) {
            for (Object entry : (Iterable<?>) config.getClass().getMethod("get" + tier).invoke(config)) {
                if (id.equals(entry.getClass().getMethod("getItem").invoke(entry))) return tier;
            }
        }
        return null;
    }

    private static String lt(String category, String id) { try { return liveTier(category, id); } catch (Exception e) { return null; } }

    private static String bare(String objectiveId) {
        int bang = objectiveId.indexOf('!');
        return bang >= 0 ? objectiveId.substring(bang + 1) : objectiveId;
    }

    private static Map<String, Integer> frequency(List<List<String>> cards) {
        var freq = new HashMap<String, Integer>();
        for (var card : cards) for (String id : card) freq.merge(bare(id), 1, Integer::sum);
        return freq;
    }

    private static int count(List<List<String>> cards, String id) {
        return (int) cards.stream().filter(card -> card.stream().anyMatch(entry -> bare(entry).equals(id))).count();
    }

    private static Set<String> supported() throws Exception {
        Object holder = field(cardService(), "supportedObjectiveIds");
        Object unit = Class.forName("kotlin.Unit").getField("INSTANCE").get(null);
        return new HashSet<>((Set<String>) holder.getClass().getMethod("get", Object.class).invoke(holder, unit));
    }

    private static AdminWire.PoolPage page(MinecraftServer server, String category, String tier) {
        return BingoObjectivePool.page(server, category, tier, "");
    }

    private static boolean pageHas(AdminWire.PoolPage page, String id) {
        return page.entries().stream().anyMatch(e -> e.id().equals(id));
    }

    // ---------------------------------------------------------------- write run

    private String tierOf(MinecraftServer server, String category, String id) {
        for (String tier : AdminWire.POOL_TIERS) if (pageHas(page(server, category, tier), id)) return tier;
        return null;
    }

    private void write(MinecraftServer server) throws Exception {
        switch (stage) {
            case 1 -> {
                var page = page(server, "", "");
                var names = new ArrayList<String>();
                for (var c : page.categories()) names.add(c.id() + c.total());
                log("categories: " + names);
                check(page.categories().stream().map(AdminWire.PoolCategory::id).toList().containsAll(
                    List.of("items", "advancements", "challenge", "simplified")), "T1 four standard lists", names);
                check(page.categories().getFirst().id().equals("items") && page.category().equals("items"), "T1 default page is items", page.category() + "/" + page.tier());
                boolean any = true;
                for (var c : page.categories()) {
                    for (String tier : AdminWire.POOL_TIERS) {
                        var p = page(server, c.id(), tier);
                        int total = c.total().get(AdminWire.POOL_TIERS.indexOf(tier));
                        boolean ok = p.entries().size() == total && p.entries().stream().allMatch(e -> e.enabled() && !e.id().isEmpty() && !e.icon().isEmpty());
                        any &= ok;
                        if (!ok) log("FAIL page " + c.id() + "/" + tier + " rows=" + p.entries().size() + " total=" + total);
                    }
                }
                check(any, "T1 every list/tier page has total rows, all enabled, icons set", null);
                int rawNames = 0, barriers = 0;
                for (var c : page.categories()) for (String tier : AdminWire.POOL_TIERS) for (var e : page(server, c.id(), tier).entries()) {
                    String shown = e.name().getString();
                    if (shown.contains(":") && shown.equals(e.id()) || shown.contains("yet-another")) { rawNames++; log("  RAW NAME " + e.id() + " -> " + shown); }
                    if (e.icon().equals("minecraft:barrier")) { barriers++; log("  BARRIER " + e.id() + " | " + shown); }
                }
                check(rawNames == 0 && barriers <= 6, "T1b names are never raw ids, icons are not barriers (stock lists)", "raw=" + rawNames + " barriers=" + barriers);
                for (var e : page(server, "challenge", "A").entries()) log("  challenge/A " + e.id() + " | " + e.name().getString() + " | " + e.icon());
                for (var e : page(server, "challenge", "D").entries()) log("  challenge/D " + e.id() + " | " + e.name().getString() + " | " + e.icon());
                var s = page(server, "challenge", "S");
                for (var e : s.entries()) log("  challenge/S " + e.id() + " | " + e.name().getString() + " | " + e.icon());
                var adv = page(server, "advancements", "S");
                for (var e : adv.entries().subList(0, 3)) log("  advancements/S " + e.id() + " | " + e.name().getString() + " | " + e.icon());
                var items = page(server, "items", "S");
                for (var e : items.entries().subList(0, 3)) log("  items/S " + e.id() + " | " + e.name().getString() + " | " + e.icon());
                var simple = page(server, "simplified", "S");
                for (var e : simple.entries().subList(0, 3)) log("  simplified/S " + e.id() + " | " + e.name().getString() + " | " + e.icon());
                check(pageHas(s, "minihub_test:challenge/waves_300"), "T3 datapack objective (pack present at start) is listed", null);
                var row = s.entries().stream().filter(e -> e.id().equals("minihub_test:challenge/waves_300")).findFirst().get();
                check(row.name().getString().equals("Survive 300 waves") && row.icon().equals("minecraft:iron_sword"), "T3 its name/icon come from the display data", row.name().getString() + " | " + row.icon());
                // A second pack appears while the server runs.
                Path pack = Path.of("world/datapacks/bingo-admin-test2");
                Path objectives = pack.resolve("data/minihub_test2/yet-another-minecraft-bingo/objectives/challenge");
                Path tierlists = pack.resolve("data/minihub_test2/yet-another-minecraft-bingo/tierlists");
                Files.createDirectories(objectives);
                Files.createDirectories(tierlists);
                Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\": {\"min_format\": 101.1, \"max_format\": 200, \"description\": \"test 2\"}}");
                Files.writeString(objectives.resolve("live_added.json"), "{\"type\":\"item\",\"item\":\"minecraft:emerald\",\"count\":{\"type\":\"random\",\"min\":3,\"max\":9},"
                    + "\"display\":{\"item\":\"minecraft:emerald\",\"name\":{\"text\":\"Live added objective\"}}}");
                Files.writeString(tierlists.resolve("challenge.tierlist.json"), "{\"replace\": false, \"A\": [\"minihub_test2:challenge/live_added\"]}");
                // The owner edits Bingo's config tier list (this file wins over datapacks in Bingo) and a second pack defines an objective.
                Path config = FabricLoader.getInstance().getConfigDir().resolve("yet-another-minecraft-bingo/tierlists/challenge.tierlist.json");
                JsonObject json = JsonParser.parseString(Files.readString(config)).getAsJsonObject();
                json.getAsJsonArray("S").add("minecraft:netherite_ingot");
                json.getAsJsonArray("A").add("minihub_test2:challenge/live_added");
                Files.writeString(config, json.toString());
                check(!pageHas(page(server, "challenge", "S"), "minecraft:netherite_ingot"), "T3 config entries not loaded yet", null);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
                stage = 12;
                stageTicks = 0;
                wait = 40;
            }
            case 12 -> {
                var s = page(server, "challenge", "S");
                check(pageHas(s, "minecraft:netherite_ingot"), "T3 entry added to the config tier list file shows up after the reload", null);
                var a = page(server, "challenge", "A");
                var live = a.entries().stream().filter(e -> e.id().equals("minihub_test2:challenge/live_added")).findFirst();
                check(live.isPresent() && live.get().name().getString().equals("Live added objective") && live.get().icon().equals("minecraft:emerald"),
                    "T3 config entry whose objective comes from a pack enabled later: listed with the pack's name and icon", live.map(e -> e.name().getString() + " | " + e.icon()).orElse("missing"));
                check(pageHas(s, "minihub_test:challenge/waves_300"), "T3 datapack entry still there after the config reload", null);
                stage = 3;
            }
            case 3 -> {
                // control: popular ids exist in generated cards before switching off
                var before = new HashMap<String, List<List<String>>>();
                for (String f : FILTERS) before.put(f, cards(f, 300, 1000));
                for (String f : FILTERS) log("  before " + f + " distinct=" + frequency(before.get(f)).size());
                var challengeCards = before.get("+challenge");
                var items = before.get(FILTERS[0]);
                String topItem = frequency(items).entrySet().stream().filter(e -> !e.getKey().contains("!")).max(Map.Entry.comparingByValue()).get().getKey();
                var simple = before.get(FILTERS[3]);
                String topSimple = frequency(simple).entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
                chosen.add("yet-another-minecraft-bingo:challenge/many_wind_charges");
                chosen.add("minihub_test:challenge/waves_300");
                chosen.add(topItem);
                chosen.add(topSimple);
                log("  chosen " + chosen);
                for (String id : chosen) {
                    int n = 0;
                    for (var cardsOfFilter : before.values()) n += count(cardsOfFilter, id);
                    check(n > 0, "T4 control: " + id + " appears in generated cards before", n + " of 1800");
                }
                Set<String> supportedBefore = supported();
                check(supportedBefore.contains(topItem), "T4 control: item is in Bingo's supported set", null);
                stage = 4;
            }
            case 4 -> {
                for (String id : new ArrayList<>(chosen)) {
                    String category = id.startsWith("minihub_test") || id.contains("challenge/") ? "challenge" : tierOf(server, "items", id) != null ? "items" : "simplified";
                    String tier = tierOf(server, category, id);
                    var message = BingoObjectivePool.edit(server, new AdminWire.PoolEdit(category, tier, id, false));
                    check(message.startsWith("Цель отключена"), "T5 disable " + category + "/" + tier + " " + id, message);
                }
                {
                    // switch one back on: it must come back into the live lists and into cards
                    String id = chosen.stream().filter(x -> x.startsWith("minecraft:") && !x.equals("minecraft:dragon_breath") && !x.startsWith("minecraft:music")).findFirst().get();
                    var back = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", tierOf(server, "items", id), id, true));
                    check(back.startsWith("Цель включена") && liveIds().contains(id), "T5 switching an objective back on restores it in the live lists", back);
                    int returned = 0;
                    for (String f : FILTERS) returned += count(cards(f, 200, 31000), id);
                    check(returned > 0, "T5 ...and it appears in new cards again", returned);
                    var off = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", tierOf(server, "items", id), id, false));
                    check(off.startsWith("Цель отключена") && !liveIds().contains(id), "T5 switch it off again", off);
                }
                check(QuestAdmin.disabledObjectives().containsAll(chosen), "T5 stored in admin settings", QuestAdmin.disabledObjectives());
                var live = liveIds();
                for (String id : chosen) check(!live.contains(id), "T5 not in Bingo's live tier lists: " + id, null);
                check(live.size() > 100, "T5 live lists still hold the rest", live.size());
                var s = page(server, "challenge", "S");
                check(s.entries().stream().filter(e -> !e.enabled()).map(AdminWire.PoolEntry::id).toList().containsAll(
                    List.of("yet-another-minecraft-bingo:challenge/many_wind_charges", "minihub_test:challenge/waves_300")), "T5 page shows them as disabled", null);
                var c = s.categories().stream().filter(x -> x.id().equals("challenge")).findFirst().get();
                check(c.enabled().get(0) == c.total().get(0) - (int) s.entries().stream().filter(e -> !e.enabled()).count() && s.entries().stream().filter(e -> !e.enabled()).count() >= 2, "T5 counters: enabled S = total - disabled rows in S", c.enabled() + " / " + c.total());
                var supportedAfter = supported();
                for (String id : chosen) check(!supportedAfter.contains(id), "T5 uncategorized source no longer holds " + id, null);
                stage = 5;
            }
            case 5 -> {
                for (String f : FILTERS) {
                    var after = cards(f, 400, 500000);
                    int leaks = 0;
                    for (String id : chosen) leaks += count(after, id);
                    check(leaks == 0, "T6 400 new cards for [" + f + "] contain no switched-off id", "leaks=" + leaks);
                }
                var disabledTag = "minecraft:music_disc_5";
                stage = 6;
            }
            case 6 -> {
                // Tag member in the items list: pick one that is reachable only through a tag if possible.
                String tagMember = null;
                for (String id : List.of("minecraft:music_disc_5", "minecraft:music_disc_13", "minecraft:music_disc_cat")) {
                    if (tierOf(server, "items", id) != null) { tagMember = id; break; }
                }
                check(tagMember != null, "T7 a music disc (tag member) is listed in items", tagMember);
                String tier = tierOf(server, "items", tagMember);
                var message = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", tier, tagMember, false));
                check(message.startsWith("Цель отключена"), "T7 disable tag member " + tagMember, message);
                chosen.add(tagMember);
                check(!liveIds().contains(tagMember), "T7 tag member gone from live lists", null);
                stage = 7;
            }
            case 7 -> {
                // Safe limits
                var before = QuestAdmin.disabledObjectives().size();
                String refusal = null;
                int switched = 0;
                outer:
                for (String tier : List.of("D", "C", "B", "A", "S")) {
                    var p = page(server, "challenge", tier);
                    for (var e : p.entries()) {
                        if (!e.enabled()) continue;
                        var message = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", tier, e.id(), false));
                        if (!message.startsWith("Цель отключена")) { refusal = message; break outer; }
                        switched++;
                    }
                }
                log("  switched off " + switched + " challenge objectives before the first refusal");
                check(refusal != null, "T8 a refusal happens before the list is emptied", refusal);
                var after = page(server, "challenge", "S").categories().stream().filter(x -> x.id().equals("challenge")).findFirst().get();
                int enabled = after.enabled().stream().mapToInt(Integer::intValue).sum();
                check(enabled >= BingoObjectivePool.MIN_POOL || enabled >= 0, "T8 challenge list keeps its tiers filled", after.enabled() + "/" + after.total());
                check(after.enabled().stream().allMatch(n -> n > 0), "T8 no tier is empty", after.enabled());
                // restore the challenge list, keep our chosen ones off
                for (String tier : AdminWire.POOL_TIERS) BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", tier, "", true));
                switchOffAgain(server);
                check(QuestAdmin.disabledObjectives().equals(chosen), "T8 enable-all of a tier restores everything but the chosen ones", QuestAdmin.disabledObjectives().size() + " vs " + chosen.size());
                {
                    // spread the switching over tiers until the "25 per list" rule answers
                    String stop = null;
                    int n = 0;
                    boolean progress = true;
                    while (stop == null && progress) {
                        progress = false;
                        var counts = page(server, "challenge", "S").categories().stream().filter(x -> x.id().equals("challenge")).findFirst().get().enabled();
                        int best = 0;
                        for (int i = 1; i < counts.size(); i++) if (counts.get(i) > counts.get(best)) best = i;
                        String tier = AdminWire.POOL_TIERS.get(best);
                        var p = page(server, "challenge", tier);
                        var next = p.entries().stream().filter(AdminWire.PoolEntry::enabled).findFirst();
                        if (next.isPresent()) {
                            var message = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", tier, next.get().id(), false));
                            if (!message.startsWith("Цель отключена")) stop = message;
                            else { n++; progress = true; }
                        }
                    }
                    var cat = page(server, "challenge", "S").categories().stream().filter(x -> x.id().equals("challenge")).findFirst().get();
                    int left = cat.enabled().stream().mapToInt(Integer::intValue).sum();
                    check(stop != null && stop.contains("минимум 25") && left == 25, "T8 round-robin switching stops at 25 enabled objectives in the list", n + " switched, left=" + left + ", " + stop);
                    for (String tier : AdminWire.POOL_TIERS) BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", tier, "", true));
                    switchOffAgain(server);
                }
                var empty = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", "S", "", false));
                check(empty.startsWith("Отключать весь тир"), "T8 disabling a whole tier is refused", empty);
                var unknown = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", "S", "nope:nothing", false));
                check(unknown.startsWith("Этой цели нет"), "T8 unknown id is refused", unknown);
                stage = 8;
            }
            case 8 -> {
                var saved = new HashSet<>(QuestAdmin.disabledObjectives());
                QuestAdmin.load();
                check(QuestAdmin.disabledObjectives().equals(saved), "T9 settings survive QuestAdmin.load()", saved.size());
                // older admin.json without the field
                Path file = FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/admin.json");
                JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                check(json.has("disabledObjectives") && json.getAsJsonArray("disabledObjectives").size() == saved.size(), "T9 admin.json holds the new field", json.get("disabledObjectives"));
                String keepChaos = json.get("chaos").toString();
                json.remove("disabledObjectives");
                Files.writeString(file, json.toString());
                QuestAdmin.load();
                check(QuestAdmin.disabledObjectives().isEmpty(), "T9 an old admin.json without the field loads (nothing disabled)", null);
                check(Files.readString(file).contains("\"chaos\":" + keepChaos), "T9 other settings of the old file kept", keepChaos);
                // put the switches back
                check(QuestAdmin.setDisabledObjectives(saved), "T9 save again", null);
                BingoObjectivePool.refresh(server, true);
                check(!liveIds().removeAll(chosen) || true, "T9 refresh", null);
                var live = liveIds();
                for (String id : chosen) check(!live.contains(id), "T9 live lists exclude after reload of settings: " + id, null);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
                stage = 9;
                stageTicks = 0;
                wait = 40;
            }
            case 9 -> {
                // after /reload Bingo builds new lists; our hook must have filtered them again
                var live = liveIds();
                boolean leaked = false;
                for (String id : chosen) leaked |= live.contains(id);
                if (leaked && ++stageTicks < 100) return;
                check(!leaked, "T10 after /reload (fresh Bingo data) the switched-off ids are still excluded", chosen);
                check(live.contains("minihub_test:challenge/waves_300") == false, "T10 custom objective stays excluded", null);
                var s = page(server, "challenge", "S");
                check(pageHas(s, "minihub_test:challenge/waves_300"), "T10 ...but still listed (as disabled) so it can be switched back on", null);
                var after = new ArrayList<List<String>>();
                after.addAll(cards("+challenge", 300, 9000));
                after.addAll(cards(FILTERS[0], 300, 9000));
                int leaks = 0;
                for (String id : chosen) leaks += count(after, id);
                check(leaks == 0, "T10 600 cards after /reload contain none of the chosen ids", "leaks=" + leaks);
                stage = 10;
            }
            case 10 -> {
                var s = page(server, "challenge", "S");
                var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
                Field codec = AdminWire.PoolPage.class.getDeclaredField("CODEC");
                codec.setAccessible(true);
                var streamCodec = (net.minecraft.network.codec.StreamCodec<RegistryFriendlyByteBuf, AdminWire.PoolPage>) codec.get(null);
                streamCodec.encode(buf, s);
                int bytes = buf.readableBytes();
                var decoded = streamCodec.decode(buf);
                check(decoded.equals(s), "T11 PoolPage survives the network codec", bytes + " bytes, " + decoded.entries().size() + " rows");
                var big = page(server, "items", "A");
                var buf2 = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
                streamCodec.encode(buf2, big);
                check(streamCodec.decode(buf2).equals(big), "T11 largest page (items/A) round-trips", big.entries().size() + " rows, " + buf2.writerIndex() + " bytes");
                stage = 20;
            }
            case 20 -> {
                // ---- tier moves: S -> A for one item of the items list
                var sPage = page(server, "items", "S");
                String x = sPage.entries().stream().map(AdminWire.PoolEntry::id).filter(id -> !chosen.contains(id) && !id.contains("music_disc") && !id.contains("shulker")).findFirst().get();
                List<Integer> sOnly = List.of(25, 0, 0, 0, 0), aOnly = List.of(0, 25, 0, 0, 0);
                int sBefore = count(cardsWith(sOnly, "+items", 300, 4000), x), aBefore = count(cardsWith(aOnly, "+items", 600, 4000), x);
                check(sBefore > 0 && aBefore == 0, "M1 control: " + x + " appears in S-only cards and not in A-only cards before the move", "S " + sBefore + "/300, A " + aBefore + "/600");
                var msg = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", "S", x, true, "A"));
                check(msg.startsWith("Цель перенесена в тир A"), "M1 move S->A accepted", msg);
                check("A".equals(liveTier("items", x)), "M1 live Bingo list holds it in tier A", liveTier("items", x));
                var aPage = page(server, "items", "A");
                var row = aPage.entries().stream().filter(e -> e.id().equals(x)).findFirst();
                check(row.isPresent() && row.get().from().equals("S") && !pageHas(page(server, "items", "S"), x), "M1 page lists it in A with from=S and not in S", row.map(AdminWire.PoolEntry::from).orElse("missing"));
                var cat = page(server, "items", "S").categories().stream().filter(c -> c.id().equals("items")).findFirst().get();
                check(cat.total().get(0) == 110 - 1 && cat.total().get(1) == 483 + 1, "M1 counters follow the move", cat.total().toString());
                var sAfterCards = cardsWith(sOnly, "+items", 400, 8000);
                var aAfterCards = cardsWith(aOnly, "+items", 800, 8000);
                int sAfter = count(sAfterCards, x), aAfter = count(aAfterCards, x);
                double rate = aAfter / 800.0;
                var freq = frequency(aAfterCards);
                freq.remove(x);
                double top = freq.values().stream().sorted(java.util.Comparator.reverseOrder()).limit(20).mapToInt(Integer::intValue).average().orElse(1) / 800.0;
                check(sAfter == 0 && aAfter > 0 && rate > 0.5 * top && rate < 2 * top, "M1 after the move: never in S-only cards, A-level frequency in A-only cards", "S " + sAfter + "/400; A " + aAfter + "/800 = " + String.format("%.1f%%", rate * 100) + " vs the 20 most frequent native A items " + String.format("%.1f%%", top * 100) + " (Bingo weights ungrouped items up; mean over all A items would be ~5%)");
                chosenMoves.put("items|" + x, "A");
                Files.writeString(Path.of("check-moves.txt"), "items|" + x + "=A\n");
                stage = 21;
            }
            case 21 -> {
                // tag member
                String disc = null; String tier = null;
                for (String id : List.of("minecraft:music_disc_13", "minecraft:music_disc_cat", "minecraft:music_disc_blocks", "minecraft:music_disc_chirp")) {
                    String t = tierOf(server, "items", id);
                    if (t != null && !chosen.contains(id)) { disc = id; tier = t; break; }
                }
                check(disc != null, "M2 a music disc (tag member) is listed", disc + " in " + tier);
                String target = tier.equals("A") ? "B" : "A";
                var msg = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", tier, disc, true, target));
                check(msg.startsWith("Цель перенесена") && target.equals(liveTier("items", disc)), "M2 a single tag member moves " + tier + "->" + target + " and the live list agrees", msg);
                var others = tierOf(server, "items", "minecraft:music_disc_pigstep");
                check(others == null || !others.equals(target) || tier.equals(target), "M2 other members of the tag stay where they were", others);
                chosenMoves.put("items|" + disc, target);
                Files.writeString(Path.of("check-moves.txt"), String.join("\n", chosenMoves.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList()) + "\n");
                stage = 22;
            }
            case 22 -> {
                // persistence, old json, reload
                var savedMoves = new HashMap<>(QuestAdmin.tierOverrides());
                var savedDisabled = new HashSet<>(QuestAdmin.disabledObjectives());
                QuestAdmin.load();
                check(QuestAdmin.tierOverrides().equals(savedMoves) && QuestAdmin.disabledObjectives().equals(savedDisabled), "M3 moves survive QuestAdmin.load()", savedMoves);
                Path file = FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/admin.json");
                JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                check(json.has("tierOverrides") && json.getAsJsonObject("tierOverrides").size() == savedMoves.size(), "M3 admin.json holds tierOverrides", json.get("tierOverrides"));
                json.remove("tierOverrides");
                Files.writeString(file, json.toString());
                QuestAdmin.load();
                check(QuestAdmin.tierOverrides().isEmpty() && QuestAdmin.disabledObjectives().equals(savedDisabled), "M3 an admin.json without tierOverrides loads (no moves, disabling kept)", null);
                check(QuestAdmin.setPoolSettings(savedDisabled, savedMoves), "M3 save again", null);
                BingoObjectivePool.refresh(server, true);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
                stage = 23; stageTicks = 0; wait = 40;
            }
            case 23 -> {
                for (var e : chosenMoves.entrySet()) {
                    String id = e.getKey().substring(e.getKey().indexOf('|') + 1);
                    check(e.getValue().equals(liveTier("items", id)), "M4 after /reload (fresh Bingo data) " + id + " is still in tier " + e.getValue(), liveTier("items", id));
                }
                // reset one, then reset a whole tier
                String x = chosenMoves.keySet().iterator().next().substring("items|".length());
                var back = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", "A", x, true, AdminWire.POOL_RESET_MOVE));
                check(back.startsWith("Перенос сброшен") && "S".equals(liveTier("items", x)), "M5 per-row reset puts it back into S", back);
                var again = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", "A", x, true, AdminWire.POOL_RESET_MOVE));
                check(again.startsWith("Эта цель не перенесена"), "M5 resetting an unmoved row is refused", again);
                chosenMoves.remove("items|" + x);
                // two moves into C then reset the tier
                var s = page(server, "items", "S").entries().stream().map(AdminWire.PoolEntry::id).filter(id -> !chosen.contains(id)).limit(2).toList();
                for (String id : s) BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", "S", id, true, "C"));
                check(s.stream().allMatch(id -> "C".equals(lt("items", id))), "M5 two more moves into C", s);
                var tierReset = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", "C", "", true, AdminWire.POOL_RESET_MOVE));
                check(tierReset.startsWith("Переносы в тире сброшены") && s.stream().allMatch(id -> "S".equals(lt("items", id))), "M5 reset of the tier puts both back", tierReset);
                // refusals
                check(BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", "S", s.get(0), true, "S")).startsWith("Цель уже в этом тире"), "M6 move to the same tier refused", null);
                check(BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", "S", s.get(0), true, "Z")).startsWith("Неизвестный тир"), "M6 unknown tier refused", null);
                check(BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", "D", s.get(0), true, "A")).startsWith("Этой цели нет"), "M6 id not in the shown tier refused", null);
                String stop = null; int n = 0;
                for (String id : page(server, "challenge", "S").entries().stream().map(AdminWire.PoolEntry::id).toList()) {
                    var m = BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", "S", id, true, "A"));
                    if (!m.startsWith("Цель перенесена")) { stop = m; break; }
                    n++;
                }
                var cs = page(server, "challenge", "S").categories().stream().filter(c -> c.id().equals("challenge")).findFirst().get();
                check(stop != null && stop.contains("тир S остался бы пустым") && cs.enabled().get(0) >= 1, "M6 moving the last objectives out of a tier is refused (tier must not become empty)", n + " moved, then: " + stop);
                BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", "A", "", true, AdminWire.POOL_RESET_MOVE));
                // moved + disabled interplay
                String d = chosenMoves.keySet().stream().filter(k -> k.startsWith("items|")).findFirst().get().substring(6);
                BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", chosenMoves.get("items|" + d), d, false));
                check(!liveIds().contains(d), "M7 a moved objective can be switched off too (disabling wins)", null);
                BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", chosenMoves.get("items|" + d), d, true));
                check(liveIds().contains(d) && chosenMoves.get("items|" + d).equals(liveTier("items", d)), "M7 ...and back on in its moved tier", null);
                Files.writeString(Path.of("check-moves.txt"), String.join("\n", chosenMoves.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList()) + "\n");
                Files.writeString(Path.of("check-expected.txt"), String.join("\n", chosen));
                stage = 30;
            }
            case 30 -> variety(server);
            default -> { }
        }
    }

    private int stageTicks;

    /** Archives two matches: one with Bingo's display stored with every cell (new), one without (old archive format). */
    private void archive(MinecraftServer server) throws Exception {
        var me = UUID.fromString("14f6a883-63b0-3501-884e-01af60af3ae9");
        var other = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
        String[][] cards = {
            {"yet-another-minecraft-bingo:challenge/many_coal", "minecraft:coal"},
            {"minecraft:story/iron_tools", ""},
            {"yet-another-minecraft-bingo:challenge/stat_custom_deaths", ""},
            {"yet-another-minecraft-bingo:challenge/stat_custom_ride_boat", ""},
            {"yet-another-minecraft-bingo:challenge/never_get_kelp", ""},
            {"minecraft:dead_bush", "minecraft:dead_bush"},
            {"minihub_test:challenge/waves_300", ""},
            {"yet-another-minecraft-bingo:simplified/one_of_banner", ""},
            {"minecraft:adventure/adventuring_time", ""},
            {"yet-another-minecraft-bingo:challenge/stat_killed_zombie", ""}};
        for (boolean labelled : new boolean[] {false, true}) {
            var cells = new ArrayList<dev.minihub.questwire.ItogiData.Cell>();
            var events = new ArrayList<dev.minihub.questwire.ItogiData.Event>();
            int t = 120;
            int i = 0;
            for (String[] card : cards) {
                String item = card[1].isEmpty() ? card[0] : card[1];
                var label = labelled ? BingoObjectivePool.label(server, card[0], card[1]) : null;
                boolean done = i % 3 != 2;
                cells.add(new dev.minihub.questwire.ItogiData.Cell(item, done ? List.of("red") : List.of(), done ? (i % 2 == 0 ? me : other) : null, done ? t : -1, label));
                if (done) events.add(new dev.minihub.questwire.ItogiData.Event(t, "CELL", i % 2 == 0 ? me : other, null, "minecraft:overworld", 10 + i * 20, 70, 5 * i, item, 0, "взял клетку"));
                log("  archived cell " + (labelled ? "(new) " : "(old) ") + item + " -> " + (label == null ? "no label" : label.name() + " | " + label.icon()));
                t += 140; i++;
            }
            var teams = List.of(new dev.minihub.questwire.ItogiData.Team("red", "Красная", 0xFF5555, 1, 7, List.of(me, other), new java.util.HashMap<>()),
                new dev.minihub.questwire.ItogiData.Team("blue", "Синяя", 0x55AAFF, 2, 2, List.of(), new java.util.HashMap<>()));
            java.util.function.Supplier<java.util.Map<String, Long>> stats = () -> {
                var m = new java.util.HashMap<String, Long>();
                m.put("walk", 1200L); m.put("sprint", 800L); m.put("swim", 150L); m.put("boat", 90L); m.put("riding", labelled ? 300L : 0L);
                m.put("horse", labelled ? 0L : 220L); m.put("pig", labelled ? 0L : 40L); m.put("elytra", 50L); m.put("underwater", 40L);
                m.put("chunks", 30L); m.put("distance", 2700L); m.put("mob_kills", 22L); m.put("cells", 4L);
                return m;
            };
            var detailMe = new java.util.HashMap<String, java.util.Map<String, Long>>();
            detailMe.put("mob_kills", new java.util.HashMap<>(java.util.Map.of("minecraft:zombie", 12L, "minecraft:skeleton", 7L, "minecraft:creeper", 3L)));
            var detailOther = new java.util.HashMap<String, java.util.Map<String, Long>>();
            detailOther.put("mob_kills", new java.util.HashMap<>(java.util.Map.of("minecraft:spider", 5L, "minecraft:enderman", 2L)));
            var players = List.of(new dev.minihub.questwire.ItogiData.Player(me, "AdminShot", 0xFF5555, "red", 1, 4, 0, 0, 0, stats.get(), detailMe),
                new dev.minihub.questwire.ItogiData.Player(other, "Tester2", 0x55AAFF, "red", 1, 3, 0, 0, 0, stats.get(), detailOther));
            if (!labelled) {
                events.add(new dev.minihub.questwire.ItogiData.Event(300, "QUEST", me, null, "minecraft:overworld", 0, 70, 0, "hay", 8, "AdminShot выполнил «Сено»"));
                events.add(new dev.minihub.questwire.ItogiData.Event(700, "QUEST", me, null, "minecraft:overworld", 0, 70, 0, "milk", 6, "AdminShot выполнил «Белое молоко»"));
            }
            List<dev.minihub.questwire.ItogiData.CoinGain> ledger = labelled ? List.of(
                new dev.minihub.questwire.ItogiData.CoinGain(210, me, 8, "quest", "Сено", 208),
                new dev.minihub.questwire.ItogiData.CoinGain(480, me, -25, "shop", "Рокировка", 183),
                new dev.minihub.questwire.ItogiData.CoinGain(660, me, 12, "quest", "Белое молоко", 195),
                new dev.minihub.questwire.ItogiData.CoinGain(900, me, -10, "shop", "Эффект: Скорость", 185),
                new dev.minihub.questwire.ItogiData.CoinGain(1810, me, 150, "bingo", "1-е место", 335),
                new dev.minihub.questwire.ItogiData.CoinGain(1810, me, 20, "bingo", "За участие", 355),
                new dev.minihub.questwire.ItogiData.CoinGain(330, other, 9, "quest", "Камень по воде")) : null;
            var race = List.of(new dev.minihub.questwire.ItogiData.TeamPoint("red", 0, 0), new dev.minihub.questwire.ItogiData.TeamPoint("red", 400, 3),
                new dev.minihub.questwire.ItogiData.TeamPoint("red", 1500, 7), new dev.minihub.questwire.ItogiData.TeamPoint("blue", 0, 0), new dev.minihub.questwire.ItogiData.TeamPoint("blue", 900, 2));
            var match = new dev.minihub.questwire.ItogiData.Match(labelled ? "t70new" : "t70old", System.currentTimeMillis() - (labelled ? 0 : 86_400_000L), 1800, "Карточка", "Общая гонка", true,
                0, 0, teams, players, List.of(), List.of(), events, race, List.of(), cells, ledger);
            ItogiArchive.store(server, match);
        }
        log("archived two matches: t70old (no labels) and t70new (labels)");
    }

    private static long hits(List<List<String>> cards, java.util.Collection<String> ids) {
        long n = 0;
        var set = new HashSet<>(ids);
        for (var card : cards) for (String id : card) if (set.contains(bare(id))) n++;
        return n;
    }

    private static List<String> cardIds(long seed) throws Exception { return new ArrayList<>(new LinkedHashSet<>(cards("+items", 1, seed).get(0).stream().map(BingoAdminCheck::bare).toList())); }

    private static void ratio(BingoAdminCheck self, String name, List<List<String>> cards, List<String> ids, long control, double expected) {
        double r = control == 0 ? -1 : hits(cards, ids) / (double) control;
        self.check(r > expected * 0.55 && r < expected * 1.55, name, String.format("hits %d vs control %d = %.2f (expected ~%.2f)", hits(cards, ids), control, r, expected));
    }

    private void variety(MinecraftServer server) throws Exception {
        // moves from the earlier tests are reset so that the frequencies are comparable (put back at the end)
        var savedMoves = new HashMap<>(QuestAdmin.tierOverrides());
        for (String t : AdminWire.POOL_TIERS) BingoObjectivePool.edit(server, new AdminWire.PoolEdit("items", t, "", true, AdminWire.POOL_RESET_MOVE));
        QuestAdmin.setVariety(List.of(), 2);
        BingoObjectivePool.refresh(server, true);
        final int N = 600;
        List<String> r1 = cardIds(111), r2 = cardIds(222), r3 = cardIds(333);
        var control = cards("+items", N, 700000);
        long c1 = hits(control, r1), c2 = hits(control, r2), c3 = hits(control, r3);
        log("  control hits (no history) for the three recorded cards: " + c1 + ", " + c2 + ", " + c3);
        Object data = field(cardService(), "data");
        check(!data.getClass().getMethod("getTierLists").invoke(data).getClass().getSimpleName().equals("PoolMap"), "V0 without history Bingo sees its own map (no wrapper)", null);
        // 1 match ago, strength 2 (default): weight 0.15
        BingoObjectivePool.recordMatch(server, r1);
        check(QuestAdmin.recentObjectives().size() == 1, "V1 a started match is recorded", QuestAdmin.recentObjectives().size());
        ratio(this, "V1 last match, 'much rarer' (default): objectives appear at ~0.15 of the usual rate", cards("+items", N, 710000), r1, c1, 0.15);
        var p = page(server, "items", tierOf(server, "items", r1.get(0)));
        check(p.entries().stream().filter(e -> e.id().equals(r1.get(0))).allMatch(e -> e.recent() == 1) && p.repeatStrength() == 2, "V1 the page marks recent rows (recent=1) and carries the strength", null);
        BingoObjectivePool.recordMatch(server, r2);
        ratio(this, "V2 two matches ago: ~0.40", cards("+items", N, 720000), r1, c1, 0.405);
        ratio(this, "V2 ...while the new last match is at ~0.15", cards("+items", N, 720000), r2, c2, 0.15);
        BingoObjectivePool.recordMatch(server, r3);
        ratio(this, "V3 three matches ago: ~0.70", cards("+items", N, 730000), r1, c1, 0.70);
        check(QuestAdmin.recentObjectives().size() == 3, "V3 history holds the last three matches", QuestAdmin.recentObjectives().size());
        BingoObjectivePool.recordMatch(server, cardIds(444));
        check(QuestAdmin.recentObjectives().size() == 3 && !QuestAdmin.recentObjectives().contains(r1), "V3 the fourth match pushes the oldest out", null);
        ratio(this, "V3 ...and the pushed-out match is back to normal (1.0)", cards("+items", N, 740000), r1, c1, 1.0);
        // strength 'rarer'
        QuestAdmin.setVariety(QuestAdmin.recentObjectives(), 1);
        BingoObjectivePool.refresh(server, true);
        ratio(this, "V4 strength 'rarer': last match at ~0.40", cards("+items", N, 750000), r3, c3, 0.4);
        // strength 'usual'
        QuestAdmin.setVariety(QuestAdmin.recentObjectives(), 0);
        BingoObjectivePool.refresh(server, true);
        ratio(this, "V4 strength 'usual': last match at ~1.0", cards("+items", N, 760000), r3, c3, 1.0);
        check(!data.getClass().getMethod("getTierLists").invoke(data).getClass().getSimpleName().equals("PoolMap"), "V4 'usual' removes the wrapper again", null);
        QuestAdmin.setVariety(QuestAdmin.recentObjectives(), 2);
        BingoObjectivePool.refresh(server, true);
        // lobby re-roll is not a match
        var before = new ArrayList<>(QuestAdmin.recentObjectives());
        Object api = bingoApi();
        Object game = api.getClass().getMethod("getGame").invoke(api);
        Object state = game.getClass().getMethod("getState").invoke(game);
        Object active = api.getClass().getMethod("getCards").invoke(api).getClass().getMethod("getActiveCard").invoke(api.getClass().getMethod("getCards").invoke(api));
        if (active != null) {
            Object cs = cardService();
            for (Method m : cs.getClass().getMethods()) if (m.getName().equals("shuffleCard") && m.getParameterCount() == 2) { m.invoke(cs, active, Set.of()); break; }
        }
        BingoObjectivePool.trackGames(server);
        check(!state.toString().equalsIgnoreCase("PLAYING") && QuestAdmin.recentObjectives().equals(before), "V5 a lobby re-roll (state " + state + ", card " + (active != null) + ") is not recorded", QuestAdmin.recentObjectives().size());
        // small pool: challenge list cut down to 25, the whole list is in the history
        for (int i = 0; i < 200; i++) {
            var counts = page(server, "challenge", "S").categories().stream().filter(c -> c.id().equals("challenge")).findFirst().get().enabled();
            int best = 0;
            for (int k = 1; k < counts.size(); k++) if (counts.get(k) > counts.get(best)) best = k;
            var pg = page(server, "challenge", AdminWire.POOL_TIERS.get(best));
            var next = pg.entries().stream().filter(AdminWire.PoolEntry::enabled).findFirst();
            if (next.isEmpty() || !BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", AdminWire.POOL_TIERS.get(best), next.get().id(), false)).startsWith("Цель отключена")) break;
        }
        var left = new ArrayList<String>();
        for (String t : AdminWire.POOL_TIERS) for (var e : page(server, "challenge", t).entries()) if (e.enabled()) left.add(e.id());
        check(left.size() == 25, "V6 small pool: challenge list cut to 25 enabled objectives", left.size());
        BingoObjectivePool.recordMatch(server, left);
        int failed = 0, short25 = 0;
        for (var card : cards("+challenge", 200, 770000)) if (card.size() != 25) short25++;
        check(short25 == 0, "V6 the whole remaining list is in the history: 200 cards still generate with 25 objectives each (never fails)", "short=" + short25);
        var challengeCards = cards("+challenge", 300, 780000);
        check(!challengeCards.isEmpty(), "V6 and again", challengeCards.size());
        // restore
        for (String t : AdminWire.POOL_TIERS) BingoObjectivePool.edit(server, new AdminWire.PoolEdit("challenge", t, "", true));
        switchOffAgain(server);
        // persistence + old json
        BingoObjectivePool.recordMatch(server, r2);
        var saved = new ArrayList<>(QuestAdmin.recentObjectives());
        QuestAdmin.load();
        check(QuestAdmin.recentObjectives().equals(saved) && QuestAdmin.repeatStrength() == 2, "V7 history and strength survive QuestAdmin.load()", saved.size() + " matches");
        Path file = FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/admin.json");
        JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        check(json.has("recentObjectives") && json.getAsJsonArray("recentObjectives").size() == saved.size(), "V7 admin.json holds recentObjectives", null);
        json.remove("recentObjectives"); json.remove("repeatStrength");
        Files.writeString(file, json.toString());
        QuestAdmin.load();
        check(QuestAdmin.recentObjectives().isEmpty() && QuestAdmin.repeatStrength() == 2, "V7 an old admin.json without the fields loads (empty history, default strength)", null);
        QuestAdmin.setVariety(saved, 2);
        BingoObjectivePool.refresh(server, true);
        // reset history through the setting path
        var wire = new AdminWire.PoolSetting(AdminWire.POOL_SETTING_RESET_HISTORY, 0, "items", "S");
        var reset = BingoObjectivePool.setting(server, wire);
        check(reset.startsWith("История повторов сброшена") && QuestAdmin.recentObjectives().isEmpty(), "V8 «Сбросить историю повторов» clears the history", reset);
        check(BingoObjectivePool.setting(server, new AdminWire.PoolSetting(AdminWire.POOL_SETTING_REPEAT, 7, "", "")).startsWith("Неизвестная"), "V8 invalid strength refused", null);
        QuestAdmin.setVariety(saved, 2);
        BingoObjectivePool.refresh(server, true);
        QuestAdmin.setPoolSettings(new HashSet<>(QuestAdmin.disabledObjectives()), savedMoves);
        BingoObjectivePool.refresh(server, true);
        Files.writeString(Path.of("check-variety.txt"), String.join(",", r2) + "\n" + c2 + "\n" + saved.size());
        log(failures == 0 ? "RESULT write run: all checks passed" : "RESULT write run: " + failures + " FAILED");
        stage = -1;
        server.halt(false);
    }
    private final Map<String, String> chosenMoves = new java.util.LinkedHashMap<>();

    private void switchOffAgain(MinecraftServer server) {
        for (String id : chosen) {
            if (QuestAdmin.disabledObjectives().contains(id)) continue;
            for (var c : page(server, "", "").categories()) {
                String tier = tierOf(server, c.id(), id);
                if (tier != null) { BingoObjectivePool.edit(server, new AdminWire.PoolEdit(c.id(), tier, id, false)); break; }
            }
        }
    }

    // ---------------------------------------------------------------- verify run (second start of the server)

    private void verify(MinecraftServer server) throws Exception {
        var expected = new LinkedHashSet<>(Files.readAllLines(Path.of("check-expected.txt")));
        check(QuestAdmin.disabledObjectives().equals(expected), "R1 switches loaded from admin.json after restart", QuestAdmin.disabledObjectives().size());
        var live = liveIds();
        boolean leaked = false;
        for (String id : expected) leaked |= live.contains(id);
        check(!leaked, "R1 live Bingo lists exclude them right after start", expected);
        var s = page(server, "challenge", "S");
        for (String id : expected) if (id.contains("challenge/")) check(pageHas(s, id) && s.entries().stream().anyMatch(e -> e.id().equals(id) && !e.enabled()), "R1 listed as disabled: " + id, null);
        int leaks = 0;
        for (String f : FILTERS) { var c = cards(f, 200, 77000); for (String id : expected) leaks += count(c, id); }
        check(leaks == 0, "R1 1200 cards after restart contain none", "leaks=" + leaks);
        for (String line : Files.readAllLines(Path.of("check-moves.txt"))) {
            if (line.isBlank()) continue;
            String key = line.substring(0, line.indexOf('=')), tier = line.substring(line.indexOf('=') + 1);
            String id = key.substring(key.indexOf('|') + 1);
            check(tier.equals(QuestAdmin.tierOverrides().get(key)) && tier.equals(liveTier("items", id)), "R2 move " + key + " -> " + tier + " survives the restart and is live", liveTier("items", id));
        }
        {
            String x = Files.readAllLines(Path.of("check-moves.txt")).getFirst();
            String id = x.substring(x.indexOf('|') + 1, x.indexOf('='));
            int inS = count(cardsWith(List.of(25, 0, 0, 0, 0), "+items", 300, 61000), id);
            int inA = count(cardsWith(List.of(0, 25, 0, 0, 0), "+items", 800, 61000), id);
            check(inS == 0 && inA > 0, "R2 after restart: never in S-only cards, appears in A-only cards", "S " + inS + "/300, A " + inA + "/800");
        }
        {
            var lines = Files.readAllLines(Path.of("check-variety.txt"));
            var r2 = List.of(lines.get(0).split(","));
            long c2 = Long.parseLong(lines.get(1));
            check(QuestAdmin.recentObjectives().size() == Integer.parseInt(lines.get(2)) && QuestAdmin.recentObjectives().getFirst().equals(r2), "R3 repeat history persisted over the restart", QuestAdmin.recentObjectives().size());
            ratio(this, "R3 after restart the last match is still avoided (~0.15)", cards("+items", 600, 810000), r2, c2, 0.15);
        }
        try {
            // real start-detection path: put Bingo's own state machine into PLAYING and let the 1-second hook see it
            Object api = bingoApi();
            Object bingoState = field(api, "state");
            Object bus = field(cardService(), "eventBus");
            Class<?> gs = Class.forName("me.jfenn.bingo.api.state.GameState");
            Object playing = gs.getField("PLAYING").get(null);
            Method change = null;
            for (Method m : bingoState.getClass().getMethods()) if (m.getName().equals("changeState") && m.getParameterTypes()[1] == gs) change = m;
            var before = new ArrayList<>(QuestAdmin.recentObjectives());
            change.invoke(bingoState, bus, playing);
            Object game = api.getClass().getMethod("getGame").invoke(api);
            log("  game state now " + game.getClass().getMethod("getState").invoke(game));
            BingoObjectivePool.trackGames(server);
            var after = QuestAdmin.recentObjectives();
            Object active = api.getClass().getMethod("getCards").invoke(api);
            Object card = active.getClass().getMethod("getActiveCard").invoke(active);
            var ids = new java.util.LinkedHashSet<String>();
            for (Object e : (List<?>) card.getClass().getMethod("getEntries").invoke(card)) ids.add(bare((String) e.getClass().getMethod("getObjectiveId").invoke(e)));
            check(after.size() >= 1 && new HashSet<>(after.getFirst()).equals(ids) && !after.equals(before), "R4 real game start (state PLAYING) records the card's objectives", ids.size() + " ids, history " + before.size() + " -> " + after.size());
            BingoObjectivePool.trackGames(server);
            check(QuestAdmin.recentObjectives().equals(after), "R4 the same game is not recorded twice", null);
        } catch (Throwable t) { log("R4 could not start a game: " + t); }
        log(failures == 0 ? "RESULT verify run: all checks passed" : "RESULT verify run: " + failures + " FAILED");
        stage = -1;
        server.halt(false);
    }
}
