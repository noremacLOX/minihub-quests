package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.BingoData.Feed;
import dev.minihub.questshud.BingoData.Phase;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questwire.EngineWire;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** "Карточка": the big card of the selected team with Bingo's scoreboard on the right; in the lobby the preview / waiting variant. */
final class BingoCardPanel implements BingoPanel {
    private final BingoDraw.Hits hits = new BingoDraw.Hits();
    private BingoDraw.Hit hover;
    /** Cell whose "Как выполнить" view replaces the scoreboard sidebar (null = scoreboard). */
    private String detailId;
    private int detailScroll;
    private int sbX, sbY, sbW, sbH;

    @Override public void reset(ItogiView view) { detailId = null; detailScroll = 0; }

    @Override public String icon() { return BingoTabs.ICON_CARD; }
    @Override public String title() { return "Карточка"; }

    /** The card shows only the player's own team; other teams are in the Команды tab. */
    static Team viewed(Snapshot s) {
        return s.mine();
    }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mx, int my, float tick) {
        Snapshot s = BingoBridge.snapshot();
        hits.clear();
        hover = null;
        if (s == null) { BingoPanel.unavailable(g, view, x, y, w, h); return; }
        Team team = viewed(s);
        BingoData.Tile detailTile = null;
        if (detailId != null && team != null) {
            for (var t : team.tiles()) if (t.id().equals(detailId)) detailTile = t;
        }
        // the "Как выполнить" view gets half of the body so its text has a comfortable line length; the card shrinks
        int sw = detailTile != null ? w / 2 : Math.clamp(w * 27L / 100, 112, 150);
        int mainW = w - sw - 6;
        sbX = x + mainW + 6; sbY = y; sbW = sw; sbH = h;
        if (detailTile != null) detail(g, view, detailTile, sbX, y, sw, h, mx, my);
        else if (s.phase() == Phase.LOBBY) { detailId = null; lobbySidebar(g, view, s, sbX, y, sw, h, mx, my); }
        else { detailId = null; sidebar(g, view, s, sbX, y, sw, h); }
        if (s.phase() == Phase.LOBBY) { lobby(g, view, s, team, x, y, mainW, h, mx, my); return; }
        if (team == null) {
            text(g, view, EngineClient.active() ? "Ты не в команде" : "Карточка загружается…", x, y, mainW, h);
            return;
        }
        var font = view.font();
        // grid
        int top = y + 20;
        int bottom = y + h - 20;
        int n = team.size();
        int cell = Math.clamp(Math.min((mainW - 8) / n, (bottom - top) / n), 8, 36);
        int gx = x + (mainW - cell * n) / 2;
        int gy = top + (bottom - top - cell * n) / 2;
        g.fill(gx - 3, gy - 3, gx + cell * n + 3, gy + cell * n + 3, view.line());
        g.fill(gx - 2, gy - 2, gx + cell * n + 2, gy + cell * n + 2, view.paper());
        hover = BingoDraw.grid(g, view, s, team, gx, gy, cell, mx, my);
        if (hover != null) {
            // while the details view is open the cell tooltip is just the name, so it never covers the text
            BingoDraw.tip(g, view, detailId != null ? java.util.List.of(hover.tile().name().copy().withColor(0xFFFFFF))
                : BingoDraw.tooltip(s, team, hover.tile()), mx, my);
        }
        // progress
        String progress = "Прогресс: " + team.items() + " / " + team.tiles().size() + " · линий " + team.lines();
        g.text(font, progress, x + 2, y + h - 12, view.muted(), false);
        if (hover != null && BingoClassify.showsHint(hover.tile()) && BingoBridge.jeiLoaded() && PullTabs.hasAtlas("recipe")) {
            int rx = x + 2 + font.width(progress) + 10;
            PullTabs.iconSized(g, "recipe", rx, y + h - 14, 12);
            g.text(font, "[R] рецепт", rx + 15, y + h - 12, view.accent(), false);
        }
    }

    private static void text(GuiGraphicsExtractor g, ItogiView view, String text, int x, int y, int w, int h) {
        g.text(view.font(), text, x + (w - view.font().width(text)) / 2, y + h / 2 - 4, view.muted(), false);
    }

    // ---- lobby ----

    /** Lobby card: just the card for browsing (hover, click for "Как выполнить", R for JEI); no time, lines or progress. */
    private void lobby(GuiGraphicsExtractor g, ItogiView view, Snapshot s, Team team, int x, int y, int w, int h, int mx, int my) {
        var font = view.font();
        if (team == null) {
            String text = EngineClient.active() ? "Карточка появится, когда начнётся матч" : "Карточка появится, когда её сгенерирует Бинго";
            g.text(font, text, x + (w - font.width(text)) / 2, y + h / 2 - 4, view.muted(), false);
            return;
        }
        int n = team.size();
        int cell = Math.clamp(Math.min((w - 8) / n, (h - 8) / n), 8, 40);
        int gridW = cell * n;
        int gx = x + (w - gridW) / 2;
        int gy = y + (h - gridW) / 2;
        g.fill(gx - 3, gy - 3, gx + gridW + 3, gy + gridW + 3, view.line());
        g.fill(gx - 2, gy - 2, gx + gridW + 2, gy + gridW + 2, view.paper());
        hover = BingoDraw.grid(g, view, s, team, gx, gy, cell, mx, my);
        if (hover != null) {
            BingoDraw.tip(g, view, detailId != null ? java.util.List.of(hover.tile().name().copy().withColor(0xFFFFFF))
                : BingoDraw.tooltip(s, team, hover.tile()), mx, my);
        }
    }

    // ---- "Как выполнить" view ----

    /** What the details view shows for a cell: howto_ru.json, else the where_ru.json one-liner (item cells), else nothing. */
    static BingoHowto.Entry entryFor(BingoData.Tile t) {
        var e = BingoHowto.get(t);
        if (e != null) return e;
        if (BingoClassify.showsHint(t) && !t.itemId().isEmpty()) {
            String where = BingoWhere.get(t.itemId());
            if (where != null) return new BingoHowto.Entry("", java.util.List.of(new BingoHowto.Way("", where)), "");
        }
        if (BingoClassify.classify(t) == BingoClassify.Kind.PLAIN_ITEM && !t.itemId().isEmpty()) {
            String how = BingoBridge.jeiLoaded() ? "Рецепт в JEI: наведи и нажми R" : "Скрафти на верстаке";
            return new BingoHowto.Entry(t.name().getString(), java.util.List.of(new BingoHowto.Way("Крафт", how)), "");
        }
        return null;
    }

    private record Row(net.minecraft.util.FormattedCharSequence text, int color, int height, boolean separator) {}

    private void detail(GuiGraphicsExtractor g, ItogiView view, BingoData.Tile t, int x, int y, int w, int h, int mx, int my) {
        var font = view.font();
        g.fill(x, y, x + w, y + h, view.card());
        BingoDraw.border(g, x, y, w, h, 1, view.line());
        int ix = x + 6, iw = w - 12;
        int ty = y + 6;
        g.text(font, "Как выполнить", ix, ty, view.accent(), false);
        ty += 13;
        BingoDraw.icon(g, t, ix, ty, 14);
        var nameLines = font.split(t.name(), iw - 18);
        for (int i = 0; i < Math.min(2, nameLines.size()); i++) g.text(font, nameLines.get(i), ix + 18, ty + 1 + i * 9, view.ink(), false);
        ty += Math.max(16, Math.min(2, nameLines.size()) * 9 + 3) + 3;
        // content rows
        var entry = entryFor(t);
        boolean task = BingoClassify.classify(t) == BingoClassify.Kind.TASK;
        java.util.List<Row> rows = new java.util.ArrayList<>();
        if (entry != null) {
            if (entry.goal() != null && !entry.goal().isBlank()) {
                rows.add(new Row(net.minecraft.util.FormattedCharSequence.forward("Цель:", net.minecraft.network.chat.Style.EMPTY), view.accent(), 10, false));
                for (var l : font.split(net.minecraft.network.chat.FormattedText.of(entry.goal()), iw)) rows.add(new Row(l, view.ink(), 10, false));
                rows.add(new Row(null, 0, 5, false));
            }
            var ways = entry.ways() == null ? java.util.List.<BingoHowto.Way>of() : entry.ways();
            for (int i = 0; i < ways.size(); i++) {
                var way = ways.get(i);
                String head = (task ? "Шаг " : "Способ ") + (i + 1) + (way.title() == null || way.title().isBlank() ? "" : " · " + way.title());
                if (ways.size() == 1 && (way.title() == null || way.title().isBlank())) head = null;
                if (head != null) {
                    rows.add(new Row(null, 0, 4, false));
                    var bold = net.minecraft.network.chat.Style.EMPTY.withBold(true);
                    for (var l : font.split(net.minecraft.network.chat.FormattedText.of(head, bold), iw)) rows.add(new Row(l, view.accent(), 10, false));
                }
                for (var l : font.split(net.minecraft.network.chat.FormattedText.of(way.text() == null ? "" : way.text()), iw)) rows.add(new Row(l, view.ink(), 10, false));
                if (i < ways.size() - 1) {
                    rows.add(new Row(null, 0, 4, false));
                    rows.add(new Row(null, 0, 1, true));
                    rows.add(new Row(null, 0, 5, false));
                }
            }
            if (entry.tip() != null && !entry.tip().isBlank()) {
                rows.add(new Row(null, 0, 5, false));
                var italic = net.minecraft.network.chat.Style.EMPTY.withItalic(true);
                for (var l : font.split(net.minecraft.network.chat.FormattedText.of(entry.tip(), italic), iw)) rows.add(new Row(l, view.muted(), 10, false));
            }
        }
        int total = 0;
        for (var r : rows) total += r.height();
        int top = ty, bottom = y + h - 22;
        int viewH = Math.max(10, bottom - top);
        detailScroll = Math.clamp(detailScroll, 0, Math.max(0, total - viewH));
        g.enableScissor(x + 1, top, x + w - 1, bottom);
        int ry = top - detailScroll;
        for (var r : rows) {
            if (r.separator()) g.fill(ix, ry, ix + iw, ry + 1, view.line());
            else if (r.text() != null) g.text(font, r.text(), ix, ry, r.color(), false);
            ry += r.height();
        }
        g.disableScissor();
        if (total > viewH) {
            int bh = Math.max(8, viewH * viewH / total);
            int by = top + (viewH - bh) * detailScroll / Math.max(1, total - viewH);
            g.fill(x + w - 4, top, x + w - 2, bottom, view.paper());
            g.fill(x + w - 4, by, x + w - 2, by + bh, view.line());
        }
        view.button(g, ix, y + h - 18, iw, 13, "Назад", false, mx, my);
        hits.add(ix, y + h - 18, iw, 13, () -> detailId = null);
    }

    // ---- sidebar ----

    private static void row(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, String label, String value, int valueColor) {
        var font = view.font();
        g.text(font, BingoDraw.fit(font, label, Math.max(12, w - font.width(value) - 6)), x, y, view.muted(), false);
        g.text(font, value, x + w - font.width(value), y, valueColor, false);
    }

    /** Lobby sidebar: hint, team chips (click = Bingo's /join), ready button. Chips and button only before the game starts. */
    private void lobbySidebar(GuiGraphicsExtractor g, ItogiView view, Snapshot s, int x, int y, int w, int h, int mx, int my) {
        var font = view.font();
        g.fill(x, y, x + w, y + h, view.card());
        BingoDraw.border(g, x, y, w, h, 1, view.line());
        int ix = x + 6, iw = w - 12;
        int ty = y + 6;
        g.text(font, "Карточка", ix, ty, view.accent(), false);
        ty += 12;
        String hint = EngineClient.active() && s.teams().isEmpty() ? "Выбери команду. Карточка откроется, когда начнётся матч"
            : "Нажми на клетку, чтобы узнать, как её выполнить";
        for (var l : font.split(net.minecraft.network.chat.FormattedText.of(hint), iw)) { g.text(font, l, ix, ty, view.muted(), false); ty += 9; }
        var ready = s.ready();
        boolean open = ready == null || ready.status().isEmpty() || ready.status().equals("PREGAME");
        var chips = BingoTeams.chips();
        if (!chips.isEmpty()) {
            ty += 5;
            BingoDraw.heading(g, view, "Команда", ix, ty);
            ty += 11;
            int rowH = Math.clamp((y + h - 46 - ty) / chips.size(), 11, 14);
            for (var chip : chips) {
                boolean hov = open && mx >= ix && mx < ix + iw && my >= ty && my < ty + rowH - 1;
                int fill = chip.mine() ? BingoDraw.withAlpha(chip.preset().color(), 0x55) : hov ? view.paper() : 0;
                if (fill != 0) g.fill(ix, ty, ix + iw, ty + rowH - 1, fill);
                if (chip.mine()) BingoDraw.border(g, ix, ty, iw, rowH - 1, 1, BingoDraw.opaque(chip.preset().color()));
                g.fill(ix + 2, ty + 2, ix + 7, ty + rowH - 3, BingoDraw.opaque(chip.preset().color()));
                String label = BingoDraw.fit(font, chip.preset().name(), iw - 26);
                g.text(font, label, ix + 11, ty + (rowH - 8) / 2, open ? view.ink() : view.muted(), false);
                String count = String.valueOf(chip.players());
                g.text(font, count, ix + iw - 3 - font.width(count), ty + (rowH - 8) / 2, view.muted(), false);
                if (open && !chip.mine()) {
                    String key = chip.preset().key();
                    hits.add(ix, ty, iw, rowH - 1, () -> BingoTeams.join(key));
                } else if (open && EngineClient.active()) {
                    hits.add(ix, ty, iw, rowH - 1, BingoTeams::leave); // own engine: a click on the own team leaves it
                }
                ty += rowH;
            }
        }
        if (EngineClient.canStart() && EngineClient.phase(EngineWire.PHASE_LOBBY)) {
            int by = y + h - 36;
            view.button(g, ix, by, iw, 16, "Старт", false, mx, my);
            hits.add(ix, by, iw, 16, EngineClient::start);
        }
        if (ready != null) {
            int by = y + h - 36;
            if (ready.totalPlayers() > 0) g.text(font, BingoDraw.fit(font, ready.readyPlayers() + " из " + ready.totalPlayers() + " готовы", iw), ix, by - 11, view.muted(), false);
            if (open && (ready.canSendReady() || ready.isReady())) {
                boolean on = ready.isReady();
                BingoDraw.iconButton(g, view, ix, by, iw, 16, on ? "Готов!" : "Готов", "ready", on, mx, my);
                hits.add(ix, by, iw, 16, () -> BingoBridge.sendReady(!on, null));
            }
        }
    }

    static void sidebar(GuiGraphicsExtractor g, ItogiView view, Snapshot s, int x, int y, int w, int h) {
        var font = view.font();
        g.fill(x, y, x + w, y + h, view.card());
        BingoDraw.border(g, x, y, w, h, 1, view.line());
        int ix = x + 6, iw = w - 12;
        int ty = y + 6;
        boolean lobby = s.phase() == Phase.LOBBY;
        g.text(font, BingoDraw.fit(font, "Minecraft Бинго", iw), ix, ty, view.accent(), false);
        ty += 14;
        Team mine = s.mine();
        if (s.ingameSec() != BingoBridge.NONE) {
            row(g, view, ix, ty, iw, "Время", BingoDraw.time(s.ingameSec()), view.ink());
            ty += 11;
        }
        if (s.remainingSec() != BingoBridge.NONE && s.remainingSec() > 0) {
            row(g, view, ix, ty, iw, "Осталось", BingoDraw.time(s.remainingSec()), view.ink());
            ty += 11;
        }
        if (mine != null) {
            row(g, view, ix, ty, iw, "Команда", BingoDraw.fit(font, mine.plainName(), iw - 50), BingoDraw.opaque(mine.color()));
            ty += 11;
        } else if (!lobby && EngineClient.active()) {
            row(g, view, ix, ty, iw, "Команда", "нет", view.muted());
            ty += 11;
        }
        Team lead = null;
        boolean tie = false;
        for (var t : s.teams()) {
            if (lead == null || t.items() > lead.items()) { lead = t; tie = false; }
            else if (t.items() == lead.items()) tie = true;
        }
        if (lead != null && lead.items() > 0 && !tie) {
            row(g, view, ix, ty, iw, "Лидер", BingoDraw.fit(font, lead.plainName(), iw - 40), BingoDraw.opaque(lead.color()));
            ty += 11;
        }
        if (mine != null) {
            row(g, view, ix, ty, iw, "Предметов", mine.items() + " / " + mine.tiles().size(), view.ink());
            ty += 11;
            row(g, view, ix, ty, iw, "Линий", String.valueOf(mine.lines()), view.ink());
            ty += 11;
        }
        ty += 4;
        List<Feed> feed = s.feed();
        if (!feed.isEmpty()) {
            BingoDraw.heading(g, view, "Последнее", ix, ty);
            ty += 12;
            for (int i = feed.size() - 1, shown = 0; i >= 0 && shown < 4; i--, shown++) {
                Feed f = feed.get(i);
                Team t = s.team(f.teamKey());
                g.text(font, BingoDraw.time(f.seconds()), ix, ty, view.muted(), false);
                int tx = ix + font.width("00:00") + 4;
                if (t != null) g.fill(tx, ty + 1, tx + 5, ty + 7, BingoDraw.opaque(t.color()));
                BingoDraw.text(g, font, BingoDraw.body(f.text()), tx + 8, ty, view.ink(), iw - (tx - ix) - 9);
                ty += 11;
                if (ty > y + h - 10) break;
            }
        }
    }

    // ---- input ----

    @Override
    public boolean click(ItogiView view, double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (hits.click(mx, my)) return true;
        if (hover != null) return toggleDetail();
        return false;
    }

    /** Opens (or closes, on the same cell) the "Как выполнить" view when the hovered cell has anything to show. */
    private boolean toggleDetail() {
        if (hover == null || hover.tile().hidden() || entryFor(hover.tile()) == null) return false;
        String id = hover.tile().id();
        detailId = id.equals(detailId) ? null : id;
        detailScroll = 0;
        return true;
    }

    private boolean openRecipe() {
        return hover != null && BingoClassify.showsHint(hover.tile()) && BingoBridge.openRecipe(hover.tile().itemHandle());
    }

    @Override
    public boolean scroll(ItogiView view, double mx, double my, double amount) {
        Snapshot s = BingoBridge.snapshot();
        if (detailId != null && mx >= sbX && mx < sbX + sbW && my >= sbY && my < sbY + sbH) {
            detailScroll = Math.max(0, detailScroll - (int) Math.signum(amount) * 12);
            return true;
        }
        return false;
    }

    @Override
    public boolean key(ItogiView view, KeyEvent event) {
        Snapshot s = BingoBridge.snapshot();
        if (s == null) return false;
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE && detailId != null) { detailId = null; return true; }
        if (key == InputConstants.KEY_RETURN && hover != null) return toggleDetail();
        if (key == InputConstants.KEY_R) {
            if (hover != null) return openRecipe();
            return false;
        }
        return false;
    }
}
