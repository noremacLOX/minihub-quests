package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.BingoData.Over;
import dev.minihub.questshud.BingoData.Score;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

/** "Очки": the end-of-game screen of Bingo: title, score table, best time / win streak, and the vote buttons. */
final class BingoScoresPanel implements BingoPanel {
    private static final int[] MEDALS = {0xE8B82E, 0xB4BCC8, 0xC47A3C};
    private final BingoDraw.Hits hits = new BingoDraw.Hits();
    private final java.util.List<int[]> tipAreas = new java.util.ArrayList<>();
    private final java.util.List<String> tipTexts = new java.util.ArrayList<>();

    @Override public String icon() { return BingoTabs.ICON_SCORES; }
    @Override public String title() { return "Очки"; }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mx, int my, float tick) {
        Snapshot s = BingoBridge.snapshot();
        hits.clear();
        tipAreas.clear();
        tipTexts.clear();
        if (s == null) { BingoPanel.unavailable(g, view, x, y, w, h); return; }
        Over over = s.over();
        var font = view.font();
        if (over == null) {
            String t = "Матч ещё не закончен";
            g.text(font, t, x + (w - font.width(t)) / 2, y + h / 2 - 4, view.muted(), false);
            return;
        }
        int sw = Math.clamp(w * 27L / 100, 112, 150);
        int mainW = w - sw - 6;
        // title
        String title = over.title().getString();
        float scale = 2f;
        int tw = (int) (font.width(title) * scale);
        while (tw > mainW - 8 && scale > 1f) { scale -= .25f; tw = (int) (font.width(title) * scale); }
        g.pose().pushMatrix();
        g.pose().translate(x + (mainW - tw) / 2f, y + 8).scale(scale);
        g.text(font, over.title(), 0, 0, view.accent(), false);
        g.pose().popMatrix();
        int ty = y + 8 + (int) (9 * scale) + 4;
        String subPlain = BingoDraw.plain(over.subtitle());
        StringBuilder extra = new StringBuilder();
        if (over.durationSec() != BingoBridge.NONE) extra.append("Продолжительность игры: ").append(BingoDraw.time(over.durationSec()));
        if (over.seed() != BingoBridge.NONE) extra.append(extra.length() > 0 ? " · " : "").append("Сид: ").append(over.seed());
        var subText = net.minecraft.network.chat.FormattedText.composite(over.subtitle(),
            net.minecraft.network.chat.FormattedText.of(extra.length() > 0 ? "  ·  " + extra : ""));
        var subLines = font.split(BingoDraw.flat(subText), mainW - 8);
        for (int i = 0; i < Math.min(2, subLines.size()); i++) {
            g.text(font, subLines.get(i), x + (mainW - font.width(subLines.get(i))) / 2, ty + i * 10, view.muted(), false);
        }
        if (subLines.size() > 2) {
            tipAreas.add(new int[] {x, ty, mainW, 20});
            tipTexts.add(subPlain + (extra.length() > 0 ? "  ·  " + extra : ""));
        }
        ty += subLines.size() > 1 ? 24 : 16;
        // table
        int c1 = x + 22, c2 = x + (int) (mainW * .40), c3 = x + (int) (mainW * .56), c4 = x + (int) (mainW * .70);
        g.text(font, "Клан", c1, ty, view.muted(), false);
        g.text(font, "Счёт", c2, ty, view.muted(), false);
        g.text(font, "Время", c3, ty, view.muted(), false);
        g.text(font, "Игроки", c4, ty, view.muted(), false);
        ty += 11;
        int tableBottom = y + h - 38;
        for (Score sc : over.scores()) {
            if (ty + 13 > tableBottom) break;
            Team t = s.team(sc.teamKey());
            if (t == null) for (var c : over.cards()) if (c.key().equals(sc.teamKey())) t = c;
            boolean mine = sc.teamKey().equals(s.myTeam());
            if (mine) g.fill(x + 4, ty - 2, x + mainW - 4, ty + 11, BingoDraw.withAlpha(view.accent(), 0x38));
            if (sc.index() < 3) {
                if (sc.index() == 0 && PullTabs.hasAtlas("medal")) PullTabs.iconSized(g, "medal", x + 6, ty - 1, 11);
                else {
                    g.fill(x + 8, ty + 1, x + 15, ty + 8, BingoDraw.opaque(MEDALS[sc.index()]));
                    BingoDraw.border(g, x + 8, ty + 1, 7, 7, 1, 0x60000000);
                }
            }
            if (t != null) g.fill(c1, ty + 1, c1 + 6, ty + 7, BingoDraw.opaque(t.color()));
            if (BingoDraw.text(g, font, sc.name(), c1 + 10, ty, view.ink(), c2 - c1 - 18)) {
                tipAreas.add(new int[] {c1, ty - 1, c2 - c1, 12});
                tipTexts.add(BingoDraw.plain(sc.name()));
            }
            String score = BingoDraw.plain(sc.scoreText()).isEmpty() ? sc.items() + " · " + sc.lines() : BingoDraw.plain(sc.scoreText());
            if (font.width(score) > c3 - c2 - 4) {
                tipAreas.add(new int[] {c2, ty - 1, c3 - c2, 12});
                tipTexts.add(score);
            }
            g.text(font, BingoDraw.fit(font, score, c3 - c2 - 4), c2, ty, view.ink(), false);
            g.text(font, sc.durationSec() < 0 ? "DNF" : BingoDraw.time(sc.durationSec()), c3, ty, view.ink(), false);
            String players = t == null ? "" : String.join(", ", t.playerNames());
            if (font.width(players) > x + mainW - c4 - 6) {
                tipAreas.add(new int[] {c4, ty - 1, x + mainW - c4, 12});
                tipTexts.add(players);
            }
            g.text(font, BingoDraw.fit(font, players, x + mainW - c4 - 6), c4, ty, view.muted(), false);
            g.fill(x + 4, ty + 11, x + mainW - 4, ty + 12, view.line());
            ty += 14;
        }
        sidebar(g, view, s, over, x + mainW + 6, y, sw, h - 38);
        bottomBar(g, view, s, x, y + h - 34, w, 18, mx, my);
        for (int i = 0; i < tipAreas.size(); i++) {
            int[] a = tipAreas.get(i);
            if (mx >= a[0] && my >= a[1] && mx < a[0] + a[2] && my < a[1] + a[3]) {
                BingoDraw.tip(g, view, java.util.List.of(net.minecraft.network.chat.Component.literal(tipTexts.get(i))), mx, my);
                break;
            }
        }
    }

    private static void sidebar(GuiGraphicsExtractor g, ItogiView view, Snapshot s, Over over, int x, int y, int w, int h) {
        var font = view.font();
        g.fill(x, y, x + w, y + h, view.card());
        BingoDraw.border(g, x, y, w, h, 1, view.line());
        g.text(font, "Твой результат", x + 6, y + 6, view.accent(), false);
        int tw = (w - 16) / 2;
        int ty = y + 20;
        int place = 0;
        for (Score sc : over.scores()) if (sc.teamKey().equals(s.myTeam())) place = sc.index() + 1;
        String best = over.bestTime() ? BingoDraw.time(over.durationSec())
            : over.prevBestSec() != BingoBridge.NONE && over.prevBestSec() > 0 ? BingoDraw.time(over.prevBestSec())
            : net.minecraft.network.chat.Component.translatableWithFallback("bingo.stats.best_time.not_set", "[Нет]").getString();
        tile(g, view, x + 6, ty, tw, "Лучшее время", best, over.bestTime() ? "новое!" : "");
        tile(g, view, x + 10 + tw, ty, tw, "Серия побед", over.winStreak() == BingoBridge.NONE ? "-" : String.valueOf(over.winStreak()), over.bestStreakNew() ? "новая!" : "");
        ty += 40;
        tile(g, view, x + 6, ty, tw, "Предметов", over.captured() > 0 ? String.valueOf(over.captured()) : "-", over.bestCapturedNew() ? "рекорд!" : "");
        tile(g, view, x + 10 + tw, ty, tw, "Место", place > 0 ? String.valueOf(place) : "-", "");
    }

    private static void tile(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, String label, String value, String badge) {
        var font = view.font();
        g.fill(x, y, x + w, y + 36, view.paper());
        BingoDraw.border(g, x, y, w, 36, 1, view.line());
        g.pose().pushMatrix();
        g.pose().translate(x + 4, y + 5).scale(.75f);
        g.text(font, BingoDraw.fit(font, label, (int) ((w - 6) / .75f)), 0, 0, view.muted(), false);
        g.pose().popMatrix();
        g.text(font, BingoDraw.fit(font, value, w - 6), x + 4, y + 17, view.ink(), false);
        if (!badge.isEmpty()) g.text(font, badge, x + 4, y + 27, view.accent(), false);
    }

    private void bottomBar(GuiGraphicsExtractor g, ItogiView view, Snapshot s, int x, int y, int w, int h, int mx, int my) {
        var font = view.font();
        g.fill(x + 4, y - 2, x + w - 4, y - 1, view.line());
        var ready = s.ready();
        if (ready == null) return;
        StringBuilder text = new StringBuilder();
        if (ready.remainingSec() > 0) text.append(EngineClient.active() ? "Возврат в лобби через " : "Следующий раунд через ").append(BingoDraw.time(ready.remainingSec()));
        if (ready.totalPlayers() > 0) text.append(text.length() > 0 ? " · " : "").append(ready.readyPlayers()).append(" из ").append(ready.totalPlayers()).append(" готовы!");
        g.text(font, BingoDraw.fit(font, text.toString(), w - 16), x + 6, y + 1, view.muted(), false);
        y += 13;
        int bx = x + w - 6;
        if (EngineClient.canStart()) {
            int bw = font.width("В лобби") + 12;
            bx -= bw;
            view.button(g, bx, y, bw, h - 2, "В лобби", false, mx, my);
            hits.add(bx, y, bw, h - 2, EngineClient::toLobby);
        }
        var votes = ready.votes();
        for (int i = votes.size() - 1; i >= 0; i--) {
            var v = votes.get(i);
            String suffix = v.votes() > 0 ? " (" + v.votes() + ")" : "";
            int each = (w - 12 - 3 * (votes.size() - 1)) / votes.size() - 12 - 14;
            String label = BingoDraw.fit(font, BingoDraw.plain(v.title()), Math.clamp(each - font.width(suffix), 30, 120)) + suffix;
            boolean icon = i == 0 && PullTabs.hasAtlas("next");
            int bw = font.width(label) + 12 + (icon ? 14 : 0);
            bx -= bw;
            if (icon) BingoDraw.iconButton(g, view, bx, y, bw, h - 2, label, "next", v.selected(), mx, my);
            else view.button(g, bx, y, bw, h - 2, label, v.selected(), mx, my);
            var id = v.id();
            hits.add(bx, y, bw, h - 2, () -> BingoBridge.sendReady(true, id));
            bx -= 3;
        }
    }

    @Override
    public boolean click(ItogiView view, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean key(ItogiView view, KeyEvent event) {
        if (event.key() != InputConstants.KEY_R) return false;
        Snapshot s = BingoBridge.snapshot();
        if (s == null || s.ready() == null || s.ready().votes().isEmpty()) return false;
        return BingoBridge.sendReady(true, s.ready().votes().get(0).id());
    }
}
