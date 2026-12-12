package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiData.Stat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToLongFunction;

/**
 * Layout and state of the statistics tab (ideas 6, 8, 9, 17), written against {@link StatsCanvas} so it does not
 * touch Minecraft types. {@link StatsPanel} is the thin adapter.
 */
final class StatsCore {
    /** What the core needs from the screen. */
    interface Host {
        /** true when a «Клетки Бинго» button (the all-time cells of every match) belongs next to the other sections. */
        default boolean cellsLink() { return false; }
        default void openCells() {}
        /** Lobby statistics: players only, no match-card section. */
        default boolean lobby() { return false; }
        /** Opens the map with only these players' tracks shown (compare view button). */
        default void showOnMap(List<UUID> players) {}
        ItogiData.Match match();
        boolean teamMode();
        void setTeamMode(boolean teams);
        UUID selectedPlayer();
        void selectPlayer(UUID id);
        String selectedTeam();
        void selectTeam(String id);
        ItogiData.Profile profile(UUID player);
        String profileError(UUID player);
        String itemName(String registryId);
        /** Russian name of a drill-down key: kind is "blocks_mined", "mob_kills" or "deaths". */
        String detailName(String kind, String registryId);
        void tooltip(String text);
        int ink();
        int muted();
        int accent();
        int card();
        int line();
        int paper();
        /** Themed colour for losses and warnings (ARGB). */
        int warning();
        /** Night theme: headings, list selection, the route map and the compare button follow the night pages. */
        default boolean night() { return false; }
    }

    private enum Mode { STATS, COMPARE, PROFILE }

    /** Player or team reduced to a colour and a stat map (cm for distances). */
    record Ent(String key, UUID player, String name, int color, int place, Map<String, Long> vals, List<UUID> members,
               Map<String, Map<String, Long>> detail) {
        long get(String stat) { return vals.getOrDefault(stat, 0L); }
    }

    private record Tile(String label, ToLongFunction<Ent> value, boolean distance, boolean ranked, String detail) {
        Tile(String label, ToLongFunction<Ent> value, boolean distance, boolean ranked) { this(label, value, distance, ranked, ""); }
    }

    /** One line of a drill-down list. icon = registry id of an item/block or "". valueText replaces the bar when set. */
    private record Row(String icon, String name, long value, String valueText, int tone) {
        Row(String icon, String name, long value, String valueText) { this(icon, name, value, valueText, 0); }
    }

    private record Hit(int x, int y, int w, int h, Runnable run, String tip) {
        boolean has(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    private static final String[] WALKISH = {Stat.WALK, Stat.SPRINT, Stat.CROUCH, Stat.SWIM, Stat.UNDERWATER, Stat.ON_WATER};
    private static final String OVERWORLD = "minecraft:overworld";

    private static long distance(Ent e) {
        long total = e.get(Stat.DISTANCE);
        if (total > 0) return total;
        for (var key : WALKISH) total += e.get(key);
        return total;
    }

    private static long swim(Ent e) { return e.get(Stat.SWIM) + e.get(Stat.ON_WATER); }

    private static final List<Tile> PLAYER_TILES = List.of(
        new Tile("Пешком", e -> e.get(Stat.WALK), true, true),
        new Tile("Бегом", e -> e.get(Stat.SPRINT), true, true),
        new Tile("Вплавь", StatsCore::swim, true, true),
        new Tile("На лодке", e -> e.get(Stat.BOAT), true, true),
        new Tile("Верхом", e -> e.get(Stat.HORSE) + e.get(Stat.PIG), true, true),
        new Tile("На элитрах", e -> e.get(Stat.ELYTRA), true, true),
        new Tile("Под водой", e -> e.get(Stat.UNDERWATER), true, true),
        new Tile("Упал всего", e -> e.get(Stat.FALL), true, false),
        new Tile("Чанков открыто", e -> e.get(Stat.CHUNKS), false, true),
        new Tile("Дальше всего", e -> e.get(Stat.FARTHEST), true, true),
        new Tile("Смертей", e -> e.get(Stat.DEATHS), false, false, "deaths"),
        new Tile("Убил мобов", e -> e.get(Stat.MOB_KILLS), false, true, "mob_kills"),
        new Tile("Добыл блоков", e -> e.get(Stat.BLOCKS_MINED), false, true, "blocks_mined"),
        new Tile("Прыжков", e -> e.get(Stat.JUMPS), false, true),
        new Tile("Клеток Бинго", e -> e.get(Stat.CELLS), false, true, "cells"),
        new Tile("Монет заработал", e -> e.get(Stat.COINS), false, true));

    private static final List<Tile> TEAM_TILES = List.of(
        new Tile("Клеток", e -> e.get(Stat.CELLS), false, true, "cells"),
        new Tile("Пройдено", StatsCore::distance, true, true),
        new Tile("Вплавь", StatsCore::swim, true, true),
        new Tile("Чанков", e -> e.get(Stat.CHUNKS), false, true),
        new Tile("Смертей", e -> e.get(Stat.DEATHS), false, false, "deaths"),
        new Tile("Мобов", e -> e.get(Stat.MOB_KILLS), false, true, "mob_kills"),
        new Tile("Квестов", e -> e.get(Stat.QUESTS), false, true),
        new Tile("Монет", e -> e.get(Stat.COINS), false, true));

    /** kind: 0 plain number, 1 distance (blocks), 2 time (seconds). */
    private record CompareRow(String label, ToLongFunction<Ent> value, int kind) {
        CompareRow(String label, ToLongFunction<Ent> value, boolean distance) { this(label, value, distance ? 1 : 0); }
    }

    private static final List<CompareRow> COMPARE_ROWS = List.of(
        new CompareRow("Пройдено", StatsCore::distance, true),
        new CompareRow("Бегом", e -> e.get(Stat.SPRINT), true),
        new CompareRow("Вплавь", StatsCore::swim, true),
        new CompareRow("Клетки", e -> e.get(Stat.CELLS), false),
        new CompareRow("Смерти", e -> e.get(Stat.DEATHS), false),
        new CompareRow("Чанки", e -> e.get(Stat.CHUNKS), false),
        new CompareRow("Потрачено монет", e -> e.get(MatchInsights.SPENT), false),
        new CompareRow("Верхний мир", e -> e.get(MatchInsights.DIM_O), 2),
        new CompareRow("Незер", e -> e.get(MatchInsights.DIM_N), 2),
        new CompareRow("Энд", e -> e.get(MatchInsights.DIM_E), 2),
        new CompareRow("Мобы", e -> e.get(Stat.MOB_KILLS), false),
        new CompareRow("Прыжки", e -> e.get(Stat.JUMPS), false));

    private Mode mode = Mode.STATS;
    private String compareA = "", compareB = "";
    private UUID profileId;
    private int listScroll, rowsVisible;
    /** Open drill-down of the selected player/team: "cells", "blocks_mined", "mob_kills", "deaths" or "". */
    private String detailKey = "";
    private int detailScroll;
    private String listNote = "";
    private final List<Hit> hits = new ArrayList<>();
    /** Late joiners: join second and seconds actually present, by player key. */
    private final Map<String, int[]> late = new HashMap<>();
    private ItogiData.Match builtFor;
    private List<Ent> players = List.of(), teams = List.of();

    void reset() { detailKey = ""; detailScroll = 0; mode = Mode.STATS; compareA = ""; compareB = ""; profileId = null; listScroll = 0; builtFor = null; }

    /** Opens compare with two entries already picked (same as clicking the icon and two names). */
    void compare(String a, String b) { mode = Mode.COMPARE; compareA = a; compareB = b; }

    void detail(String key) { mode = Mode.STATS; detailKey = key; detailScroll = 0; }

    void showProfile(UUID player) { profileId = player; mode = Mode.PROFILE; }

    /** Esc inside the panel: leave profile or compare. */
    boolean escape() {
        if (mode == Mode.STATS && !detailKey.isEmpty()) { detailKey = ""; return true; }
        if (mode == Mode.STATS) return false;
        mode = Mode.STATS;
        return true;
    }

    boolean scroll(double amount) {
        if (mode == Mode.PROFILE) return false;
        if (mode == Mode.STATS && !detailKey.isEmpty()) { detailScroll = Math.max(0, detailScroll + (amount < 0 ? 1 : -1) * 2); return true; }
        listScroll = Math.max(0, listScroll + (amount < 0 ? 1 : -1));
        return true;
    }

    boolean click(double mx, double my) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            var hit = hits.get(i);
            if (hit.run != null && hit.has(mx, my)) { hit.run.run(); return true; }
        }
        return false;
    }

    // ---- data ----

    private void build(ItogiData.Match match) {
        if (match == builtFor) return;
        builtFor = match;
        var chunkCount = new HashMap<UUID, Long>();
        for (var visit : match.chunks()) chunkCount.merge(visit.player(), 1L, Long::sum);
        var list = new ArrayList<Ent>();
        var byId = new HashMap<UUID, Ent>();
        var spentMap = MatchInsights.spent(match);
        var dimMap = MatchInsights.dimSeconds(match);
        var deathMap = MatchInsights.deaths(match);
        for (var p : match.players()) {
            var vals = new HashMap<>(p.stats());
            vals.put(MatchInsights.SPENT, (long) spentMap.getOrDefault(p.id(), 0));
            int[] secs = dimMap.getOrDefault(p.id(), new int[3]);
            vals.put(MatchInsights.DIM_O, (long) secs[0]);
            vals.put(MatchInsights.DIM_N, (long) secs[1]);
            vals.put(MatchInsights.DIM_E, (long) secs[2]);
            if (!vals.containsKey(Stat.DEATHS) && deathMap.containsKey(p.id())) vals.put(Stat.DEATHS, (long) deathMap.get(p.id()));
            vals.put(Stat.CELLS, (long) p.cells());
            vals.putIfAbsent(Stat.COINS, (long) p.coins());
            if (!vals.containsKey(Stat.CHUNKS)) vals.put(Stat.CHUNKS, chunkCount.getOrDefault(p.id(), 0L));
            if (!vals.containsKey(Stat.FARTHEST)) vals.put(Stat.FARTHEST, Math.round(Math.hypot(p.farX() - match.spawnX(), p.farZ() - match.spawnZ())));
            var ent = new Ent(p.id().toString(), p.id(), p.name(), p.color(), p.place(), vals, List.of(),
                p.detail() == null ? Map.of() : p.detail());
            list.add(ent);
            byId.put(p.id(), ent);
        }
        players = list;
        late.clear();
        for (var p : match.players()) {
            Integer from = null; int present = 0; boolean lateJoiner = false, seen = false; Integer joinT = null;
            var evs = new ArrayList<ItogiData.Event>();
            for (var ev : match.events()) if (p.id().equals(ev.actor()) && ("JOIN".equals(ev.kind()) || "LEAVE".equals(ev.kind()))) evs.add(ev);
            evs.sort((a, b) -> Integer.compare(a.t(), b.t()));
            for (var ev : evs) {
                if (!seen) { seen = true; if ("JOIN".equals(ev.kind())) { lateJoiner = true; joinT = ev.t(); } else from = 0; }
                if ("JOIN".equals(ev.kind())) { if (from == null) from = ev.t(); }
                else if (from != null) { present += ev.t() - from; from = null; }
            }
            if (from != null) present += match.durationSec() - from;
            if (lateJoiner) late.put(p.id().toString(), new int[] {joinT, Math.max(0, present)});
        }
        var teamList = new ArrayList<Ent>();
        for (var t : match.teams()) {
            var vals = new HashMap<>(t.stats());
            vals.put(Stat.CELLS, (long) t.cells());
            for (var key : new String[] {Stat.DISTANCE, Stat.WALK, Stat.SPRINT, Stat.SWIM, Stat.ON_WATER, Stat.UNDERWATER,
                Stat.CHUNKS, Stat.DEATHS, Stat.MOB_KILLS, Stat.QUESTS, Stat.COINS, Stat.JUMPS,
                MatchInsights.SPENT, MatchInsights.DIM_O, MatchInsights.DIM_N, MatchInsights.DIM_E}) {
                if (vals.containsKey(key)) continue;
                long sum = 0;
                for (var member : t.members()) { var e = byId.get(member); if (e != null) sum += e.get(key); }
                vals.put(key, sum);
            }
            var sums = new HashMap<String, Map<String, Long>>();
            for (var member : t.members()) {
                var e = byId.get(member);
                if (e != null) e.detail().forEach((kind, m) -> m.forEach((k, v) -> sums.computeIfAbsent(kind, z -> new HashMap<>()).merge(k, v, Long::sum)));
            }
            teamList.add(new Ent(t.id(), null, t.name(), t.color(), t.place(), vals, t.members(), sums));
        }
        teamList.sort((a, b) -> Integer.compare(a.place() <= 0 ? 999 : a.place(), b.place() <= 0 ? 999 : b.place()));
        teams = teamList;
    }

    private List<Ent> entries(Host host) { return host.teamMode() ? teams : players; }

    private Ent find(List<Ent> list, String key) {
        for (var e : list) if (e.key().equals(key)) return e;
        return null;
    }

    private Ent selected(Host host) {
        var list = entries(host);
        if (list.isEmpty()) return null;
        String key = host.teamMode() ? host.selectedTeam() : host.selectedPlayer() == null ? "" : host.selectedPlayer().toString();
        var found = find(list, key);
        return found != null ? found : list.get(0);
    }

    // ---- drawing ----

    void draw(StatsCanvas c, Host host, int x, int y, int w, int h, int mx, int my) {
        hits.clear();
        var match = host.match();
        if (match == null) { c.text("Загрузка…", x + 10, y + 10, host.muted() | 0xFF000000); return; }
        build(match);
        if (mode == Mode.PROFILE) { drawProfile(c, host, x, y, w, h); finish(host, mx, my); return; }
        int footer = 14;
        c.box(x, y, w, h - footer, host.paper() | 0xFF000000, host.line() | 0xFF000000);
        c.fill(x, y + h - footer + 2, x + w, y + h - footer + 3, host.line() | 0xFF000000);
        String note = mode == Mode.COMPARE ? "Клик по нику · выбрать другого"
            : host.teamMode() ? "Клик по команде · общие цифры" : "«1-й» значит лучший в матче";
        c.text(note, x + 6, y + h - 10, host.muted() | 0xFF000000);
        int pad = 6;
        int lw = Math.clamp(w / 5, 96, 130);
        drawList(c, host, x + pad, y + pad, lw, h - footer - pad * 2);
        if (!listNote.isEmpty()) c.text(listNote, x + w - 6 - c.width(listNote), y + h - 10, alpha(host.muted(), 0x99));
        int rx = x + pad + lw + pad, ry = y + pad, rw = w - lw - pad * 3, rh = h - footer - pad * 2;
        if (mode == Mode.COMPARE) drawCompare(c, host, rx, ry, rw, rh);
        else if (!detailKey.isEmpty()) drawDetail(c, host, rx, ry, rw, rh);
        else if (host.teamMode()) drawTeam(c, host, rx, ry, rw, rh);
        else drawPlayerTiles(c, host, rx, ry, rw, rh);
        finish(host, mx, my);
    }

    private void finish(Host host, int mx, int my) {
        for (var hit : hits) if (hit.tip != null && hit.has(mx, my)) { host.tooltip(hit.tip); break; }
    }

    private static int argb(int rgb) { return rgb | 0xFF000000; }
    private static int alpha(int rgb, int a) { return (a << 24) | (rgb & 0xFFFFFF); }

    /** Section heading: gold at 0.9 in the old look; in night muted letter-spaced capitals at 0.8 (NightShell.heading). */
    private static void heading(StatsCanvas c, Host host, String text, int x, int y, int maxW) {
        if (!host.night()) {
            c.text(c.fit(text, maxW, 0.9f), x, y, argb(host.accent()), 0.9f);
            return;
        }
        String upper = text.toUpperCase(java.util.Locale.ROOT);
        float cx = 0;
        for (int i = 0; i < upper.length(); i++) {
            String ch = upper.substring(i, i + 1);
            float step = c.width(ch, 0.8f) + 0.8f;
            if (cx + step > maxW) break;
            c.text(ch, x + Math.round(cx), y + 1, NightShell.MUTED, 0.8f);
            cx += step;
        }
    }

    /** Selected list row: night = soft fill with a gold 2 px left bar (NightKit.row), else the translucent accent box. */
    private static void selectedRow(StatsCanvas c, Host host, int x, int y, int w, int h) {
        if (host.night()) {
            c.fill(x, y, x + w, y + h, 0x1AFFFFFF);
            c.fill(x, y, x + 2, y + h, NightShell.GOLD);
        } else c.box(x, y, w, h, alpha(host.accent(), 0x40), argb(host.accent()));
    }

    private void toggle(StatsCanvas c, Host host, int x, int y, int w, int h, boolean on, String tip, int icon, Runnable run) {
        int accent = argb(host.accent());
        c.box(x, y, w, h, on ? alpha(host.accent(), 0x55) : argb(host.card()), on ? accent : argb(host.line()));
        int col = on ? argb(host.ink()) : argb(host.muted());
        int iw = icon == 2 ? 13 : icon == 3 ? 11 : 7;
        int ix = x + (w - iw) / 2, iy = y + (h - 8) / 2;
        switch (icon) {
            case 1 -> person(c, ix, iy, col);
            case 2 -> { person(c, ix, iy, col); person(c, ix + 6, iy, col); }
            default -> scales(c, ix, iy, col);
        }
        hits.add(new Hit(x, y, w, h, run, tip));
    }

    private static void person(StatsCanvas c, int x, int y, int col) {
        c.fill(x + 2, y, x + 5, y + 3, col);
        c.fill(x, y + 4, x + 7, y + 8, col);
    }

    private static void scales(StatsCanvas c, int x, int y, int col) {
        c.fill(x + 1, y, x + 10, y + 1, col);
        c.fill(x + 5, y, x + 6, y + 8, col);
        c.fill(x, y + 3, x + 4, y + 4, col);
        c.fill(x + 7, y + 3, x + 11, y + 4, col);
        c.fill(x + 2, y + 8, x + 9, y + 9, col);
    }

    private void drawList(StatsCanvas c, Host host, int x, int y, int w, int h) {
        c.box(x, y, w, h, argb(host.card()), argb(host.line()));
        boolean teamMode = host.teamMode();
        boolean lobby = host.lobby();
        if (!lobby) {
            toggle(c, host, x + 4, y + 4, 22, 13, !teamMode, "Игроки", 1, () -> { host.setTeamMode(false); mode = Mode.STATS; listScroll = 0; detailKey = ""; });
            toggle(c, host, x + 28, y + 4, 22, 13, teamMode, "Команды", 2, () -> { host.setTeamMode(true); mode = Mode.STATS; listScroll = 0; detailKey = ""; });
        }
        toggle(c, host, lobby ? x + 4 : x + w - 26, y + 4, 22, 13, mode == Mode.COMPARE, "Сравнить", 3,
            () -> { mode = mode == Mode.COMPARE ? Mode.STATS : Mode.COMPARE; });
        int top = y + 22;
        var list = entries(host);
        var cur = selected(host);
        int rowH = 14;
        rowsVisible = Math.max(1, (y + h - top - 4) / rowH);
        int teamExtra = teamMode && mode == Mode.STATS ? 4 + 12 + Math.max(0, cur == null ? 0 : cur.members().size()) * 11 + 10 : 0;
        if (teamMode && mode == Mode.STATS) rowsVisible = Math.max(1, (y + h - top - 4 - teamExtra) / rowH);
        listScroll = Math.clamp(listScroll, 0, Math.max(0, list.size() - rowsVisible));
        int ry = top;
        for (int i = listScroll; i < Math.min(list.size(), listScroll + rowsVisible); i++) {
            var e = list.get(i);
            boolean isCurrent = mode == Mode.COMPARE ? e.key().equals(compareA) || e.key().equals(compareB) : cur != null && e.key().equals(cur.key());
            if (isCurrent) selectedRow(c, host, x + 3, ry, w - 6, rowH - 1);
            c.fill(x + 7, ry + 3, x + 14, ry + 10, argb(e.color()));
            String place = teamMode && e.place() > 0 ? StatsFormat.teamPlace(e.place()) : "";
            int reserve = teamMode ? c.width("4-е") + 6 : 12;
            var lj = late.get(e.key());
            String since = lj == null || teamMode ? "" : "с " + StatsFormat.duration(lj[0]);
            int sinceW = since.isEmpty() ? 0 : c.width(since, 0.8f) + 4;
            c.text(c.fit(e.name(), w - 22 - reserve - sinceW, 1f), x + 18, ry + 3, argb(host.ink()));
            if (!since.isEmpty()) {
                int right = x + w - 7 - (isCurrent && mode == Mode.STATS ? 10 : 0);
                c.text(since, right - c.width(since, 0.8f), ry + 4, alpha(host.muted(), 0xCC), 0.8f);
            }
            if (teamMode) c.text(place, x + w - 7 - c.width(place), ry + 3, argb(host.muted()));
            else if (e.player() != null && isCurrent && mode == Mode.STATS) {
                int px = x + w - 14;
                person(c, px, ry + 3, alpha(host.muted(), 0xAA));
                final var id = e.player();
                hits.add(new Hit(px - 2, ry, 13, rowH, () -> showProfile(id), "Профиль"));
            }
            final var entry = e; 
            hits.add(new Hit(x + 3, ry, w - (teamMode || !(isCurrent && mode == Mode.STATS) ? 6 : 19), rowH,
                () -> { if (mode == Mode.STATS && !teamMode && isCurrent && entry.player() != null) showProfile(entry.player()); else pick(host, entry); }, null));
            ry += rowH;
        }
        listNote = list.size() > rowsVisible
            ? (listScroll + 1) + "-" + Math.min(list.size(), listScroll + rowsVisible) + " из " + list.size() + " · колесо" : "";
        if (teamMode && mode == Mode.STATS && cur != null) drawMembers(c, host, x, ry + 2, w, cur);
    }

    private void pick(Host host, Ent e) {
        if (mode == Mode.COMPARE) {
            if (e.key().equals(compareA)) { compareA = compareB; compareB = ""; return; }
            if (e.key().equals(compareB)) { compareB = ""; return; }
            if (compareA.isEmpty()) compareA = e.key();
            else if (compareB.isEmpty()) compareB = e.key();
            else { compareA = compareB; compareB = e.key(); }
            return;
        }
        if (host.teamMode()) host.selectTeam(e.key());
        else host.selectPlayer(e.player());
    }

    private void drawMembers(StatsCanvas c, Host host, int x, int y, int w, Ent team) {
        c.fill(x + 4, y, x + w - 4, y + 1, argb(host.line()));
        heading(c, host, "Состав · вклад в клетки", x + 6, y + 4, w - 10);
        int ry = y + 16;
        long total = 0;
        var rows = new ArrayList<Ent>();
        for (var id : team.members()) {
            var e = find(players, id.toString());
            if (e != null) { rows.add(e); total += e.get(Stat.CELLS); }
        }
        rows.sort((a, b) -> Long.compare(b.get(Stat.CELLS), a.get(Stat.CELLS)));
        int n = rows.size();
        for (int i = 0; i < n; i++) {
            var e = rows.get(i);
            String num = Long.toString(e.get(Stat.CELLS));
            c.text(c.fit(e.name(), w - 18 - c.width(num), 1f), x + 7, ry, argb(host.ink()));
            c.text(num, x + w - 7 - c.width(num), ry, argb(host.ink()));
            ry += 11;
        }
        int bx = x + 6, bw = w - 12;
        c.fill(bx, ry + 1, bx + bw, ry + 6, argb(host.line()));
        long done = 0;
        for (int i = 0; i < n && total > 0; i++) {
            long cells = rows.get(i).get(Stat.CELLS);
            int from = bx + (int) (bw * done / total), to = bx + (int) (bw * (done + cells) / total);
            c.fill(from, ry + 1, Math.max(from, to), ry + 6, argb(memberShade(team.color(), i, n)));
            done += cells;
        }
    }

    /** Shade of a team colour for the i-th of n members, brightest first. */
    static int memberShade(int teamRgb, int i, int n) {
        if (n <= 1) return teamRgb;
        return StatsFormat.shade(teamRgb, 0.35 - 0.8 * i / (n - 1));
    }

    private void tileBox(StatsCanvas c, Host host, int x, int y, int w, int h, String label, float ls, String value, String badge, boolean best) {
        c.box(x, y, w, h, argb(host.card()), argb(host.line()));
        label(c, label, x + 5, y + 4, w - 8, h, ls, argb(host.muted()));
        float size = Math.min(h >= 34 ? 1.3f : 1f, (w - 8) / (float) Math.max(1, c.width(value, 1f)));
        int vy = y + h - (int) (9 * size) - 5;
        c.text(value, x + 5, vy, argb(host.ink()), size);
        if (!badge.isEmpty()) {
            int bx = x + 5 + c.width(value, size) + 4;
            if (bx + c.width(badge, 0.8f) < x + w - 3) c.text(badge, bx, vy + (int) (9 * size) - 7, best ? argb(host.accent()) : argb(host.muted()), 0.8f);
        }
    }

    /** Common caption scale for a grid so every tile reads the same; never below 0.5. */
    private static float labelScale(StatsCanvas c, List<String> labels, int maxW) {
        float size = 0.8f;
        for (var l : labels) size = Math.min(size, maxW / (float) Math.max(1, c.width(l, 1f)));
        return Math.max(0.5f, size);
    }

    /** Tile caption, never cut: uniform scale, or two lines at the last space when the tile is tall enough. */
    private static void label(StatsCanvas c, String text, int x, int y, int maxW, int th, float scale, int color) {
        int space = text.lastIndexOf(' ');
        if (scale < 0.65f && th >= 34 && space > 0) {
            for (int k = 0; k < 2; k++) {
                String part = k == 0 ? text.substring(0, space) : text.substring(space + 1);
                c.text(part, x, y + k * 8, color, Math.min(0.8f, maxW / (float) Math.max(1, c.width(part, 1f))));
            }
        } else c.text(text, x, y, color, scale);
    }

    private String show(Tile tile, long raw) {
        return tile.distance() ? StatsFormat.distance(raw) : StatsFormat.grouped(raw);
    }

    private String badge(Tile tile, Ent e, List<Ent> all) {
        if (!tile.ranked() || all.size() < 2) return "";
        long mine = tile.value().applyAsLong(e);
        if (mine <= 0) return "";
        int rank = 1;
        for (var other : all) if (tile.value().applyAsLong(other) > mine) rank++;
        return rank > 2 ? "" : e.player() == null ? StatsFormat.teamPlace(rank) : StatsFormat.place(rank);
    }

    /** "Присоединился на 12:40 · в игре 34:32" for a late joiner, else "". */
    private String joinLine(Ent e) {
        var lj = late.get(e.key());
        return lj == null ? "" : "Присоединился на " + StatsFormat.duration(lj[0]) + " · в игре " + StatsFormat.duration(lj[1]);
    }

    // ---- drill-down: what exactly (cells, blocks, mobs, death causes) ----

    /** Per-key counts of a player or team for "blocks_mined", "mob_kills", "deaths" (empty for old archives). */
    private Map<String, Long> detailMap(Ent e, String key) {
        return e.detail().getOrDefault(key, Map.of());
    }

    private List<Row> rows(Host host, Ent e, String key) {
        var out = new ArrayList<Row>();
        var match = host.match();
        if (match == null || e == null) return out;
        if (key.equals("coins")) return coinRows(match, e);
        if (key.equals("shop")) return shopRows(match, e);
        if (key.equals("average")) return averageRows(host, e);
        if (key.equals("cells")) {
            if (match.cells() == null) return out;
            for (var cell : match.cells()) {
                boolean mine = e.player() != null ? e.player().equals(cell.firstPlayer()) : cell.capturedBy().contains(e.key());
                if (!mine) continue;
                String who = e.player() == null ? nameOf(cell.firstPlayer()) : "";
                String when = cell.t() >= 0 ? StatsFormat.duration(cell.t()) : "";
                out.add(new Row(cell.item(), host.itemName(cell.item()), cell.t(), who.isEmpty() ? when : who + " " + when));
            }
            out.sort((a, b) -> Long.compare(a.value(), b.value()));
            return out;
        }
        for (var entry : detailMap(e, key).entrySet()) {
            if (entry.getValue() <= 0) continue;
            out.add(new Row(icon(key, entry.getKey()), host.detailName(key, entry.getKey()), entry.getValue(), ""));
        }
        out.sort((a, b) -> Long.compare(b.value(), a.value()));
        return out;
    }

    private static final String[] KIND_NAMES = {"quest", "bingo", "operator", "shop"};
    private static final String[] KIND_LABELS = {"Квесты", "Награды Бинго", "Выдано оператором", "Покупки в магазине"};

    /** Coin ledger of a player or team: totals, totals per source, then every movement in time order. */
    private List<Row> coinRows(ItogiData.Match match, Ent e) {
        var out = new ArrayList<Row>();
        var ledger = new ArrayList<ItogiData.CoinGain>();
        if (match.coinLog() != null) {
            for (var gain : match.coinLog()) if (mineCoins(e, gain.player())) ledger.add(gain);
        } else {
            // Older archives: only the quest rewards survive, as QUEST events with the reward in coins.
            for (var event : match.events()) {
                if (!"QUEST".equals(event.kind()) || event.coins() <= 0 || !mineCoins(e, event.actor())) continue;
                String text = event.text() == null ? "" : event.text();
                int open = text.indexOf('«'), close = text.lastIndexOf('»');
                ledger.add(new ItogiData.CoinGain(event.t(), event.actor(), event.coins(), "quest",
                    open >= 0 && close > open ? text.substring(open + 1, close) : text));
            }
        }
        if (ledger.isEmpty()) return out;
        ledger.sort((a, b) -> Integer.compare(a.t(), b.t()));
        long earned = 0, spent = 0;
        var perKind = new long[KIND_NAMES.length];
        for (var gain : ledger) {
            if (gain.amount() > 0) earned += gain.amount(); else spent -= gain.amount();
            for (int i = 0; i < KIND_NAMES.length; i++) if (KIND_NAMES[i].equals(gain.kind())) perKind[i] += gain.amount();
        }
        long net = earned - spent;
        var first = ledger.get(0);
        boolean exactStart = first.after() != null;
        long start = exactStart ? first.after() - first.amount() : 0;
        String approx = exactStart ? "" : "≈";
        boolean balances = e.player() != null; // a team ledger mixes several wallets, so it shows amounts only
        out.add(0, new Row("minecraft:gold_ingot", "Заработано", earned, balances ? approx + StatsFormat.grouped(start) + " +" + StatsFormat.grouped(earned)
            + " = " + StatsFormat.grouped(start + earned) : "+" + StatsFormat.grouped(earned), 1));
        out.add(1, new Row("minecraft:emerald", "Потрачено", spent, balances ? approx + StatsFormat.grouped(start + earned) + " −" + StatsFormat.grouped(spent)
            + " = " + StatsFormat.grouped(start + net) : "−" + StatsFormat.grouped(spent), -1));
        for (int i = 0; i < KIND_NAMES.length; i++) {
            if (perKind[i] == 0) continue;
            out.add(new Row("", "  " + KIND_LABELS[i], perKind[i], (perKind[i] > 0 ? "+" : "−") + StatsFormat.grouped(Math.abs(perKind[i])), perKind[i] > 0 ? 1 : -1));
        }
        // Every movement with the balance before and after. Unknown balances count from 0 and carry a small approximation mark.
        long running = start;
        for (var gain : ledger) {
            boolean gainRow = gain.amount() > 0;
            boolean exact = gain.after() != null;
            long after = exact ? gain.after() : Math.max(0, running + gain.amount());
            long before = exact ? after - gain.amount() : running;
            running = after;
            String text = !balances ? (gainRow ? "+" : "−") + StatsFormat.grouped(Math.abs(gain.amount()))
                : (exact ? "" : "≈") + StatsFormat.grouped(before) + (gainRow ? " +" : " −") + StatsFormat.grouped(Math.abs(gain.amount()))
                + " = " + StatsFormat.grouped(after);
            out.add(new Row(gainRow ? "minecraft:gold_nugget" : "minecraft:chest", StatsFormat.duration(gain.t()) + "  " + gain.label(),
                gain.t(), text, gainRow ? 1 : -1));
        }
        return out;
    }

    /** Shop and effects of a player or team: coins spent, what was bought (and on whom), and which sabotages hit them. */
    private List<Row> shopRows(ItogiData.Match match, Ent e) {
        var out = new ArrayList<Row>();
        var shopEvents = new ArrayList<ItogiData.Event>();
        var hitBy = new ArrayList<ItogiData.Event>();
        if (match.events() != null) {
            for (var ev : match.events()) {
                boolean shop = "SABOTAGE".equals(ev.kind()) || "SCAN".equals(ev.kind());
                if (!shop) continue;
                if (mineCoins(e, ev.actor())) shopEvents.add(ev);
                if ("SABOTAGE".equals(ev.kind()) && (ev.target() == null || mineCoins(e, ev.target())) && !mineCoins(e, ev.actor())) hitBy.add(ev);
            }
        }
        // purchases: the coin ledger (negative amounts) enriched with the matching event, plus events the ledger lacks
        record Buy(int t, String text, int price) {}
        var buys = new ArrayList<Buy>();
        var used = new ArrayList<ItogiData.Event>();
        if (match.coinLog() != null) {
            for (var gain : match.coinLog()) {
                if (gain.amount() >= 0 || !mineCoins(e, gain.player())) continue;
                ItogiData.Event hit = null;
                for (var ev : shopEvents) {
                    if (!used.contains(ev) && ev.actor().equals(gain.player()) && Math.abs(ev.t() - gain.t()) <= 2 && ev.coins() == -gain.amount()) { hit = ev; break; }
                }
                String label = gain.label() == null || gain.label().isEmpty() ? "Покупка" : gain.label();
                if (hit != null) { used.add(hit); label = describe(hit, label); }
                buys.add(new Buy(gain.t(), label, -gain.amount()));
            }
        }
        for (var ev : shopEvents) if (!used.contains(ev)) buys.add(new Buy(ev.t(), describe(ev, MatchInsights.shopTitle(ev)), ev.coins()));
        buys.sort((a, b) -> Integer.compare(a.t(), b.t()));
        long spent = 0;
        for (var b : buys) spent += b.price();
        out.add(new Row("minecraft:emerald", "Потрачено монет", spent, "−" + StatsFormat.grouped(spent), -1));
        out.add(new Row("minecraft:chest", "Покупок", buys.size(), Integer.toString(buys.size())));
        for (var b : buys) out.add(new Row("minecraft:gold_nugget", StatsFormat.duration(b.t()) + "  " + b.text(), b.t(), "−" + StatsFormat.grouped(b.price()), -1));
        out.add(new Row("minecraft:tnt", "Эффекты на " + (e.player() == null ? "команде" : "игроке"), hitBy.size(), Integer.toString(hitBy.size())));
        hitBy.sort((a, b) -> Integer.compare(a.t(), b.t()));
        for (var ev : hitBy) {
            String who = nameOf(ev.actor());
            String text = StatsFormat.duration(ev.t()) + "  «" + MatchInsights.shopTitle(ev) + "»" + (who.isEmpty() ? "" : " от " + who) + (ev.target() == null ? " (всем)" : "");
            out.add(new Row("", text, ev.t(), " "));
        }
        if (buys.isEmpty() && hitBy.isEmpty()) out.clear();
        return out;
    }

    private String describe(ItogiData.Event ev, String title) {
        String who = nameOf(ev.target());
        if ("SCAN".equals(ev.kind())) {
            String text = ev.text() == null ? "" : ev.text();
            int at = text.indexOf("нашёл:");
            return title + (at >= 0 ? " → " + text.substring(at + 6).trim() : "");
        }
        return title + " → " + (ev.target() == null ? "всем" : who.isEmpty() ? "?" : who);
    }

    private static boolean mineCoins(Ent e, UUID player) {
        return player != null && (e.player() != null ? e.player().equals(player) : e.members().contains(player));
    }

    private static final String[][] AVERAGES = {
        {Stat.WALK, "Пешком"}, {Stat.SPRINT, "Бегом"}, {Stat.SWIM, "Вплавь"}, {Stat.BOAT, "На лодке"}, {Stat.RIDING, "Верхом"},
        {Stat.ELYTRA, "На элитрах"}, {Stat.UNDERWATER, "Под водой"}, {Stat.CHUNKS, "Чанков открыто"}};

    /** Per-match averages of a player over every stored match (from the all-time profile), distances in blocks. */
    private List<Row> averageRows(Host host, Ent e) {
        var out = new ArrayList<Row>();
        if (e == null || e.player() == null) {
            out.add(new Row("", "Только для игроков", 0, "-"));
            return out;
        }
        var profile = host.profile(e.player());
        if (profile == null) {
            String error = host.profileError(e.player());
            out.add(new Row("", error == null || error.isEmpty() ? "Загрузка…" : error, 0, "-"));
            return out;
        }
        int matches = Math.max(1, profile.matches());
        out.add(new Row("", "Матчей в архиве", profile.matches(), Integer.toString(profile.matches())));
        for (var line : AVERAGES) {
            long total = profile.totals().getOrDefault(line[0], 0L);
            if (line[0].equals(Stat.SWIM)) total += profile.totals().getOrDefault(Stat.ON_WATER, 0L);
            if (line[0].equals(Stat.RIDING) && total == 0) total = profile.totals().getOrDefault(Stat.HORSE, 0L) + profile.totals().getOrDefault(Stat.PIG, 0L);
            long avg = Math.round(total / (double) matches);
            out.add(new Row("", line[1], avg, StatsFormat.grouped(avg) + (line[0].equals(Stat.CHUNKS) ? " чанков" : " блоков")));
        }
        return out;
    }

    /** Item whose icon stands for the key: the block itself, or the mob's spawn egg (blank when none exists). */
    private static String icon(String kind, String id) {
        if (kind.equals("blocks_mined")) return id;
        return id.endsWith("_spawn_egg") ? id : id + "_spawn_egg";
    }

    private void drawDetail(StatsCanvas c, Host host, int x, int y, int w, int h) {
        var cur = selected(host);
        String key = detailKey;
        String title = switch (key) {
            case "cells" -> "Клетки Бинго";
            case "blocks_mined" -> "Добытые блоки";
            case "mob_kills" -> "Убитые мобы";
            case "coins" -> "Монеты";
            case "shop" -> "Магазин и эффекты";
            case "card" -> "Карточка матча";
            case "average" -> "В среднем за матч";
            default -> "Причины смертей";
        };
        c.box(x, y, w, h, argb(host.card()), argb(host.line()));
        int muted = argb(host.muted()), ink = argb(host.ink());
        if (key.equals("card")) {
            c.text(c.fit(title, w - 44, 1f), x + 8, y + 7, ink);
        } else if (cur != null) {
            c.fill(x + 8, y + 8, x + 15, y + 15, argb(cur.color()));
            c.text(c.fit(cur.name() + " · " + title, w - 44, 1f), x + 19, y + 7, ink);
        }
        int bx = x + w - 22;
        c.box(bx, y + 4, 16, 14, argb(host.paper()), argb(host.line()));
        for (int k = 0; k < 7; k++) { c.fill(bx + 4 + k, y + 8 + k, bx + 5 + k, y + 9 + k, muted); c.fill(bx + 10 - k, y + 8 + k, bx + 11 - k, y + 9 + k, muted); }
        hits.add(new Hit(bx, y + 4, 16, 14, () -> detailKey = "", "Назад"));
        c.fill(x + 4, y + 22, x + w - 4, y + 23, argb(host.line()));
        if (key.equals("card")) { drawCard(c, host, x, y + 24, w, h - 24); return; }
        var rows = rows(host, cur, key);
        if (rows.isEmpty()) { c.text("Нет данных", x + 10, y + 30, muted); return; }
        int rowH = 20, top = y + 26, bottom = y + h - 4, visible = Math.max(1, (bottom - top) / rowH);
        detailScroll = Math.clamp(detailScroll, 0, Math.max(0, rows.size() - visible));
        long max = 1;
        for (var r : rows) max = Math.max(max, r.value());
        int right = x + w - 12;
        int vwMax = 0;
        for (var r : rows) vwMax = Math.max(vwMax, c.width(r.valueText().isEmpty() ? StatsFormat.grouped(r.value()) : r.valueText(), 1f));
        for (int i = 0; i < visible && detailScroll + i < rows.size(); i++) {
            var r = rows.get(detailScroll + i);
            int ry = top + i * rowH;
            if (i % 2 == 0) c.fill(x + 3, ry, x + w - 3, ry + rowH - 1, alpha(host.line(), 0x48));
            c.fill(x + 3, ry + rowH - 1, x + w - 3, ry + rowH, alpha(host.line(), 0x90));
            int tx = x + 8;
            if (!r.icon().isEmpty()) { c.item(r.icon(), tx, ry + 2, 16); }
            if (!r.icon().isEmpty() || !key.equals("cells")) tx += 21;
            String value = r.valueText().isEmpty() ? StatsFormat.grouped(r.value()) : r.valueText();
            int vw = c.width(value, 1f);
            int barW = r.valueText().isEmpty() ? Math.clamp(w / 4, 30, 90) : 0;
            int nameW = right - vwMax - barW - (barW > 0 ? 10 : 6) - tx;
            c.text(r.name(), tx, ry + 6, ink, Math.min(1f, nameW / (float) Math.max(1, c.width(r.name(), 1f))));
            c.text(value, right - vw, ry + 6, r.tone() > 0 ? argb(host.accent()) : r.tone() < 0 ? host.warning() : ink);
            if (barW > 0) {
                int bx2 = right - vwMax - 6 - barW;
                c.fill(bx2, ry + 8, bx2 + barW, ry + 12, argb(host.line()));
                c.fill(bx2, ry + 8, bx2 + Math.max(1, (int) Math.round(barW * (double) r.value() / max)), ry + 12, argb(host.accent()));
            }
        }
        if (rows.size() > visible) {
            int th = Math.max(8, (bottom - top) * visible / rows.size());
            int ty = top + (bottom - top - th) * detailScroll / Math.max(1, rows.size() - visible);
            c.fill(x + w - 5, top, x + w - 3, bottom, alpha(host.line(), 0x80));
            c.fill(x + w - 5, ty, x + w - 3, ty + th, argb(host.accent()));
        }
    }

    /** The match's Bingo card as a grid: each cell shows who closed it and when (small text + tooltip). */
    private void drawCard(StatsCanvas c, Host host, int x, int y, int w, int h) {
        var match = host.match();
        var cells = match == null ? null : match.cells();
        if (cells == null || cells.isEmpty()) { c.text("Нет данных о карточке", x + 10, y + 8, argb(host.muted())); return; }
        int n = cells.size(), cols = Math.max(1, (int) Math.round(Math.sqrt(n))), rowsN = (n + cols - 1) / cols;
        int gap = 3, pad = 8;
        int cw = (w - pad * 2 - gap * (cols - 1)) / cols, ch = (h - pad * 2 - gap * (rowsN - 1)) / rowsN;
        cw = Math.max(16, cw); ch = Math.max(16, ch);
        for (int i = 0; i < n; i++) {
            var cell = cells.get(i);
            int cx = x + pad + i % cols * (cw + gap), cy = y + pad + i / cols * (ch + gap);
            boolean done = cell.t() >= 0 || (cell.capturedBy() != null && !cell.capturedBy().isEmpty());
            int tint = 0;
            String who = "";
            if (cell.firstPlayer() != null) {
                for (var p : players) if (cell.firstPlayer().equals(p.player())) { tint = p.color(); who = p.name(); }
            }
            if (who.isEmpty() && cell.capturedBy() != null && !cell.capturedBy().isEmpty()) {
                for (var t : teams) if (t.key().equals(cell.capturedBy().get(0))) { tint = t.color(); who = t.name(); }
            }
            int fill = done && tint != 0 ? alpha(tint, 0x44) : argb(host.paper());
            c.box(cx, cy, cw, ch, fill, done && tint != 0 ? argb(tint) : argb(host.line()));
            String name = host.itemName(cell.item());
            boolean room = ch >= 34;
            if (room) c.item(cell.item(), cx + (cw - 16) / 2, cy + 3, 16);
            int ty = cy + (room ? 21 : 3);
            String minute = cell.t() >= 0 ? (cell.t() / 60 + 1) + " мин" : "";
            String line = done ? (who.isEmpty() ? minute : who + (minute.isEmpty() ? "" : " · " + minute)) : "не закрыта";
            String shown = c.fit(line, cw - 4, 0.7f);
            c.text(shown, cx + (cw - c.width(shown, 0.7f)) / 2, ty, done ? argb(host.ink()) : alpha(host.muted(), 0xAA), 0.7f);
            if (done && cell.t() >= 0 && ch >= 26) {
                String t = StatsFormat.duration(cell.t());
                c.text(t, cx + (cw - c.width(t, 0.7f)) / 2, ty + 8, argb(host.muted()), 0.7f);
            }
            String tip = name + (done ? " · закрыл " + (who.isEmpty() ? "?" : who) + (cell.t() >= 0 ? " на " + StatsFormat.duration(cell.t())
                + " (минута " + (cell.t() / 60 + 1) + ", от старта " + StatsFormat.duration(cell.t()) + ")" : "") : " · не закрыта");
            hits.add(new Hit(cx, cy, cw, ch, null, tip));
        }
    }

    private void drawPlayerTiles(StatsCanvas c, Host host, int x, int y, int w, int h) {
        var cur = selected(host);
        if (cur == null) { c.text("Нет игроков", x + 6, y + 6, argb(host.muted())); return; }
        var info = joinLine(cur);
        if (!info.isEmpty()) {
            c.text(c.fit(info, w, 0.9f), x + 2, y + 1, argb(host.muted()), 0.9f);
            y += 11; h -= 11;
        }
        int used = sections(c, host, x, y, w, true);
        tiles(c, host, PLAYER_TILES, cur, players, x, y + used, w, h - used, 4);
    }

    /** Buttons that open the coin ledger, the mob list and the all-matches averages. */
    private int sections(StatsCanvas c, Host host, int x, int y, int w, boolean average) {
        var labelList = new ArrayList<>(List.of("Монеты", "Мобы"));
        var keyList = new ArrayList<>(List.of("coins", "mob_kills"));
        if (average) { labelList.add("В среднем за матч"); keyList.add("average"); }
        labelList.add("Магазин и эффекты"); keyList.add("shop");
        if (!host.lobby()) { labelList.add("Карточка матча"); keyList.add("card"); }
        if (host.cellsLink()) { labelList.add("Клетки Бинго"); keyList.add("cells_all"); }
        String[] labels = labelList.toArray(new String[0]);
        String[] keys = keyList.toArray(new String[0]);
        int perRow = 3, rowsN = (labels.length + perRow - 1) / perRow, gap = 4;
        for (int r = 0; r < rowsN; r++) {
            int from = r * perRow, count = Math.min(perRow, labels.length - from);
            int bw = (w - gap * (count - 1)) / count, by = y + r * 18;
            for (int i = 0; i < count; i++) {
                int bx = x + i * (bw + gap);
                c.box(bx, by, bw, 14, argb(host.card()), argb(host.line()));
                String shown = c.fit(labels[from + i], bw - 8, 1f);
                c.text(shown, bx + (bw - c.width(shown, 1f)) / 2, by + 3, argb(host.ink()));
                final String key = keys[from + i];
                hits.add(new Hit(bx, by, bw, 14, () -> {
                    if (key.equals("cells_all")) { host.openCells(); return; }
                    detailKey = key; detailScroll = 0;
                }, null));
            }
        }
        return rowsN * 18;
    }

    private void tiles(StatsCanvas c, Host host, List<Tile> tiles, Ent cur, List<Ent> all, int x, int y, int w, int h, int cols) {
        int gap = 4, rows = (tiles.size() + cols - 1) / cols;
        int tw = (w - gap * (cols - 1)) / cols, th = Math.min(46, (h - gap * (rows - 1)) / rows);
        var names = new ArrayList<String>();
        for (var t : tiles) names.add(t.label());
        float ls = labelScale(c, names, tw - 8);
        for (int i = 0; i < tiles.size(); i++) {
            var t = tiles.get(i);
            String badge = badge(t, cur, all);
            int tx = x + i % cols * (tw + gap), ty = y + i / cols * (th + gap);
            tileBox(c, host, tx, ty, tw, th, t.label(), ls, show(t, t.value().applyAsLong(cur)), badge, badge.startsWith("1-"));
            if (!t.detail().isEmpty() && !rows(host, cur, t.detail()).isEmpty()) {
                final String key = t.detail();
                c.text(">", tx + tw - 8, ty + 4, alpha(host.accent(), 0xCC));
                hits.add(new Hit(tx, ty, tw, th, () -> { detailKey = key; detailScroll = 0; }, "Подробнее"));
            }
        }
    }

    // ---- team mode (idea 17) ----

    private void drawTeam(StatsCanvas c, Host host, int x, int y, int w, int h) {
        var cur = selected(host);
        if (cur == null) { c.text("Нет команд", x + 6, y + 6, argb(host.muted())); return; }
        int used = sections(c, host, x, y, w, false);
        y += used; h -= used;
        int gap = 4, th = Math.min(40, h / 4);
        tiles(c, host, TEAM_TILES, cur, teams, x, y, w, th * 2 + gap + 2, 4);
        int my = y + th * 2 + gap * 2 + 2;
        drawTeamMap(c, host, cur, x, my, w, y + h - my);
    }

    private void drawTeamMap(StatsCanvas c, Host host, Ent team, int x, int y, int w, int h) {
        if (h < 30) return;
        c.box(x, y, w, h, host.night() ? NightShell.NIGHT_BG : 0xFF101216, argb(host.line()));
        for (int gx = x + 20; gx < x + w - 2; gx += 20) c.fill(gx, y + 1, gx + 1, y + h - 1, 0x14FFFFFF);
        for (int gy = y + 20; gy < y + h - 2; gy += 20) c.fill(x + 1, gy, x + w - 1, gy + 1, 0x14FFFFFF);
        var match = host.match();
        var members = new ArrayList<UUID>(team.members());
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        boolean any = false;
        for (var track : match.tracks()) {
            if (!members.contains(track.player()) || !OVERWORLD.equals(track.dimension())) continue;
            for (int i = 0; i < track.x().length; i++) {
                any = true;
                minX = Math.min(minX, track.x()[i]); maxX = Math.max(maxX, track.x()[i]);
                minZ = Math.min(minZ, track.z()[i]); maxZ = Math.max(maxZ, track.z()[i]);
            }
        }
        String label = c.fit("Только " + team.name() + " · каждый своим оттенком", w - 24, 1f);
        int lw = c.width(label) + 10;
        if (host.night()) { // label on a raised night card with the team colour as a left bar
            c.box(x + 4, y + 3, lw + 6, 15, NightShell.RAISE, NightShell.BLACK);
            c.fill(x + 6, y + 5, x + 8, y + 16, argb(team.color()));
            c.text(label, x + 11, y + 7, NightShell.INK);
        } else {
            c.fill(x + 4, y + 4, x + 6, y + 15, argb(team.color()));
            c.fill(x + 6, y + 4, x + 6 + lw, y + 15, 0xB0000000);
            c.text(label, x + 11, y + 6, 0xFFFFFFFF);
        }
        if (!any) return;
        int pad = 14, top = 20;
        int aw = w - pad * 2, ah = h - top - pad;
        double dx = Math.max(maxX - minX, 16), dz = Math.max(maxZ - minZ, 16);
        double scale = Math.min(aw / dx, ah / dz);
        int ox = x + pad + (int) ((aw - dx * scale) / 2), oy = y + top + (int) ((ah - dz * scale) / 2);
        var order = new ArrayList<>(members);
        for (var track : match.tracks()) {
            int idx = order.indexOf(track.player());
            if (idx < 0 || !OVERWORLD.equals(track.dimension())) continue;
            int shade = argb(memberShade(team.color(), idx, order.size()));
            int px = 0, pz = 0;
            for (int i = 0; i < track.x().length; i++) {
                int sx = ox + (int) ((track.x()[i] - minX) * scale), sz = oy + (int) ((track.z()[i] - minZ) * scale);
                if (i > 0) line(c, px, pz, sx, sz, shade);
                px = sx; pz = sz;
            }
        }
        // spawn marker
        int sx = ox + (int) ((match.spawnX() - minX) * scale), sz = oy + (int) ((match.spawnZ() - minZ) * scale);
        if (sx > x + 2 && sx < x + w - 4 && sz > y + 2 && sz < y + h - 4) c.fill(sx - 1, sz - 1, sx + 2, sz + 2, 0xFFFFFFFF);
    }

    private static void line(StatsCanvas c, int x0, int y0, int x1, int y1, int col) {
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
        for (int guard = 0; guard < 4000; guard++) {
            c.fill(x0, y0, x0 + 1, y0 + 1, col);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 >= dy) { err += dy; x0 += sx; }
            if (e2 <= dx) { err += dx; y0 += sy; }
        }
    }

    // ---- compare (idea 8) ----

    private static String compareText(CompareRow row, long v) {
        return row.kind() == 1 ? StatsFormat.distance(v) : row.kind() == 2 ? (v <= 0 ? "-" : StatsFormat.duration((int) v)) : StatsFormat.grouped(v);
    }

    private void arrow(StatsCanvas c, Host host, int x, int y, String glyph, String tip, Runnable run) {
        c.box(x, y, 10, 12, argb(host.paper()), argb(host.line()));
        c.text(glyph, x + (10 - c.width(glyph)) / 2, y + 2, argb(host.ink()));
        hits.add(new Hit(x, y, 10, 12, run, tip));
    }

    /** Moves the left (first) or right (second) compare selection by one entry, skipping the other side's entry. */
    private void cycle(List<Ent> list, boolean first, int dir) {
        if (list.size() < 2) return;
        String cur = first ? compareA : compareB, other = first ? compareB : compareA;
        int idx = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).key().equals(cur)) idx = i;
        for (int k = 0; k < list.size(); k++) {
            idx = Math.floorMod(idx + dir, list.size());
            if (!list.get(idx).key().equals(other)) break;
        }
        if (first) compareA = list.get(idx).key(); else compareB = list.get(idx).key();
    }

    private void drawCompare(StatsCanvas c, Host host, int x, int y, int w, int h) {
        var list = entries(host);
        Ent a = find(list, compareA), b = find(list, compareB);
        if (a == null || b == null) {
            c.text(host.teamMode() ? "Выберите две команды слева" : "Выберите двух игроков слева", x + 8, y + 8, argb(host.muted()));
            if (a != null) c.text("Первый · " + a.name(), x + 8, y + 22, argb(a.color()));
            return;
        }
        c.box(x, y, w, h, argb(host.card()), argb(host.line()));
        int ink = argb(host.ink());
        // two selectors: ‹ › cycle through the list on each side
        arrow(c, host, x + 4, y + 6, "<", "Предыдущий (слева)", () -> cycle(list, true, -1));
        arrow(c, host, x + 15, y + 6, ">", "Следующий (слева)", () -> cycle(list, true, 1));
        arrow(c, host, x + w - 25, y + 6, "<", "Предыдущий (справа)", () -> cycle(list, false, -1));
        arrow(c, host, x + w - 14, y + 6, ">", "Следующий (справа)", () -> cycle(list, false, 1));
        c.fill(x + 28, y + 9, x + 35, y + 16, argb(a.color()));
        c.text(c.fit(a.name(), w / 2 - 66, 1f), x + 38, y + 8, argb(a.color()));
        String vs = "против";
        c.text(vs, x + (w - c.width(vs)) / 2, y + 8, ink);
        String bn = c.fit(b.name(), w / 2 - 66, 1f);
        c.text(bn, x + w - 38 - c.width(bn), y + 8, argb(b.color()));
        c.fill(x + w - 35, y + 9, x + w - 28, y + 16, argb(b.color()));
        int mid = 74, side = (w - mid - 16) / 2, valW = 42, barMax = Math.max(10, side - valW - 4);
        var ia = late.get(a.key()); var ib = late.get(b.key());
        int extra = ia != null || ib != null ? 9 : 0;
        if (ia != null) c.text("с " + StatsFormat.duration(ia[0]) + " · в игре " + StatsFormat.duration(ia[1]), x + 19, y + 18, argb(host.muted()), 0.75f);
        if (ib != null) {
            String t = "с " + StatsFormat.duration(ib[0]) + " · в игре " + StatsFormat.duration(ib[1]);
            c.text(t, x + w - 19 - c.width(t, 0.75f), y + 18, argb(host.muted()), 0.75f);
        }
        int bottomBar = host.night() ? 22 : 20;
        int top = y + 26 + extra, step = Math.min(24, Math.max(11, (h - 32 - extra - bottomBar) / COMPARE_ROWS.size()));
        // button: open the map with only these two highlighted
        int by = y + h - bottomBar + 2;
        String mapLabel = c.fit("Показать только их на карте", w - 24, 1f);
        int bh = host.night() ? 18 : 14;
        if (host.night()) { // prototype primary .btn: gold with a black ring and dark bold-looking text
            c.box(x + 8, by, w - 16, bh, NightShell.GOLD, NightShell.BLACK);
            c.text(mapLabel, x + (w - c.width(mapLabel, 1f)) / 2, by + 5, NightShell.ON_GOLD);
        } else {
            c.box(x + 8, by, w - 16, bh, alpha(host.accent(), 0x33), argb(host.accent()));
            c.text(mapLabel, x + (w - c.width(mapLabel, 1f)) / 2, by + 3, argb(host.ink()));
        }
        final var ids = new ArrayList<UUID>();
        for (var e : new Ent[] {a, b}) { if (e.player() != null) ids.add(e.player()); else ids.addAll(e.members()); }
        hits.add(new Hit(x + 8, by, w - 16, bh, () -> host.showOnMap(ids), null));
        for (int i = 0; i < COMPARE_ROWS.size(); i++) {
            var row = COMPARE_ROWS.get(i);
            long va = row.value().applyAsLong(a), vb = row.value().applyAsLong(b), max = Math.max(1, Math.max(va, vb));
            int ry = top + i * step;
            if (ry + 9 > by) break;
            String la = compareText(row, va), lb = compareText(row, vb);
            int leftX = x + 8, centre = x + 8 + side;
            c.text(la, leftX + valW - c.width(la), ry, ink);
            int wa = (int) Math.round(barMax * (double) va / max), wb = (int) Math.round(barMax * (double) vb / max);
            c.fill(centre - wa, ry + 1, centre, ry + 6, argb(a.color()));
            float ls = Math.min(1f, (mid - 4) / (float) Math.max(1, c.width(row.label(), 1f)));
            c.text(row.label(), centre + (mid - c.width(row.label(), ls)) / 2, ry + (ls < 1f ? 1 : 0), argb(host.muted()), ls);
            int rightX = centre + mid;
            c.fill(rightX, ry + 1, rightX + wb, ry + 6, argb(b.color()));
            c.text(lb, rightX + side - c.width(lb), ry, ink);
        }
    }

    // ---- profile (idea 9) ----

    private void drawProfile(StatsCanvas c, Host host, int x, int y, int w, int h) {
        c.box(x, y, w, h, argb(host.paper()), argb(host.line()));
        var profile = profileId == null ? null : host.profile(profileId);
        String name = profile != null ? profile.name() : nameOf(profileId);
        c.text("Профиль · " + name, x + 8, y + 7, argb(host.ink()), 1.2f);
        int bx = x + w - 22;
        c.box(bx, y + 4, 16, 14, argb(host.card()), argb(host.line()));
        for (int k = 0; k < 7; k++) { c.fill(bx + 4 + k, y + 6 + k, bx + 5 + k, y + 7 + k, argb(host.muted())); c.fill(bx + 10 - k, y + 6 + k, bx + 11 - k, y + 7 + k, argb(host.muted())); }
        hits.add(new Hit(bx, y + 4, 16, 14, () -> mode = Mode.STATS, "Назад"));
        if (profile == null) {
            String err = profileId == null ? "" : host.profileError(profileId);
            c.text(err.isEmpty() ? "Загрузка…" : err, x + 10, y + 30, argb(host.muted()));
            return;
        }
        int top = y + 24, gap = 5, pad = 8;
        int rightW = Math.clamp(w / 4, 100, 150);
        int gw = w - pad * 2 - rightW - gap, th = Math.min(52, (h - 24 - 18 - pad - gap * 2) / 3);
        int tw = (gw - gap * 2) / 3;
        long matches = profile.matches();
        String wins = profile.wins() + (matches > 0 ? "  " + Math.round(100.0 * profile.wins() / matches) + "%" : "");
        var totals = profile.totals();
        var records = profile.records();
        long swim = totals.getOrDefault(Stat.SWIM, 0L) + totals.getOrDefault(Stat.UNDERWATER, 0L);
        String fav = profile.favoriteItem() == null || profile.favoriteItem().isEmpty() ? "нет"
            : host.itemName(profile.favoriteItem());
        String[][] cells = {
            {"Сыграно матчей", Long.toString(matches)},
            {"Побед", wins},
            {"Лучшая серия", profile.bestStreak() + " подряд"},
            {"Пройдено всего", StatsFormat.distance(totals.getOrDefault(Stat.DISTANCE, 0L))},
            {"Проплыл всего", StatsFormat.distance(swim)},
            {"Клеток всего", Long.toString(totals.getOrDefault(Stat.CELLS, 0L))},
            {"Рекорд пути за матч", StatsFormat.distance(records.getOrDefault(Stat.DISTANCE, 0L))},
            {"Рекорд клеток", Long.toString(records.getOrDefault(Stat.CELLS, 0L))},
            {"Любимая клетка", fav}};
        var plabels = new ArrayList<String>();
        for (var cell : cells) plabels.add(cell[0]);
        float pls = labelScale(c, plabels, tw - 8);
        for (int i = 0; i < 9; i++) {
            int tx = x + pad + i % 3 * (tw + gap), ty = top + i / 3 * (th + gap);
            c.box(tx, ty, tw, th, argb(host.card()), argb(host.line()));
            label(c, cells[i][0], tx + 5, ty + 4, tw - 8, th, pls, argb(host.muted()));
            String v = cells[i][1];
            float size = Math.min(i == 8 ? 1f : 1.3f, (tw - 8) / (float) Math.max(1, c.width(v, 1f)));
            if (i == 1 && v.contains("  ")) {
                String main = v.substring(0, v.indexOf(' '));
                c.text(main, tx + 5, ty + th - 17, argb(host.ink()), size);
                c.text(v.substring(v.lastIndexOf(' ') + 1), tx + 9 + c.width(main, size), ty + th - 12, argb(host.accent()), 0.8f);
            } else if (i == 8) {
                if (th >= 40 && profile.favoriteCount() > 0) {
                    c.text(v, tx + 5, ty + th - 21, argb(host.ink()), size);
                    c.text(profile.favoriteCount() + " раз", tx + 5, ty + th - 11, argb(host.muted()), 0.9f);
                } else {
                    String one = profile.favoriteCount() > 0 ? v + " · " + profile.favoriteCount() + " раз" : v;
                    c.text(one, tx + 5, ty + th - 14, argb(host.ink()), Math.min(1f, (tw - 8) / (float) Math.max(1, c.width(one, 1f))));
                }
            } else c.text(v, tx + 5, ty + th - 17, argb(host.ink()), size);
        }
        int rx = x + w - pad - rightW;
        int rh = 3 * th + 2 * gap;
        c.box(rx, top, rightW, rh, argb(host.card()), argb(host.line()));
        heading(c, host, "Последние 10 матчей", rx + 6, top + 6, rightW - 12);
        var last = profile.lastCells();
        int sx = rx + 8, sy = top + 22, sw = rightW - 16, sh = Math.max(20, rh - 78);
        if (last.size() >= 2) {
            int max = 1;
            for (int v : last) max = Math.max(max, v);
            int px = 0, py = 0;
            for (int i = 0; i < last.size(); i++) {
                int cx = sx + sw * i / (last.size() - 1), cy = sy + sh - (int) Math.round((double) sh * last.get(i) / max);
                if (i > 0) { line(c, px, py, cx, cy, argb(host.accent())); line(c, px, py + 1, cx, cy + 1, argb(host.accent())); }
                px = cx; py = cy;
            }
        } else c.text("Пока мало матчей", sx, sy + 4, argb(host.muted()), 0.9f);
        int ry = sy + sh + 8;
        c.text("клеток за матч", rx + 6, ry, argb(host.muted()), 0.9f);
        ry += 16;
        heading(c, host, "Место в рейтинге", rx + 6, ry, rightW - 12);
        ry += 12;
        rank(c, host, rx, ry, rightW, "по победам", profile.ranks().get("wins"));
        rank(c, host, rx, ry + 11, rightW, "по пути", profile.ranks().get("distance"));
    }

    private void rank(StatsCanvas c, Host host, int rx, int y, int w, String label, Integer rank) {
        c.text(label, rx + 6, y, argb(host.ink()), 0.9f);
        String v = rank == null || rank <= 0 ? "-" : StatsFormat.place(rank);
        c.text(v, rx + w - 6 - c.width(v, 0.9f), y, argb(host.muted()), 0.9f);
    }

    private String nameOf(UUID id) {
        for (var p : players) if (p.player() != null && p.player().equals(id)) return p.name();
        return "";
    }
}
