package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.EngineWire;
import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Итоги (prototype V.results): winner strip, podium rows per team, the final card and the actions. */
final class NightResultsPage implements NightSections.Page {
    private static final int ROW_H = 36, ROW_GAP = 4, LIST_X = 9, LIST_W = 216, CARD_X = 233, CELL = 21, CELL_GAP = 2;

    /** One podium row: a team, or a player when the match had no teams. */
    private record Row(int place, String name, int color, String members, int cells, int lines, boolean mine) {}

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private ItogiData.Match cached;
    private EngineWire.State cachedState;
    private List<Row> rows = List.of();
    private String award = "";
    private int listContent;

    @Override public String title() { return "Итоги"; }
    @Override public String icon() { return "podium"; }
    @Override public boolean available(NightSections.Host host) { return NightAfterPages.matchAvailable(host); }
    @Override public String hint(NightSections.Host host) { return "Итоги сохраняются в Историю"; }

    @Override
    public void reset(NightSections.Host host) {
        scroll.offset = 0;
        cached = null;
    }

    private void build(NightSections.Host host, ItogiData.Match m) {
        cached = m;
        cachedState = EngineClient.state();
        UUID me = NightAfterPages.me(host);
        var mine = NightAfterPages.player(m, me);
        var out = new ArrayList<Row>();
        // live OVER phase of the own engine: its places carry the lines too
        java.util.Map<String, EngineWire.Place> places = new java.util.HashMap<>();
        var state = EngineClient.state();
        if (host.stage() == NightSections.Stage.AFTER && NightAfterPages.live(host.view()) && state != null && state.places() != null) {
            for (var p : state.places()) places.put(p.team(), p);
        }
        if (m.teams() != null && !m.teams().isEmpty()) {
            for (var t : m.teams()) {
                var names = new ArrayList<String>();
                if (t.members() != null) for (UUID id : t.members()) {
                    var p = NightAfterPages.player(m, id);
                    if (p != null) names.add(p.name());
                }
                var place = places.get(t.id());
                int pl = place != null ? place.place() : t.place();
                int cells = place != null ? Math.max(place.cells(), t.cells()) : t.cells();
                boolean own = mine != null && t.id().equals(mine.teamId());
                out.add(new Row(pl, t.name(), t.color(), String.join(", ", names), cells, place != null ? place.lines() : -1, own));
            }
        } else if (m.players() != null) {
            for (var p : m.players()) {
                out.add(new Row(p.place(), p.name(), p.color(), "", p.cells(), -1, p.id().equals(me)));
            }
        }
        out.sort(Comparator.comparingInt((Row r) -> r.place() > 0 ? r.place() : Integer.MAX_VALUE)
            .thenComparing(Comparator.comparingInt(Row::cells).reversed()));
        rows = List.copyOf(out);
        award = "";
        if (me != null && m.players() != null) {
            try {
                var titles = new ArrayList<String>();
                for (var n : NominationsCore.nominations(NominationsCore.entries(m, false))) {
                    for (var e : n.winners()) if (me.equals(e.head())) { titles.add("«" + n.title() + "»"); break; }
                }
                if (!titles.isEmpty()) award = (titles.size() == 1 ? "Награда " : "Награды ") + String.join(", ", titles);
            } catch (RuntimeException ignored) {
                award = "";
            }
        }
    }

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
        if (m != cached || EngineClient.state() != cachedState) build(host, m);
        UUID me = NightAfterPages.me(host);
        var mine = NightAfterPages.player(m, me);

        // strip
        var kpis = new ArrayList<NightKit.Kpi>();
        // a stopped match gives every team place 0: no winner then, and no invented places
        Row winner = rows.isEmpty() || rows.get(0).place() != 1 ? null : rows.get(0);
        kpis.add(new NightKit.Kpi("Победитель", winner == null ? "Нет" : winner.name(), winner == null ? 0 : NightAfterPages.opaque(winner.color())));
        kpis.add(new NightKit.Kpi("Игра", m.goal() == null || m.goal().isEmpty() ? "-" : m.goal(), 0));
        kpis.add(new NightKit.Kpi("Длился", NightKit.clock(m.durationSec()), 0));
        String place = "-";
        for (var r : rows) if (r.mine()) place = r.place() > 0 ? String.valueOf(r.place()) : "-";
        kpis.add(new NightKit.Kpi("Ваше место", place, 0));
        NightKit.strip(g, f, kpis);
        NightKit.split(g);

        drawRows(g, f, mx, my);
        drawCard(g, host, f, m, mx, my);
        drawDetail(g, host, f, m, mine, mx, my);
    }

    private void drawRows(GuiGraphicsExtractor g, Font f, int mx, int my) {
        int top = NightKit.BODY_Y + 7, bottom = NightKit.BOTTOM - 2;
        listContent = rows.size() * (ROW_H + ROW_GAP) - ROW_GAP;
        scroll.clamp(listContent, bottom - top);
        if (rows.isEmpty()) {
            NightKit.empty(g, f, "В этом матче не было команд", LIST_X, top, LIST_W, 60);
            return;
        }
        g.enableScissor(LIST_X, top, LIST_X + LIST_W + 4, bottom);
        for (int i = 0; i < rows.size(); i++) {
            var r = rows.get(i);
            int y = top + i * (ROW_H + ROW_GAP) - scroll.offset;
            if (y + ROW_H < top || y > bottom) continue;
            NightKit.card(g, LIST_X, y, LIST_W, ROW_H, NightShell.RAISE);
            g.fill(LIST_X + 2, y + 2, LIST_X + 6, y + ROW_H - 2, NightAfterPages.opaque(r.color()));
            if (r.mine()) NightKit.ring(g, LIST_X, y, LIST_W, ROW_H, 2, NightShell.GOLD);
            String pl = r.place() > 0 ? String.valueOf(r.place()) : "-";
            g.pose().pushMatrix();
            g.pose().translate(LIST_X + 12, y + 11).scale(1.5f);
            NightAfterPages.bold(g, f, pl, 0, 0, r.place() > 0 ? NightShell.INK : NightShell.MUTED);
            g.pose().popMatrix();
            String score = r.cells() + " кл." + (r.lines() >= 0 ? " · " + r.lines() + " лин." : "");
            int sw = f.width(score);
            int tx = LIST_X + 30;
            int room = LIST_X + LIST_W - 8 - sw - 6 - tx;
            boolean twoLines = !r.members().isEmpty();
            NightKit.title(g, f, r.name(), tx, y + (twoLines ? 8 : 14), room, NightShell.INK);
            if (twoLines) NightKit.small(g, f, r.members(), tx, y + 21, room, NightShell.MUTED);
            g.text(f, score, LIST_X + LIST_W - 8 - sw, y + 14, NightShell.INK, false);
        }
        g.disableScissor();
        NightAfterPages.scrollBar(g, LIST_X + LIST_W + 1, top, bottom - top, listContent, bottom - top, scroll.offset);
    }

    private void drawCard(GuiGraphicsExtractor g, NightSections.Host host, Font f, ItogiData.Match m, int mx, int my) {
        int top = NightKit.BODY_Y + 7;
        var cells = m.cells();
        if (cells == null || cells.isEmpty()) {
            NightKit.empty(g, f, "Карточка этого матча не сохранилась", CARD_X, top, 113, 60);
            return;
        }
        int size = Math.max(1, (int) Math.round(Math.sqrt(cells.size())));
        for (int i = 0; i < cells.size(); i++) {
            var c = cells.get(i);
            int x = CARD_X + (i % size) * (CELL + CELL_GAP);
            int y = top + (i / size) * (CELL + CELL_GAP);
            if (x + CELL > NightKit.CR + 2) continue;
            var by = c.capturedBy() == null ? List.<String>of() : c.capturedBy();
            int fill = NightShell.RAISE;
            if (!by.isEmpty()) {
                var t = NightAfterPages.team(m, by.get(0));
                if (t != null) fill = mix(t.color(), NightShell.RAISE);
            }
            boolean hover = NightAfterPages.over(mx, my, x, y, CELL, CELL);
            NightKit.card(g, x, y, CELL, CELL, hover ? NightShell.HOVER : fill);
            NightAfterPages.item(g, NightAfterPages.cellStack(c.item()), x + 3, y + 2, 15);
            int px = x + 2;
            for (String id : by) {
                var t = NightAfterPages.team(m, id);
                if (t == null || px > x + CELL - 5) continue;
                NightKit.dot(g, px, y + CELL - 6, 4, t.color());
                px += 4;
            }
            if (hover) {
                var names = new ArrayList<String>();
                for (String id : by) {
                    var t = NightAfterPages.team(m, id);
                    names.add(t != null ? t.name() : id);
                }
                String who = by.isEmpty() ? "никто не закрыл" : "закрыли: " + String.join(", ", names);
                if (!by.isEmpty() && c.t() >= 0) who += " · " + NightKit.clock(c.t());
                host.tooltip(NightAfterPages.cellName(c.item()) + " · " + who);
            }
        }
    }

    /** 35 % of the team colour over the card fill (prototype .cell.mine). */
    private static int mix(int rgb, int base) {
        int r = ((rgb >> 16 & 255) * 35 + (base >> 16 & 255) * 65) / 100;
        int gg = ((rgb >> 8 & 255) * 35 + (base >> 8 & 255) * 65) / 100;
        int b = ((rgb & 255) * 35 + (base & 255) * 65) / 100;
        return 0xFF000000 | r << 16 | gg << 8 | b;
    }

    private void drawDetail(GuiGraphicsExtractor g, NightSections.Host host, Font f, ItogiData.Match m, ItogiData.Player mine,
            int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = NightKit.BODY_Y + 8;
        NightKit.title(g, f, "Итоги матча", x, y, w, NightShell.INK);
        y += 14;
        String line = mine == null ? "Ты не играл в этом матче."
            : "Ты закрыл " + mine.cells() + " " + NightKit.plural(mine.cells(), "клетку", "клетки", "клеток") + ".";
        y = NightKit.wrap(g, f, line, x, y, w, NightShell.INK, 3);
        if (!award.isEmpty()) y = NightKit.wrap(g, f, award + ".", x, y, w, NightShell.GOLD, 3);
        y += 6;
        var view = host.view();
        NightAfterPages.button(g, f, hits, x, y, w, 18, "Сохранить картинку", NightShell.Style.PRIMARY, true, mx, my,
            () -> host.toast(ItogiExport.save(host.minecraft(), m)));
        y += 22;
        boolean history = !NightAfterPages.live(view);
        NightAfterPages.button(g, f, hits, x, y, w, 18, history ? "Вся сводка" : "Вся статистика", NightShell.Style.PLAIN, true, mx, my,
            () -> host.openLegacy(history ? "summary" : "stats"));
        y += 22;
        if (host.host() && host.stage() == NightSections.Stage.AFTER && !history) {
            y += 4;
            NightShell.heading(g, f, "Ты ведущий", x, y, NightShell.MUTED);
            y += 13;
            boolean engine = EngineClient.active();
            NightAfterPages.button(g, f, hits, x, y, w, 24, "Вернуть всех в лобби", NightShell.Style.START, engine && EngineClient.canStart(), mx, my,
                () -> {
                    EngineClient.toLobby();
                    host.toast("Отправлено: все возвращаются в лобби");
                });
            y += 28;
            NightAfterPages.button(g, f, hits, x, y, w, 18, "Изменить правила", NightShell.Style.PLAIN, true, mx, my,
                () -> {
                    NightHostPage.openEditor();
                    host.open(NightSections.HOST);
                });
        }
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (mx < LIST_X || mx >= LIST_X + LIST_W + 4 || my < NightKit.BODY_Y) return false;
        return scroll.wheel(amount, ROW_H + ROW_GAP, listContent, NightKit.BOTTOM - 2 - NightKit.BODY_Y - 7);
    }
}
