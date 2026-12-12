package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiData.Stat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Статистика (prototype V.stats): one table per statistics category of the match (players, teams, card cells, coins,
 * distances, deaths and mobs), the selected row on the right. The categories with data are the sub-sections of the
 * drilled rail; chips under the strip only when the rail shows the main sections.
 */
final class NightStatsPage implements NightSections.Page {
    private static final String PLAYERS = "players", TEAMS = "teams", CELLS = "cells", COINS = "coins", PATH = "path",
        SURVIVAL = "survival";
    /** Selection kinds: the player tables share one selected player. */
    private static final String K_PLAYER = "player", K_TEAM = "team", K_CELL = "cell";
    private static final int CHIPS_Y = 84, ROW = 18;
    private static final String[] WALKISH = {Stat.WALK, Stat.SPRINT, Stat.CROUCH, Stat.SWIM, Stat.UNDERWATER, Stat.ON_WATER};

    /** One value cell of a row; dot = team colour square before the text, -1 none. */
    private record Val(String text, int color, int dot) {
        Val(String text, int color) { this(text, color, -1); }
    }

    /** One table row: player head, card item or team square before the name, then the values. */
    private record Line(String key, UUID head, String item, int dot, String name, int color, List<Val> vals) {}

    /** One category: its rail entry, table columns, rows, strip cards and the empty text. */
    private record Table(String id, String label, String icon, String kind, int[] cols, String[] heads, List<Line> lines,
            List<NightKit.Kpi> kpis, String empty, String hint) {}

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private final Map<String, String> selected = new HashMap<>();
    private ItogiData.Match cached;
    private final Map<String, Table> tables = new LinkedHashMap<>();
    private final Map<String, NominationsCore.Entry> players = new HashMap<>();
    private final Map<String, NominationsCore.Entry> teams = new HashMap<>();
    private String sub = PLAYERS;
    private int top = CHIPS_Y + 15;

    @Override public String title() { return "Статистика"; }
    @Override public String icon() { return "stats"; }
    @Override public boolean available(NightSections.Host host) { return NightAfterPages.matchAvailable(host); }

    @Override
    public String hint(NightSections.Host host) {
        var t = table();
        return t == null ? "Клик по игроку · подробности справа" : t.hint();
    }

    @Override
    public void reset(NightSections.Host host) {
        scroll.offset = 0;
        cached = null;
    }

    // ---- sub-sections ----

    @Override
    public List<NightSections.Sub> subs(NightSections.Host host) {
        var view = host.view();
        var m = view == null ? null : view.match();
        if (m == null) return List.of();
        ensure(host, m);
        if (tables.size() < 2) return List.of();
        var out = new ArrayList<NightSections.Sub>(tables.size());
        for (var t : tables.values()) out.add(new NightSections.Sub(t.id(), t.icon(), t.label()));
        return out;
    }

    @Override public String sub(NightSections.Host host) { return tables.containsKey(sub) ? sub : PLAYERS; }

    @Override
    public void openSub(NightSections.Host host, String id) {
        if (id == null || id.equals(sub)) return;
        sub = id;
        scroll.offset = 0;
    }

    private Table table() {
        var t = tables.get(sub);
        return t != null ? t : tables.get(PLAYERS);
    }

    // ---- data ----

    private void ensure(NightSections.Host host, ItogiData.Match m) {
        if (m != cached) build(host, m);
    }

    private static long dist(NominationsCore.Entry e) {
        long total = e.stat(Stat.DISTANCE);
        if (total > 0) return total;
        for (var key : WALKISH) total += e.stat(key);
        return total;
    }

    private static long riding(NominationsCore.Entry e) {
        long r = e.stat(Stat.RIDING);
        return r > 0 ? r : e.stat(Stat.HORSE) + e.stat(Stat.PIG);
    }

    private static String km(long blocks) { return NominationsCore.km(blocks); }

    private static String group(long v) { return NominationsCore.group(v); }

    private static String clock(int sec) { return sec < 0 ? "-" : StatsFormat.duration(sec); }

    private static int opaque(int rgb) { return NightAfterPages.opaque(rgb); }

    /** Coin movements of a player in time order: the ledger, or the quest rewards of older archives. */
    private static List<ItogiData.CoinGain> ledger(ItogiData.Match m, UUID id) {
        var out = new ArrayList<ItogiData.CoinGain>();
        if (id == null) return out;
        if (m.coinLog() != null) {
            for (var c : m.coinLog()) if (id.equals(c.player())) out.add(c);
        } else if (m.events() != null) {
            for (var ev : m.events()) {
                if (!"QUEST".equals(ev.kind()) || ev.coins() <= 0 || !id.equals(ev.actor())) continue;
                String text = ev.text() == null ? "" : ev.text();
                int open = text.indexOf('«'), close = text.lastIndexOf('»');
                out.add(new ItogiData.CoinGain(ev.t(), ev.actor(), ev.coins(), "quest",
                    open >= 0 && close > open ? text.substring(open + 1, close) : text));
            }
        }
        out.sort(Comparator.comparingInt(ItogiData.CoinGain::t));
        return out;
    }

    private void build(NightSections.Host host, ItogiData.Match m) {
        cached = m;
        tables.clear();
        players.clear();
        teams.clear();
        var rows = new ArrayList<NominationsCore.Entry>();
        try {
            rows.addAll(NominationsCore.entries(m, false));
        } catch (RuntimeException ignored) {
            // broken archive: empty tables
        }
        rows.sort(Comparator.comparingInt(NominationsCore.Entry::cells).reversed()
            .thenComparing(Comparator.comparingInt(NominationsCore.Entry::coins).reversed())
            .thenComparing(NominationsCore.Entry::name, String.CASE_INSENSITIVE_ORDER));
        for (var e : rows) if (e.head() != null) players.put(e.head().toString(), e);
        playersTable(m, rows);
        teamsTable(m);
        cellsTable(m);
        coinsTable(m, rows);
        pathTable(m, rows);
        survivalTable(rows);
        // the selected player: the one the window selected, else me, else the first row
        UUID me = NightAfterPages.me(host);
        String pick = null;
        if (host.view() != null && host.view().selectedPlayer() != null) pick = host.view().selectedPlayer().toString();
        else if (me != null && players.containsKey(me.toString())) pick = me.toString();
        if (pick == null || !players.containsKey(pick)) pick = rows.isEmpty() || rows.get(0).head() == null ? null : rows.get(0).head().toString();
        selected.put(K_PLAYER, pick);
        selected.remove(K_TEAM);
        selected.remove(K_CELL);
    }

    private void add(Table t) { tables.put(t.id(), t); }

    private static Line playerLine(NominationsCore.Entry e, List<Val> vals) {
        return new Line(e.head() == null ? e.id() : e.head().toString(), e.head(), null, -1, e.name(), opaque(e.color()), vals);
    }

    private void playersTable(ItogiData.Match m, List<NominationsCore.Entry> rows) {
        int cells = 0, coins = 0, deaths = 0;
        var lines = new ArrayList<Line>();
        for (var e : rows) {
            coins += e.coins();
            deaths += (int) e.stat(Stat.DEATHS);
            var p = NightAfterPages.player(m, e.head());
            var team = p == null ? null : NightAfterPages.team(m, p.teamId());
            var vals = new ArrayList<Val>();
            vals.add(team == null ? new Val("-", NightShell.MUTED) : new Val(team.name(), NightShell.INK, team.color()));
            vals.add(new Val(String.valueOf(e.cells()), NightShell.INK));
            vals.add(new Val(km(dist(e)), NightShell.INK));
            vals.add(new Val(String.valueOf(e.stat(Stat.DEATHS)), NightShell.INK));
            vals.add(new Val(group(e.coins()), NightShell.GOLD));
            lines.add(playerLine(e, vals));
        }
        if (m.cells() != null && !m.cells().isEmpty()) {
            for (var c : m.cells()) if (c.capturedBy() != null && !c.capturedBy().isEmpty()) cells++;
        } else {
            for (var e : rows) cells += e.cells();
        }
        add(new Table(PLAYERS, "Игроки", "stats", K_PLAYER, new int[] {9, 120, 188, 226, 276, 312},
            new String[] {"Игрок", "Команда", "Клетки", "Прошёл", "Смерти", "Монеты"}, lines,
            List.of(new NightKit.Kpi("Всего клеток", String.valueOf(cells), 0),
                new NightKit.Kpi("Монет заработано", group(coins), NightShell.GOLD),
                new NightKit.Kpi("Смертей", String.valueOf(deaths), 0)),
            "В этом матче нет данных об игроках", "Клик по игроку · подробности справа"));
    }

    private void teamsTable(ItogiData.Match m) {
        if (m.teams() == null || m.teams().size() < 2) return;
        var list = new ArrayList<NominationsCore.Entry>();
        try {
            list.addAll(NominationsCore.entries(m, true));
        } catch (RuntimeException ignored) {
            return;
        }
        list.sort(Comparator.<NominationsCore.Entry>comparingInt(e -> e.place() <= 0 ? 999 : e.place())
            .thenComparing(Comparator.comparingInt(NominationsCore.Entry::cells).reversed()));
        var lines = new ArrayList<Line>();
        for (var e : list) {
            teams.put(e.id(), e);
            var team = NightAfterPages.team(m, e.id());
            int members = team == null || team.members() == null ? 0 : team.members().size();
            var vals = new ArrayList<Val>();
            vals.add(new Val(e.name(), opaque(e.color()), e.color()));
            vals.add(new Val(String.valueOf(members), NightShell.INK));
            vals.add(new Val(String.valueOf(e.cells()), NightShell.INK));
            vals.add(new Val(km(dist(e)), NightShell.INK));
            vals.add(new Val(group(e.coins()), NightShell.GOLD));
            lines.add(new Line(e.id(), null, null, -1, e.place() > 0 ? String.valueOf(e.place()) : "-", NightShell.MUTED, vals));
        }
        if (lines.isEmpty()) return;
        var lead = list.get(0);
        add(new Table(TEAMS, "Команды", "teams", K_TEAM, new int[] {9, 36, 170, 220, 262, 306},
            new String[] {"Место", "Команда", "Игроков", "Клетки", "Прошли", "Монеты"}, lines,
            List.of(new NightKit.Kpi("Команд", String.valueOf(list.size()), 0),
                new NightKit.Kpi("Первое место", lead.name(), lead.color() & 0xFFFFFF),
                new NightKit.Kpi("Клеток у лидера", String.valueOf(lead.cells()), 0)),
            "Команд в этом матче нет", "Клик по команде · подробности справа"));
    }

    private void cellsTable(ItogiData.Match m) {
        if (m.cells() == null || m.cells().isEmpty()) return;
        var order = new ArrayList<Integer>();
        for (int i = 0; i < m.cells().size(); i++) if (m.cells().get(i) != null) order.add(i);
        order.sort(Comparator.comparingInt(i -> {
            int t = m.cells().get(i).t();
            return t < 0 ? Integer.MAX_VALUE : t;
        }));
        int closed = 0, first = -1, last = -1;
        var lines = new ArrayList<Line>();
        for (int i : order) {
            var c = m.cells().get(i);
            boolean done = c.capturedBy() != null && !c.capturedBy().isEmpty();
            var vals = new ArrayList<Val>();
            if (done) {
                closed++;
                if (c.t() >= 0) {
                    if (first < 0 || c.t() < first) first = c.t();
                    last = Math.max(last, c.t());
                }
                var p = NightAfterPages.player(m, c.firstPlayer());
                var team = firstTeam(m, c);
                vals.add(p == null ? new Val("-", NightShell.MUTED) : new Val(p.name(), opaque(p.color())));
                vals.add(team == null ? new Val("-", NightShell.MUTED) : new Val(team.name(), NightShell.INK, team.color()));
                vals.add(new Val(clock(c.t()), NightShell.INK));
            } else {
                vals.add(new Val("не закрыта", NightShell.MUTED));
                vals.add(new Val("", NightShell.MUTED));
                vals.add(new Val("-", NightShell.MUTED));
            }
            lines.add(new Line(String.valueOf(i), null, c.item(), -1, NightAfterPages.cellName(c.item()), done ? NightShell.INK : NightShell.MUTED, vals));
        }
        add(new Table(CELLS, "Клетки", "cells", K_CELL, new int[] {9, 170, 244, 306},
            new String[] {"Клетка", "Первым", "Команда", "Время"}, lines,
            List.of(new NightKit.Kpi("Закрыто клеток", closed + " из " + lines.size(), 0),
                new NightKit.Kpi("Первая клетка", clock(first), 0),
                new NightKit.Kpi("Последняя клетка", clock(last), 0)),
            "Клеток карточки в этом матче нет", "Клик по клетке · подробности справа"));
    }

    /** Team that closed a cell first: the first player's team, else the first team listed. */
    private static ItogiData.Team firstTeam(ItogiData.Match m, ItogiData.Cell c) {
        var p = NightAfterPages.player(m, c.firstPlayer());
        var team = p == null ? null : NightAfterPages.team(m, p.teamId());
        if (team == null && c.capturedBy() != null && !c.capturedBy().isEmpty()) team = NightAfterPages.team(m, c.capturedBy().get(0));
        return team;
    }

    private void coinsTable(ItogiData.Match m, List<NominationsCore.Entry> rows) {
        var spentMap = MatchInsights.spent(m);
        record Row(NominationsCore.Entry e, long earned, long spent) {}
        var list = new ArrayList<Row>();
        long earnedAll = 0, spentAll = 0;
        for (var e : rows) {
            long earned = 0, spent = 0;
            if (m.coinLog() != null) {
                for (var c : ledger(m, e.head())) {
                    if (c.amount() > 0) earned += c.amount();
                    else spent -= c.amount();
                }
            } else {
                earned = e.coins();
                spent = e.head() == null ? 0 : spentMap.getOrDefault(e.head(), 0);
            }
            earnedAll += earned;
            spentAll += spent;
            list.add(new Row(e, earned, spent));
        }
        if (earnedAll == 0 && spentAll == 0) return;
        int buys = 0;
        if (m.coinLog() != null) {
            for (var c : m.coinLog()) if (c.amount() < 0) buys++;
        } else if (m.events() != null) {
            for (var ev : m.events()) if ("SABOTAGE".equals(ev.kind()) || "SCAN".equals(ev.kind())) buys++;
        }
        list.sort(Comparator.comparingLong(Row::earned).reversed().thenComparing(r -> r.e().name(), String.CASE_INSENSITIVE_ORDER));
        var lines = new ArrayList<Line>();
        for (var r : list) {
            long net = r.earned() - r.spent();
            lines.add(playerLine(r.e(), List.of(new Val("+" + group(r.earned()), NightShell.GOLD),
                new Val(r.spent() > 0 ? "-" + group(r.spent()) : "0", r.spent() > 0 ? NightShell.ROSE : NightShell.MUTED),
                new Val((net > 0 ? "+" : "") + group(net), net >= 0 ? NightShell.INK : NightShell.ROSE))));
        }
        add(new Table(COINS, "Монеты", "coins", K_PLAYER, new int[] {9, 150, 220, 284},
            new String[] {"Игрок", "Заработал", "Потратил", "Итог"}, lines,
            List.of(new NightKit.Kpi("Заработано", group(earnedAll), NightShell.GOLD),
                new NightKit.Kpi("Потрачено", group(spentAll), 0),
                new NightKit.Kpi("Покупок", String.valueOf(buys), 0)),
            "Монет в этом матче не было", "Клик по игроку · все движения монет справа"));
    }

    private void pathTable(ItogiData.Match m, List<NominationsCore.Entry> rows) {
        var list = new ArrayList<>(rows);
        list.sort(Comparator.comparingLong(NightStatsPage::dist).reversed());
        long total = 0, chunks = 0;
        for (var e : list) {
            total += dist(e);
            chunks += e.stat(Stat.CHUNKS);
        }
        if (total <= 0) return;
        if (m.chunks() != null && !m.chunks().isEmpty()) chunks = m.chunks().size();
        var lines = new ArrayList<Line>();
        for (var e : list) {
            lines.add(playerLine(e, List.of(new Val(km(e.stat(Stat.WALK)), NightShell.INK),
                new Val(km(e.stat(Stat.SPRINT)), NightShell.INK),
                new Val(km(NominationsCore.fish(e)), NightShell.INK),
                new Val(km(e.stat(Stat.BOAT)), NightShell.INK),
                new Val(km(e.stat(Stat.ELYTRA)), NightShell.INK))));
        }
        var best = list.get(0);
        add(new Table(PATH, "Путь", "tracks", K_PLAYER, new int[] {9, 112, 158, 204, 250, 296},
            new String[] {"Игрок", "Пешком", "Бегом", "Вплавь", "Лодка", "Элитры"}, lines,
            List.of(new NightKit.Kpi("Пройдено всеми", km(total), 0),
                new NightKit.Kpi("Больше всех", best.name(), best.color() & 0xFFFFFF),
                new NightKit.Kpi("Чанков открыто", group(chunks), 0)),
            "Пути в этом матче не записаны", "Клик по игроку · весь путь справа"));
    }

    private void survivalTable(List<NominationsCore.Entry> rows) {
        long deaths = 0, mobs = 0, blocks = 0;
        for (var e : rows) {
            deaths += e.stat(Stat.DEATHS);
            mobs += e.stat(Stat.MOB_KILLS);
            blocks += e.stat(Stat.BLOCKS_MINED);
        }
        if (deaths == 0 && mobs == 0 && blocks == 0) return;
        var list = new ArrayList<>(rows);
        list.sort(Comparator.comparingLong((NominationsCore.Entry e) -> e.stat(Stat.MOB_KILLS)).reversed()
            .thenComparing(Comparator.comparingLong((NominationsCore.Entry e) -> e.stat(Stat.BLOCKS_MINED)).reversed()));
        var lines = new ArrayList<Line>();
        for (var e : list) {
            lines.add(playerLine(e, List.of(new Val(String.valueOf(e.stat(Stat.DEATHS)), NightShell.INK),
                new Val(group(e.stat(Stat.MOB_KILLS)), NightShell.INK),
                new Val(group(e.stat(Stat.BLOCKS_MINED)), NightShell.INK),
                new Val(group(e.stat(Stat.JUMPS)), NightShell.INK))));
        }
        add(new Table(SURVIVAL, "Выживание", "skull", K_PLAYER, new int[] {9, 140, 190, 244, 298},
            new String[] {"Игрок", "Смерти", "Мобы", "Блоки", "Прыжки"}, lines,
            List.of(new NightKit.Kpi("Смертей", group(deaths), 0),
                new NightKit.Kpi("Мобов убито", group(mobs), 0),
                new NightKit.Kpi("Блоков добыто", group(blocks), 0)),
            "Смертей, мобов и блоков в этом матче нет", "Клик по игроку · причины смерти и добыча справа"));
    }

    // ---- drawing ----

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        Font f = host.font();
        var view = host.view();
        var m = view == null ? null : view.match();
        if (m == null) {
            NightAfterPages.drawLoading(g, f, view);
            return;
        }
        ensure(host, m);
        var t = table();
        if (t == null) {
            NightAfterPages.drawLoading(g, f, view);
            return;
        }
        NightKit.strip(g, f, t.kpis());
        NightKit.split(g);
        // categories as chips, unless the rail lists them: then the table takes the chips' row
        boolean drilled = tables.size() >= 2 && host.drilled();
        if (tables.size() >= 2 && !drilled) chips(g, f, t, mx, my);
        int headY = drilled || tables.size() < 2 ? CHIPS_Y : CHIPS_Y + 18;
        top = headY + 15;
        if (t.lines().isEmpty()) {
            NightKit.empty(g, f, t.empty(), NightKit.CX, headY, NightKit.CR - NightKit.CX, 120);
            return;
        }
        NightKit.tableHead(g, f, headY, t.cols(), t.heads());
        int bottom = NightKit.BOTTOM - 2;
        int content = t.lines().size() * ROW;
        scroll.clamp(content, bottom - top);
        String sel = current(t);
        g.enableScissor(NightKit.CX - 4, top, NightKit.CR + 4, bottom);
        for (int i = 0; i < t.lines().size(); i++) {
            var line = t.lines().get(i);
            int y = top + i * ROW - scroll.offset;
            if (y + ROW < top || y > bottom) continue;
            boolean hover = my >= top && my < bottom && NightAfterPages.over(mx, my, NightKit.CX - 4, y, NightKit.CR - NightKit.CX + 4, ROW - 1);
            NightKit.row(g, NightKit.CX - 4, y, NightKit.CR - NightKit.CX + 4, ROW - 1, line.key().equals(sel), hover);
            drawLine(g, host, f, t, line, y);
            final String key = line.key();
            hits.add(NightKit.CX - 4, Math.max(y, top), NightKit.CR - NightKit.CX + 4, Math.min(y + ROW, bottom) - Math.max(y, top),
                () -> selected.put(t.kind(), key));
        }
        g.disableScissor();
        NightAfterPages.scrollBar(g, NightKit.CR + 2, top, bottom - top, content, bottom - top, scroll.offset);
        if (sel == null) return;
        switch (t.id()) {
            case TEAMS -> {
                var e = teams.get(sel);
                if (e != null) drawTeam(g, host, f, m, e, mx, my);
            }
            case CELLS -> {
                int index = parse(sel);
                if (index >= 0 && index < m.cells().size()) drawCell(g, host, f, m, m.cells().get(index), mx, my);
            }
            default -> {
                var e = players.get(sel);
                if (e == null) break;
                switch (t.id()) {
                    case COINS -> drawCoins(g, host, f, m, e);
                    case PATH -> drawPath(g, host, f, e, mx, my);
                    case SURVIVAL -> drawSurvival(g, host, f, e);
                    default -> drawPlayer(g, host, f, m, e, mx, my);
                }
            }
        }
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Selected row key of the table, the first row when the stored one is not in it. */
    private String current(Table t) {
        String key = selected.get(t.kind());
        for (var line : t.lines()) if (line.key().equals(key)) return key;
        String first = t.lines().isEmpty() ? null : t.lines().get(0).key();
        if (first != null) selected.put(t.kind(), first);
        return first;
    }

    private void chips(GuiGraphicsExtractor g, Font f, Table shown, int mx, int my) {
        int cx = NightKit.CX;
        for (var t : tables.values()) {
            int w = NightKit.chipWidth(f, t.label());
            if (cx + w > NightKit.CR) break;
            boolean hover = NightAfterPages.over(mx, my, cx, CHIPS_Y, w, 13);
            NightKit.chip(g, f, cx, CHIPS_Y, t.label(), t == shown, hover);
            String id = t.id();
            hits.add(cx, CHIPS_Y, w, 13, () -> {
                if (!id.equals(sub)) {
                    sub = id;
                    scroll.offset = 0;
                }
            });
            cx += w + 4;
        }
    }

    private static void drawLine(GuiGraphicsExtractor g, NightSections.Host host, Font f, Table t, Line line, int y) {
        int[] cols = t.cols();
        int ty = y + 5;
        int nx = cols[0];
        if (line.head() != null) {
            NightAfterPages.head(g, host, line.head(), nx, y + 4, 8);
            nx += 12;
        } else if (line.item() != null) {
            NightAfterPages.item(g, NightAfterPages.cellStack(line.item()), nx, y + 1, 15);
            nx += 19;
        } else if (line.dot() >= 0) {
            NightKit.dot(g, nx, y + 5, 7, line.dot());
            nx += 10;
        }
        NightKit.cut(g, f, line.name(), nx, ty, cols[1] - nx - 4, line.color());
        for (int c = 0; c < line.vals().size() && c + 1 < cols.length; c++) {
            var v = line.vals().get(c);
            int x = cols[c + 1];
            int right = c + 2 < cols.length ? cols[c + 2] - 4 : NightKit.CR - 2;
            if (v.dot() >= 0) {
                NightKit.dot(g, x, y + 5, 7, v.dot());
                NightKit.cut(g, f, v.text(), x + 10, ty, right - x - 10, v.color());
            } else {
                NightKit.cut(g, f, v.text(), x, ty, right - x, v.color());
            }
        }
    }

    // ---- detail column ----

    /** Head and name at the top of the detail column; returns the next y. */
    private static int who(GuiGraphicsExtractor g, NightSections.Host host, Font f, NominationsCore.Entry e) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = NightKit.BODY_Y + 8;
        NightAfterPages.head(g, host, e.head(), x + 1, y + 1, 16);
        NightKit.title(g, f, e.name(), x + 24, y + 5, w - 24, opaque(e.color()));
        return y + 24;
    }

    /** Muted label at the left, ink value at the right of the detail column; returns the next y. */
    private static int pair(GuiGraphicsExtractor g, Font f, String label, String value, int y, int valueColor) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int vw = f.width(value);
        NightKit.cut(g, f, label, x, y, w - vw - 6, NightShell.MUTED);
        g.text(f, value, x + w - vw, y, valueColor, false);
        return y + 11;
    }

    private void drawPlayer(GuiGraphicsExtractor g, NightSections.Host host, Font f, ItogiData.Match m, NominationsCore.Entry e,
            int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = who(g, host, f, e);
        var p = NightAfterPages.player(m, e.head());
        var team = p == null ? null : NightAfterPages.team(m, p.teamId());
        if (team != null) {
            NightKit.dot(g, x, y, 8, team.color());
            NightKit.cut(g, f, "Команда " + team.name() + (team.place() > 0 ? " · " + team.place() + " место" : ""), x + 12, y, w - 12, NightShell.MUTED);
            y += 14;
        }
        long deaths = e.stat(Stat.DEATHS);
        String line = "Клеток " + e.cells() + ", прошёл " + km(dist(e)) + ", смертей " + deaths + ", монет " + group(e.coins()) + ".";
        y = NightKit.wrap(g, f, line, x, y, w, NightShell.INK, 4) + 8;
        var view = host.view();
        final UUID id = e.head();
        NightAfterPages.button(g, f, hits, x, y, w, 18, "Маршрут на карте", NightShell.Style.PRIMARY, id != null && host.legacy("map") != null, mx, my,
            () -> {
                view.selectPlayer(id);
                host.open(NightSections.MAP);
            });
        y += 22;
        NightAfterPages.button(g, f, hits, x, y, w, 18, "Вся статистика", NightShell.Style.PLAIN, true, mx, my,
            () -> host.openLegacy("stats"));
        y += 22;
        NightAfterPages.button(g, f, hits, x, y, w, 18, "Профиль за всё время", NightShell.Style.PLAIN, id != null, mx, my,
            () -> view.openProfile(id));
    }

    private void drawTeam(GuiGraphicsExtractor g, NightSections.Host host, Font f, ItogiData.Match m, NominationsCore.Entry e,
            int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = NightKit.BODY_Y + 8;
        NightKit.dot(g, x + 1, y + 2, 14, e.color());
        NightKit.title(g, f, e.name(), x + 22, y + 5, w - 22, opaque(e.color()));
        y += 24;
        if (e.place() > 0) {
            NightKit.cut(g, f, e.place() + " место", x, y, w, NightShell.MUTED);
            y += 12;
        }
        String line = "Клеток " + e.cells() + ", прошли " + km(dist(e)) + ", смертей " + e.stat(Stat.DEATHS) + ", монет " + group(e.coins()) + ".";
        y = NightKit.wrap(g, f, line, x, y, w, NightShell.INK, 4) + 8;
        NightShell.heading(g, f, "Игроки команды", x, y, NightShell.MUTED);
        y += 12;
        var team = NightAfterPages.team(m, e.id());
        var members = team == null || team.members() == null ? List.<UUID>of() : team.members();
        int shown = fit(members.size(), NightKit.BOTTOM - 26 - y, 12);
        for (int i = 0; i < shown; i++) {
            var p = NightAfterPages.player(m, members.get(i));
            if (p == null) continue;
            NightAfterPages.head(g, host, p.id(), x, y, 8);
            String value = p.cells() + " кл. · " + group(p.coins()) + " мон.";
            int vw = f.width(value);
            NightKit.cut(g, f, p.name(), x + 12, y, w - 12 - vw - 6, opaque(p.color()));
            g.text(f, value, x + w - vw, y, NightShell.MUTED, false);
            y += 12;
        }
        if (shown < members.size()) NightKit.small(g, f, "и ещё " + (members.size() - shown), x, y, w, NightShell.MUTED);
        NightAfterPages.button(g, f, hits, x, NightKit.BOTTOM - 20, w, 18, "Вся статистика", NightShell.Style.PLAIN, true, mx, my,
            () -> host.openLegacy("stats"));
    }

    private void drawCell(GuiGraphicsExtractor g, NightSections.Host host, Font f, ItogiData.Match m, ItogiData.Cell c, int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = NightKit.BODY_Y + 8;
        boolean done = c.capturedBy() != null && !c.capturedBy().isEmpty();
        NightKit.iconBox(g, x, y, 36);
        NightAfterPages.item(g, NightAfterPages.cellStack(c.item()), x + 2, y + 2, 32);
        NightKit.title(g, f, NightAfterPages.cellName(c.item()), x + 44, y + 8, w - 44, NightShell.INK);
        NightKit.small(g, f, done ? (c.t() >= 0 ? "закрыта на " + clock(c.t()) : "закрыта") : "никто не закрыл", x + 44, y + 21, w - 44,
            done ? NightShell.MINT : NightShell.MUTED);
        y += 46;
        var p = NightAfterPages.player(m, c.firstPlayer());
        if (p != null) {
            NightKit.cut(g, f, "Первым закрыл", x, y, w, NightShell.MUTED);
            y += 11;
            NightAfterPages.head(g, host, p.id(), x, y, 8);
            NightKit.cut(g, f, p.name(), x + 12, y, w - 12, opaque(p.color()));
            y += 14;
        }
        if (done) {
            NightShell.heading(g, f, "Закрыли команды", x, y, NightShell.MUTED);
            y += 12;
            var first = firstTeam(m, c);
            for (String id : c.capturedBy()) {
                if (y + 11 > NightKit.BOTTOM - 26) break;
                var team = NightAfterPages.team(m, id);
                if (team == null) continue;
                NightKit.dot(g, x, y, 8, team.color());
                String name = team.name() + (team == first && c.capturedBy().size() > 1 ? " · первыми" : "");
                NightKit.cut(g, f, name, x + 12, y, w - 12, NightShell.INK);
                y += 12;
            }
        }
        final String item = c.item();
        NightAfterPages.button(g, f, hits, x, NightKit.BOTTOM - 20, w, 18, "Как получить", NightShell.Style.PLAIN, item != null, mx, my,
            () -> {
                NightSections.focusItem(item);
                host.open(NightSections.GUIDE);
            });
    }

    private void drawCoins(GuiGraphicsExtractor g, NightSections.Host host, Font f, ItogiData.Match m, NominationsCore.Entry e) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = who(g, host, f, e);
        var list = ledger(m, e.head());
        if (list.isEmpty()) {
            NightKit.wrap(g, f, "Записей о монетах у игрока нет.", x, y, w, NightShell.MUTED, 3);
            return;
        }
        NightShell.heading(g, f, m.coinLog() == null ? "Награды за задания" : "Движение монет", x, y, NightShell.MUTED);
        y += 12;
        int shown = fit(list.size(), NightKit.BOTTOM - 4 - y, 11);
        for (int i = 0; i < shown; i++) {
            var c = list.get(i);
            String amount = (c.amount() > 0 ? "+" : "-") + group(Math.abs(c.amount()));
            int aw = f.width(amount);
            String time = StatsFormat.duration(c.t());
            int tw = Math.round(f.width(time) * .8f) + 4;
            NightKit.small(g, f, time, x, y + 1, tw, NightShell.DIM);
            NightKit.cut(g, f, c.label() == null || c.label().isEmpty() ? (c.amount() > 0 ? "Награда" : "Покупка") : c.label(),
                x + tw, y, w - tw - aw - 6, NightShell.INK);
            g.text(f, amount, x + w - aw, y, c.amount() > 0 ? NightShell.GOLD : NightShell.ROSE, false);
            y += 11;
        }
        if (shown < list.size()) NightKit.small(g, f, "и ещё " + (list.size() - shown), x, y, w, NightShell.MUTED);
    }

    /** Rows of a list that fit in room px: all, or one fewer than fit to leave a line for "и ещё N". */
    private static int fit(int count, int room, int step) {
        int rows = Math.max(0, room / step);
        return count <= rows ? count : Math.max(0, rows - 1);
    }

    private void drawPath(GuiGraphicsExtractor g, NightSections.Host host, Font f, NominationsCore.Entry e, int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = who(g, host, f, e);
        y = pair(g, f, "Пройдено всего", km(dist(e)), y, NightShell.GOLD) + 3;
        String[][] rows = {
            {"Пешком", km(e.stat(Stat.WALK))}, {"Бегом", km(e.stat(Stat.SPRINT))}, {"Крадучись", km(e.stat(Stat.CROUCH))},
            {"Вплавь", km(e.stat(Stat.SWIM) + e.stat(Stat.ON_WATER))}, {"Под водой", km(e.stat(Stat.UNDERWATER))},
            {"На лодке", km(e.stat(Stat.BOAT))}, {"Верхом", km(riding(e))}, {"На вагонетке", km(e.stat(Stat.MINECART))},
            {"На элитрах", km(e.stat(Stat.ELYTRA))}, {"Карабкался", km(e.stat(Stat.CLIMB))}, {"Упал всего", km(e.stat(Stat.FALL))},
            {"Дальше всего от старта", km(e.stat(Stat.FARTHEST) > 0 ? e.stat(Stat.FARTHEST) : Math.round(e.far()))},
            {"Чанков открыто", group(e.stat(Stat.CHUNKS))}};
        int limit = NightKit.BOTTOM - 26;
        for (var r : rows) {
            if (y + 11 > limit) break;
            if (r[1].equals("0 бл.") || r[1].equals("0")) continue;
            y = pair(g, f, r[0], r[1], y, NightShell.INK);
        }
        var view = host.view();
        final UUID id = e.head();
        NightAfterPages.button(g, f, hits, x, NightKit.BOTTOM - 20, w, 18, "Маршрут на карте", NightShell.Style.PRIMARY,
            id != null && host.legacy("map") != null, mx, my, () -> {
                view.selectPlayer(id);
                host.open(NightSections.MAP);
            });
    }

    private void drawSurvival(GuiGraphicsExtractor g, NightSections.Host host, Font f, NominationsCore.Entry e) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = who(g, host, f, e);
        var detail = e.detail() == null ? Map.<String, Map<String, Long>>of() : e.detail();
        String[][] groups = {{"deaths", "Причины смерти"}, {"mob_kills", "Убитые мобы"}, {"blocks_mined", "Добытые блоки"}};
        boolean any = false;
        for (var grp : groups) {
            var map = detail.getOrDefault(grp[0], Map.of());
            var top4 = map.entrySet().stream().filter(en -> en.getValue() > 0)
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(4).toList();
            if (top4.isEmpty() || y + 23 > NightKit.BOTTOM - 4) continue;
            any = true;
            NightShell.heading(g, f, grp[1], x, y, NightShell.MUTED);
            y += 12;
            for (var en : top4) {
                if (y + 11 > NightKit.BOTTOM - 4) break;
                String icon = grp[0].equals("blocks_mined") ? en.getKey()
                    : en.getKey().endsWith("_spawn_egg") ? en.getKey() : en.getKey() + "_spawn_egg";
                NightKit.item(g, icon, x, y - 1, 9);
                String value = group(en.getValue());
                int vw = f.width(value);
                NightKit.cut(g, f, detailName(host, grp[0], en.getKey()), x + 12, y, w - 12 - vw - 6, NightShell.INK);
                g.text(f, value, x + w - vw, y, NightShell.MUTED, false);
                y += 11;
            }
            y += 5;
        }
        if (!any) {
            String line = "Смертей " + e.stat(Stat.DEATHS) + ", мобов " + group(e.stat(Stat.MOB_KILLS)) + ", блоков "
                + group(e.stat(Stat.BLOCKS_MINED)) + ". Подробностей по видам в этом матче нет.";
            NightKit.wrap(g, f, line, x, y, w, NightShell.MUTED, 5);
        }
    }

    /** Russian name of a block, mob or death cause, the same as the old statistics panel shows. */
    private String detailName(NightSections.Host host, String kind, String id) {
        var view = host.view();
        if (view == null) return id;
        try {
            return new StatsPanel.ViewHost(view).detailName(kind, id); // fresh wrapper: the singleton page keeps no window alive
        } catch (RuntimeException ex) {
            return id;
        }
    }

    // ---- input ----

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == 0 && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        var t = table();
        if (t == null || mx >= NightKit.SPLIT || my < top) return false;
        return scroll.wheel(amount, ROW * 2, t.lines().size() * ROW, NightKit.BOTTOM - 2 - top);
    }

    @Override
    public boolean key(NightSections.Host host, net.minecraft.client.input.KeyEvent e) {
        var t = table();
        if (t == null || t.lines().isEmpty() || (e.key() != InputConstants.KEY_UP && e.key() != InputConstants.KEY_DOWN)) return false;
        String sel = current(t);
        int at = 0;
        for (int i = 0; i < t.lines().size(); i++) if (t.lines().get(i).key().equals(sel)) at = i;
        at = Math.clamp(at + (e.key() == InputConstants.KEY_UP ? -1 : 1), 0, t.lines().size() - 1);
        selected.put(t.kind(), t.lines().get(at).key());
        int y = at * ROW;
        int view = NightKit.BOTTOM - 2 - top;
        if (y < scroll.offset) scroll.offset = y;
        else if (y + ROW > scroll.offset + view) scroll.offset = y + ROW - view;
        return true;
    }
}
