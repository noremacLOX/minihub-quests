package dev.minihub.questshud;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questshud.BingoData.Tile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Registrar of the night-theme match sections (Карточка, Команды, Лента, Задания, Магазин) plus the small helpers they
 * share: the KPI strip with team dots, team ranking, line maths of the prototype (lineNeed / nearSet) and text helpers.
 * {@link NightSections} loads this class by name, its static initializer registers the pages.
 */
final class NightMatchPages {
    static {
        NightSections.register(NightSections.CARD, new NightCardPage());
        NightSections.register(NightSections.TEAMS, new NightTeamsPage());
        NightSections.register(NightSections.FEED, new NightFeedPage());
        NightSections.register(NightSections.QUESTS, new NightQuestsPage());
        NightSections.register(NightSections.SHOP, new NightShopPage());
    }

    private NightMatchPages() {}

    /** No line can be finished any more (every line has a cell taken by another team in lockout). */
    static final int NO_LINE = Integer.MAX_VALUE;

    // ---- KPI strip ----

    /** One KPI card; dot = team colour square before the label (0 = none), color = value colour (0 = INK). */
    record Kpi(String label, String value, int color, int dot) {
        Kpi(String label, String value, int color) { this(label, value, color, 0); }
    }

    /** Prototype .strip: 2 px line under it and equal-width KPI cards from x 9 to 557 (y 41..71, gap 6). */
    static void strip(GuiGraphicsExtractor g, Font font, List<Kpi> kpis) {
        NightKit.stripLine(g);
        if (kpis.isEmpty()) return;
        int n = kpis.size();
        int gap = 6;
        int w = (NightKit.DR - NightKit.CX - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            var k = kpis.get(i);
            int x = NightKit.CX + i * (w + gap);
            NightKit.card(g, x, 41, w, 30, NightShell.RAISE);
            int lx = x + 8;
            if (k.dot() != 0) {
                NightKit.dot(g, lx, 46, 6, k.dot());
                lx += 10;
            }
            scaled(g, font, fit(font, k.label(), Math.round((x + w - 6 - lx) / .8f)), lx, 46, .8f, NightShell.MUTED);
            boldFit(g, font, k.value(), x + 8, 57, w - 14, k.color() == 0 ? NightShell.INK : k.color());
        }
    }

    // ---- text ----

    static void scaled(GuiGraphicsExtractor g, Font font, String text, int x, int y, float s, int color) {
        if (text == null || text.isEmpty()) return;
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(s);
        g.text(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    static String fit(Font font, String text, int width) {
        if (text == null) return "";
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }

    static Component bold(String text) { return Component.literal(text).withStyle(ChatFormatting.BOLD); }

    /** Bold text that shrinks to 70 % and is then cut so it fits the width. */
    static void boldFit(GuiGraphicsExtractor g, Font font, String text, int x, int y, int width, int color) {
        if (text == null || text.isEmpty() || width <= 4) return;
        int tw = font.width(bold(text));
        if (tw <= width) {
            g.text(font, bold(text), x, y, color, false);
            return;
        }
        float s = Math.max(.7f, width / (float) tw);
        String shown = text;
        if (tw * s > width) {
            while (shown.length() > 1 && font.width(bold(shown + "…")) * s > width) shown = shown.substring(0, shown.length() - 1);
            shown += "…";
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y + 4 - 4 * s).scale(s);
        g.text(font, bold(shown), 0, 0, color, false);
        g.pose().popMatrix();
    }

    static void rightText(GuiGraphicsExtractor g, Font font, String text, int right, int y, int color) {
        g.text(font, text, right - font.width(text), y, color, false);
    }

    /** Thin scrollbar at the right of a list when its content is taller than the view. */
    static void scrollbar(GuiGraphicsExtractor g, int x, int top, int bottom, int offset, int content) {
        NightKit.scrollbar(g, x, top, bottom, offset, content);
    }

    static void hand(GuiGraphicsExtractor g) { g.requestCursor(CursorTypes.POINTING_HAND); }

    static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    /** Small dark box for art (prototype .icb). */
    static void iconBox(GuiGraphicsExtractor g, int x, int y, int size) {
        NightKit.iconBox(g, x, y, size);
    }

    /** Resource-pack art of the catalog ("namespace:textures/....png"), like JournalScreen.packArt; false = not drawn. */
    static boolean packArt(GuiGraphicsExtractor g, net.minecraft.client.Minecraft mc, String texture, int x, int y, int size) {
        if (texture == null || texture.isEmpty() || mc == null) return false;
        var image = Identifier.tryParse(texture);
        if (image == null || !image.getPath().startsWith("textures/") || !image.getPath().endsWith(".png")
                || mc.getResourceManager().getResource(image).isEmpty()) return false;
        g.blit(image, x, y, x + size, y + size, 0, 1, 0, 1);
        return true;
    }

    // ---- snapshot helpers ----

    /** The Bingo snapshot when a match runs or just ended, else null. */
    static Snapshot matchSnapshot() {
        Snapshot s = BingoBridge.snapshot();
        return s != null && (s.phase() == BingoData.Phase.LIVE || s.phase() == BingoData.Phase.OVER) ? s : null;
    }

    /** Teams by captured cells, then lines (prototype leader()). */
    static List<Team> ranked(Snapshot s) {
        List<Team> list = new ArrayList<>(s.teams());
        list.sort(Comparator.comparingInt(Team::items).thenComparingInt(Team::lines).reversed());
        return list;
    }

    static int color(Team t) { return BingoDraw.opaque(t.color()); }

    static String teamName(Team t) {
        String n = t.plainName();
        return n == null || n.isBlank() ? t.key() : n;
    }

    /** Lockout rule of the own engine ("Захват"); unknown (third-party Bingo) = false. */
    static boolean lockout() {
        var st = EngineClient.state();
        return st != null && st.lockout();
    }

    /** Captured by at least one team other than this one. */
    static boolean others(Tile t, Team team) {
        for (String k : t.captured()) if (!k.equals(team.key())) return true;
        return false;
    }

    /** The team can no longer take this cell: locked for it, or (lockout) taken by somebody else. */
    static boolean blocked(Tile t, Team team, boolean lockout) {
        if (team.has(t)) return false;
        return t.locked() || lockout && others(t, team);
    }

    /** Row-major index lists of every row, column and both diagonals of an n x n card. */
    static List<int[]> lines(int n) {
        List<int[]> out = new ArrayList<>();
        for (int r = 0; r < n; r++) {
            int[] row = new int[n], col = new int[n];
            for (int c = 0; c < n; c++) { row[c] = r * n + c; col[c] = c * n + r; }
            out.add(row);
            out.add(col);
        }
        int[] d1 = new int[n], d2 = new int[n];
        for (int i = 0; i < n; i++) { d1[i] = i * n + i; d2[i] = i * n + (n - 1 - i); }
        out.add(d1);
        out.add(d2);
        return out;
    }

    /** Fewest missing cells of a line the team can still finish; 0 = it has a line; NO_LINE = none possible. */
    static int lineNeed(Team team, boolean lockout) {
        int n = team.size();
        if (team.tiles().size() < n * n) return NO_LINE;
        int best = NO_LINE;
        for (int[] line : lines(n)) {
            int missing = 0;
            boolean dead = false;
            for (int i : line) {
                Tile t = team.tiles().get(i);
                if (team.has(t)) continue;
                if (blocked(t, team, lockout)) { dead = true; break; }
                missing++;
            }
            if (!dead) best = Math.min(best, missing);
        }
        return best;
    }

    /** Cells of lines that miss at most two cells for this team (prototype nearSet). */
    static Set<Integer> nearSet(Team team, boolean lockout) {
        Set<Integer> out = new HashSet<>();
        int n = team.size();
        if (team.tiles().size() < n * n) return out;
        for (int[] line : lines(n)) {
            List<Integer> open = new ArrayList<>();
            boolean dead = false;
            for (int i : line) {
                Tile t = team.tiles().get(i);
                if (team.has(t)) continue;
                if (blocked(t, team, lockout)) { dead = true; break; }
                open.add(i);
            }
            if (!dead && open.size() <= 2) out.addAll(open);
        }
        return out;
    }

    static String needText(int need) {
        if (need == NO_LINE) return "линий не собрать";
        return need == 0 ? "Линия есть" : "до линии " + need;
    }

    static String cellsWord(int n) {
        int m10 = n % 10, m100 = n % 100;
        if (m10 == 1 && m100 != 11) return "клетка";
        if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return "клетки";
        return "клеток";
    }
}
