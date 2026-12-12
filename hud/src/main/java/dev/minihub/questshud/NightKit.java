package dev.minihub.questshud;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.minihub.questwire.EngineWire;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Layout and widgets of the night section pages (the prototype's strip of KPI cards, content column, detail column,
 * tiles, chips, tables). Coordinates: the page's logical space, content 568 x 324, (0, 0) = top-left right of the rail.
 */
final class NightKit {
    private NightKit() {}

    static final int STRIP_Y = 35, STRIP_B = 75 /* 2 px black line 75..77 */, BODY_Y = 77, BOTTOM = 322, CX = 9, CR = 345,
        SPLIT = 354 /* black 354..356 */, DX = 365, DR = 557;

    /** Table geometry shared by the night list pages: row left edge, row height, first column x. */
    static final int ROW_X = CX - 4, TABLE_ROW_H = 18, FIRST_COL = CX;

    /** Prototype .feed time / kbd: dim violet for time columns and key hints. */
    static final int DIM = 0xFF7D78B3;
    /** Prototype .warn: dark amber box with light amber text. */
    static final int WARN_BG = 0xFF4A3200, WARN_INK = 0xFFFFDF8A;

    static final int HIGHLIGHT = 0x14FFFFFF;
    static final int SHADE = 0x55000000;

    /** One strip card; color 0 = INK. */
    record Kpi(String label, String value, int color) {}

    /** Rules of the current game for the rules box. */
    record Rules(String preset, String sentence, List<String> chips) {}

    // ---- strip and columns ----

    /** The 2 px line under the strip plus equal-width KPI cards y 41..71 across 9..557. */
    static void strip(GuiGraphicsExtractor g, Font f, List<Kpi> kpis) {
        stripLine(g);
        if (kpis == null || kpis.isEmpty()) return;
        int n = kpis.size();
        int gap = 6;
        int total = 557 - 9;
        int w = (total - gap * (n - 1)) / n;
        int y = 41;
        for (int i = 0; i < n; i++) {
            int x = 9 + i * (w + gap);
            int cw = i == n - 1 ? 557 - x : w;
            var k = kpis.get(i);
            card(g, x, y, cw, 30, NightShell.RAISE);
            small(g, f, k.label(), x + 8, y + 5, cw - 14, NightShell.MUTED);
            int color = k.color() == 0 ? NightShell.INK : 0xFF000000 | k.color();
            title(g, f, k.value(), x + 8, y + 16, cw - 14, color);
        }
    }

    static void stripLine(GuiGraphicsExtractor g) {
        g.fill(0, STRIP_B, 566, STRIP_B + 2, NightShell.BLACK);
    }

    /** Detail shade over 356..566 x 77..322 plus the black separator 354..356. */
    static void split(GuiGraphicsExtractor g) {
        g.fill(SPLIT + 2, BODY_Y, 566, BOTTOM, 0x33000000);
        g.fill(SPLIT, BODY_Y, SPLIT + 2, BOTTOM, NightShell.BLACK);
    }

    // ---- boxes ----

    /** 2 px black ring, inset highlight top/left and shade bottom/right. */
    static void card(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill) {
        if (w <= 0 || h <= 0) return;
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        if (w <= 4 || h <= 4) return;
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, fill);
        g.fill(x + 2, y + 2, x + w - 2, y + 3, HIGHLIGHT);
        g.fill(x + 2, y + 3, x + 3, y + h - 2, HIGHLIGHT);
        g.fill(x + 3, y + h - 3, x + w - 2, y + h - 2, SHADE);
        g.fill(x + w - 3, y + 3, x + w - 2, y + h - 3, SHADE);
    }

    /** Selectable tile: RAISE, HOVER on hover, gold ring when selected, dark overlay when locked. */
    static void tile(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean selected, boolean hover, boolean locked) {
        card(g, x, y, w, h, hover ? NightShell.HOVER : NightShell.RAISE);
        if (selected) ring(g, x, y, w, h, 2, NightShell.accent().color);
        if (locked) dim(g, x + 2, y + 2, w - 4, h - 4);
        if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
    }

    /** The one "dimmed or locked" veil of the night pages: night colour at 55 % over the box. */
    static void dim(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) return;
        g.fill(x, y, x + w, y + h, 0x8C000000 | NightShell.NIGHT_BG & 0xFFFFFF);
    }

    /** Prototype .icb: night box with a 2 px black ring and no bevel, for item art and icons. */
    static void iconBox(GuiGraphicsExtractor g, int x, int y, int size) {
        g.fill(x, y, x + size, y + size, NightShell.BLACK);
        g.fill(x + 2, y + 2, x + size - 2, y + size - 2, NightShell.NIGHT_BG);
    }

    /** Player head with a 1 px black ring (the same on every night page); null id = the host's grey placeholder. */
    static void head(GuiGraphicsExtractor g, NightSections.Host host, java.util.UUID id, int x, int y, int size) {
        if (host == null) return;
        g.fill(x - 1, y - 1, x + size + 1, y + size + 1, NightShell.BLACK);
        host.head(g, id, x, y, size);
    }

    /** The one list scroll bar of the night pages: 3 px black track, gold thumb (as AdminUi lists); nothing when it fits. */
    static void scrollbar(GuiGraphicsExtractor g, int x, int top, int bottom, int offset, int content) {
        int view = bottom - top;
        if (content <= view || view <= 8) return;
        int th = Math.max(10, (int) ((long) view * view / content));
        int ty = top + (int) ((long) (view - th) * Math.clamp(offset, 0, content - view) / Math.max(1, content - view));
        g.fill(x, top, x + 3, bottom, NightShell.BLACK);
        g.fill(x, ty, x + 3, ty + th, NightShell.accent().color);
    }

    /** Prototype .seg .btn: 2 px black ring, no bevel; on = gold with bold dark text. Neighbours overlap by 2 px. */
    static void segment(GuiGraphicsExtractor g, Font f, int x, int y, int w, int h, String label, boolean on, boolean enabled,
            boolean hover) {
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        int fill = on ? NightShell.accent().color : hover && enabled ? NightShell.HOVER : NightShell.RAISE;
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, fill);
        if (label == null || label.isEmpty()) return;
        Component text = on ? Component.literal(label).withStyle(ChatFormatting.BOLD) : Component.literal(label);
        int color = on ? NightShell.ON_GOLD : enabled ? NightShell.INK : NightShell.MUTED;
        int tw = f.width(text);
        float s = Math.min(1f, (w - 6f) / Math.max(1, tw));
        g.pose().pushMatrix();
        g.pose().translate(x + (w - tw * s) / 2f, y + (h - 8 * s) / 2f).scale(s);
        g.text(f, text, 0, 0, color, false);
        g.pose().popMatrix();
        if (hover && enabled && !on) g.requestCursor(CursorTypes.POINTING_HAND);
    }

    /** Prototype .warn box: black 2 px ring, amber fill; text drawn by the caller in WARN_INK. */
    static void warn(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, WARN_BG);
    }

    /** Prototype .search / .input: night well with a 2 px black ring and a gold focus ring around it. */
    static void well(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean focus) {
        if (focus) ring(g, x - 1, y - 1, w + 2, h + 2, 1, NightShell.accent().color);
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, NightShell.NIGHT_BG);
    }

    /** Prototype .sw toggle: night well with a 2 px black ring, mint when on, knob left (off) or right (on). */
    static void toggle(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean on) {
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, on ? NightShell.MINT : NightShell.NIGHT_BG);
        int k = Math.max(2, h - 6);
        int kx = on ? x + w - 3 - k : x + 3;
        g.fill(kx, y + 3, kx + k, y + 3 + k, on ? 0xFF04210F : DIM);
    }

    static void ring(GuiGraphicsExtractor g, int x, int y, int w, int h, int t, int color) {
        g.fill(x, y, x + w, y + t, color);
        g.fill(x, y + h - t, x + w, y + h, color);
        g.fill(x, y + t, x + t, y + h - t, color);
        g.fill(x + w - t, y + t, x + w, y + h - t, color);
    }

    static int chipWidth(Font f, String label) { return f.width(label == null ? "" : label) + 10; }

    /** Chip h 13; on = gold, off = night with muted text; returns the width. */
    static int chip(GuiGraphicsExtractor g, Font f, int x, int y, String label, boolean on, boolean hover) {
        String text = label == null ? "" : label;
        int w = chipWidth(f, text);
        g.fill(x, y, x + w, y + 13, NightShell.BLACK);
        int fill = on ? NightShell.accent().color : hover ? NightShell.HOVER : NightShell.NIGHT_BG;
        g.fill(x + 2, y + 2, x + w - 2, y + 11, fill);
        g.fill(x + 2, y + 2, x + w - 2, y + 3, on ? 0x40FFFFFF : HIGHLIGHT);
        g.text(f, text, x + 5, y + 3, on ? NightShell.ON_GOLD : hover ? NightShell.INK : NightShell.MUTED, false);
        if (hover && !on) g.requestCursor(CursorTypes.POINTING_HAND);
        return w;
    }

    /** Static (not clickable) chip with ink text, as in the rules box. */
    static int staticChip(GuiGraphicsExtractor g, Font f, int x, int y, String text) {
        return staticChip(g, f, x, y, text, false, 0);
    }

    /** Static chip h 13 with an optional 7 px colour dot before the text; returns the width. */
    static int staticChip(GuiGraphicsExtractor g, Font f, int x, int y, String text, boolean withDot, int dotRgb) {
        String shown = text == null ? "" : text;
        int pad = withDot ? 11 : 0;
        int w = chipWidth(f, shown) + pad;
        g.fill(x, y, x + w, y + 13, NightShell.BLACK);
        g.fill(x + 2, y + 2, x + w - 2, y + 11, NightShell.RAISE);
        g.fill(x + 2, y + 2, x + w - 2, y + 3, HIGHLIGHT);
        if (withDot) dot(g, x + 4, y + 3, 7, dotRgb);
        g.text(f, shown, x + 5 + pad, y + 3, NightShell.INK, false);
        return w;
    }

    // ---- text ----

    /** Word-wrapped text, line step 10, ellipsis on the last allowed line; maxLines <= 0 = no limit. Returns the next y. */
    static int wrap(GuiGraphicsExtractor g, Font f, String text, int x, int y, int w, int color, int maxLines) {
        var lines = lines(f, text, w);
        int n = lines.size();
        if (maxLines > 0 && n > maxLines) {
            String last = lines.get(maxLines - 1);
            while (!last.isEmpty() && f.width(last + "…") > w) last = last.substring(0, last.length() - 1);
            lines = new ArrayList<>(lines.subList(0, maxLines));
            lines.set(maxLines - 1, last.stripTrailing() + "…");
            n = maxLines;
        }
        for (int i = 0; i < n; i++) g.text(f, lines.get(i), x, y + i * 10, color, false);
        return y + n * 10;
    }

    /** Lines of word-wrapped text (long words are cut). */
    static List<String> lines(Font f, String text, int w) {
        var out = new ArrayList<String>();
        if (text == null || text.isEmpty() || w <= 4) return out;
        for (String para : text.split("\n", -1)) {
            String line = "";
            for (String word : para.split(" ")) {
                if (word.isEmpty()) continue;
                String next = line.isEmpty() ? word : line + " " + word;
                if (f.width(next) <= w) {
                    line = next;
                    continue;
                }
                if (!line.isEmpty()) out.add(line);
                line = word;
                while (f.width(line) > w && line.length() > 1) {
                    String cut = f.plainSubstrByWidth(line, w);
                    if (cut.isEmpty()) cut = line.substring(0, 1);
                    out.add(cut);
                    line = line.substring(cut.length());
                }
            }
            out.add(line);
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) out.remove(out.size() - 1);
        return out;
    }

    /** Bold text at (x, y), shrunk down to 70 % and then cut with an ellipsis to fit w. */
    static void title(GuiGraphicsExtractor g, Font f, String text, int x, int y, int w, int color) {
        if (text == null || text.isEmpty() || w <= 4) return;
        Component c = Component.literal(text).withStyle(ChatFormatting.BOLD);
        int width = f.width(c);
        if (width <= w) {
            g.text(f, c, x, y, color, false);
            return;
        }
        float s = Math.max(.7f, w / (float) width);
        String shown = text;
        if (width * s > w) {
            while (shown.length() > 1 && f.width(Component.literal(shown + "…").withStyle(ChatFormatting.BOLD)) * s > w) {
                shown = shown.substring(0, shown.length() - 1);
            }
            shown += "…";
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y + (8 - 8 * s) / 2f).scale(s);
        g.text(f, Component.literal(shown).withStyle(ChatFormatting.BOLD), 0, 0, color, false);
        g.pose().popMatrix();
    }

    /** Plain text cut with an ellipsis to fit w. */
    static void cut(GuiGraphicsExtractor g, Font f, String text, int x, int y, int w, int color) {
        if (text == null || text.isEmpty() || w <= 4) return;
        g.text(f, fit(f, text, w), x, y, color, false);
    }

    static String fit(Font f, String text, int w) {
        if (text == null) return "";
        if (f.width(text) <= w) return text;
        return f.plainSubstrByWidth(text, Math.max(0, w - f.width("…"))) + "…";
    }

    /** Small (x0.8) text, cut to w. */
    static void small(GuiGraphicsExtractor g, Font f, String text, int x, int y, int w, int color) {
        if (text == null || text.isEmpty()) return;
        String shown = fit(f, text, Math.round(w / .8f));
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(.8f);
        g.text(f, shown, 0, 0, color, false);
        g.pose().popMatrix();
    }

    // ---- bits ----

    /** Progress bar: black ring, night track, coloured fill. */
    static void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, double frac, int color) {
        if (w <= 2 || h <= 2) return;
        int t = h >= 7 && w >= 12 ? 2 : 1;
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        g.fill(x + t, y + t, x + w - t, y + h - t, NightShell.NIGHT_BG);
        double f = Double.isNaN(frac) ? 0 : Math.clamp(frac, 0, 1);
        int fw = (int) Math.round((w - 2 * t) * f);
        if (fw > 0) g.fill(x + t, y + t, x + t + fw, y + h - t, 0xFF000000 | color);
    }

    /** Item (registry id) scaled to size x size; unknown ids draw nothing. */
    static void item(GuiGraphicsExtractor g, String id, int x, int y, int size) {
        var stack = EngineSnapshot.stack(id);
        if (stack == null) return;
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(size / 16f);
        g.fakeItem(stack, 0, 0);
        g.pose().popMatrix();
    }

    /** Player name with his title and nick colour (PersonaClient tags), shrunk to 70 % and then cut to fit w. */
    static void name(GuiGraphicsExtractor g, Font f, java.util.UUID id, String name, int x, int y, int w, int color) {
        String plain = name == null ? "" : name;
        Component c = id == null ? Component.literal(plain) : PersonaClient.decorate(id, Component.literal(plain));
        int width = f.width(c);
        if (width <= w) {
            g.text(f, c, x, y, color, false);
            return;
        }
        float s = w / (float) Math.max(1, width);
        if (s >= .7f) {
            g.pose().pushMatrix();
            g.pose().translate(x, y + (8 - 8 * s) / 2f).scale(s);
            g.text(f, c, 0, 0, color, false);
            g.pose().popMatrix();
            return;
        }
        cut(g, f, plain, x, y, w, color);
    }

    /** Team square with a 1 px black ring. */
    static void dot(GuiGraphicsExtractor g, int x, int y, int size, int rgb) {
        g.fill(x, y, x + size, y + size, NightShell.BLACK);
        if (size > 2) g.fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xFF000000 | rgb);
    }

    /** Table heads: muted x0.8 at the column x, 2 px black line at y+11. */
    static void tableHead(GuiGraphicsExtractor g, Font f, int y, int[] colX, String[] heads) {
        if (colX == null || heads == null || colX.length == 0) return;
        for (int i = 0; i < Math.min(colX.length, heads.length); i++) {
            int next = i + 1 < colX.length ? colX[i + 1] - 4 : colX[i] + 120;
            small(g, f, heads[i], colX[i], y + 1, next - colX[i], NightShell.MUTED);
        }
        int left = Math.max(0, colX[0] - 4);
        int right = colX[colX.length - 1] < CR ? CR : DR;
        g.fill(left, y + 11, right, y + 13, NightShell.BLACK);
    }

    /** Table row background; selected gets a gold 2 px left bar. */
    static void row(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean selected, boolean hover) {
        g.fill(x, y, x + w, y + h, selected ? 0x1AFFFFFF : hover ? 0x14FFFFFF : 0x0DFFFFFF);
        if (selected) g.fill(x, y, x + 2, y + h, NightShell.accent().color);
        if (hover && !selected) g.requestCursor(CursorTypes.POINTING_HAND);
    }

    /** Centred muted wrapped text. */
    static void empty(GuiGraphicsExtractor g, Font f, String text, int x, int y, int w, int h) {
        var lines = lines(f, text, Math.max(10, w - 16));
        int top = y + Math.max(0, (h - lines.size() * 10) / 2);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            g.text(f, line, x + (w - f.width(line)) / 2, top + i * 10, NightShell.MUTED, false);
        }
    }

    /** "mm:ss", "h:mm:ss" from one hour; negative gives "-". */
    static String clock(long sec) {
        if (sec < 0) return "-";
        long h = sec / 3600, m = sec % 3600 / 60, s = sec % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%02d:%02d", m, s);
    }

    // ---- rules ----

    static String plural(int n, String one, String few, String many) {
        int a = Math.abs(n) % 100, b = a % 10;
        if (a >= 11 && a <= 14) return many;
        if (b == 1) return one;
        if (b >= 2 && b <= 4) return few;
        return many;
    }

    private static int number(String s, int fallback) {
        if (s == null) return fallback;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Leading number of the State goal ("2 линии" -> 2), fallback when none. */
    private static int leading(String goal, int fallback) {
        if (goal == null) return fallback;
        int i = 0;
        while (i < goal.length() && Character.isDigit(goal.charAt(i))) i++;
        return i == 0 ? fallback : number(goal.substring(0, i), fallback);
    }

    static Rules rules(EngineWire.State s, EngineWire.Lobby lobby) {
        Map<String, String> o = lobby == null || lobby.options() == null ? Map.of() : lobby.options();
        String goal = s == null ? "" : s.goal() == null ? "" : s.goal();
        boolean fullCard = o.containsKey("winGoal") ? "card".equals(o.get("winGoal"))
            : o.containsKey("fullCard") ? "true".equalsIgnoreCase(o.get("fullCard"))
            : goal.toLowerCase(java.util.Locale.ROOT).contains("карточк");
        boolean lockout = o.containsKey("lockout") ? "true".equalsIgnoreCase(o.get("lockout")) : s != null && s.lockout();
        int cells = number(o.get("goalCells"), goal.contains("клет") ? leading(goal, 0) : 0);
        int lines = o.containsKey("goalLines") ? number(o.get("goalLines"), 1) : leading(goal, 1);
        int minutes = o.containsKey("timeLimitMin") ? number(o.get("timeLimitMin"), -1) : -1;
        String mode = o.getOrDefault("playMode", lockout ? "lockout" : "standard");
        String label = switch (mode) {
            case "hidden" -> "Вслепую";
            case "inventory" -> "Инвентарь";
            case "consume" -> "Сгорает";
            default -> lockout ? "Захват" : "Обычный";
        };
        String preset = lockout && lines == 2 && cells == 0 && minutes == 40 ? "Переполох"
            : !lockout && !"standard".equals(mode) ? label : fullCard ? "Вся карточка" : lockout ? "Захват" : minutes > 0 && minutes <= 20 ? "Блиц"
            : cells > 0 ? "Клетки" : lines > 1 ? "Несколько линий" : "Классика";
        String goalText = fullCard ? "закрыть всю карточку"
            : cells > 0 ? "закрыть " + cells + " " + plural(cells, "клетку", "клетки", "клеток")
            : "закрыть " + lines + " " + plural(lines, "линию", "линии", "линий");
        String sentence = switch (mode) {
            case "hidden" -> "Клетки скрыты до первой находки.";
            case "inventory" -> "Предмет должен оставаться у команды.";
            case "consume" -> "Предмет сдаётся при закрытии клетки.";
            default -> lockout ? "Клетка достаётся только первой команде." : "Клетку может закрыть каждая команда.";
        }
            + " Побеждает команда, которая первой сумеет " + goalText + "."
            + (minutes > 0 ? " Лимит " + minutes + " " + plural(minutes, "минута", "минуты", "минут") + "."
                : minutes == 0 ? " Без лимита времени." : "");
        var chips = new ArrayList<String>();
        chips.add("Режим · " + label);
        chips.add("Цель · " + goalText);
        if (lobby != null) {
            if (minutes > 0) chips.add(minutes + " " + plural(minutes, "минута", "минуты", "минут"));
            else if (minutes == 0) chips.add("Без таймера");
            String diff = o.get("difficulty");
            if (diff != null) {
                String name = switch (diff) {
                    case "easy" -> "Лёгкая";
                    case "medium" -> "Обычная";
                    case "hard" -> "Сложная";
                    case "extreme" -> "Экстрим";
                    case "master" -> "Мастер";
                    default -> diff;
                };
                String mix = o.get("cardMix");
                chips.add("Сложность · " + (mix != null && !"auto".equals(mix) ? "Свой состав" : name));
            }
            int size = number(o.get("teamSize"), -1);
            if (size > 0) chips.add("До " + size + " в команде");
        }
        return new Rules(o.getOrDefault("activeMode", preset), sentence, List.copyOf(chips));
    }

    /** Rules card: gold grid glyph + "Игра: preset", the sentence and static chips; returns the bottom y. */
    static int rulesBox(GuiGraphicsExtractor g, Font f, Rules r, int x, int y, int w) {
        if (r == null) return y;
        int inner = w - 16;
        var sentence = lines(f, r.sentence(), inner);
        if (sentence.size() > 4) sentence = sentence.subList(0, 4);
        // chip rows
        int rows = 0;
        int cx = 0;
        if (!r.chips().isEmpty()) {
            rows = 1;
            for (String c : r.chips()) {
                int cw = Math.min(chipWidth(f, c), inner);
                if (cx > 0 && cx + cw > inner) {
                    rows++;
                    cx = 0;
                }
                cx += cw + 4;
            }
        }
        int h = 8 + 10 + 4 + sentence.size() * 10 + (rows > 0 ? 4 + rows * 16 - 3 : 0) + 8;
        card(g, x, y, w, h, NightShell.RAISE);
        int gx = x + 8, gy = y + 8;
        for (int rr = 0; rr < 3; rr++) for (int c = 0; c < 3; c++) {
            g.fill(gx + c * 3, gy + rr * 3, gx + c * 3 + 2, gy + rr * 3 + 2, NightShell.accent().color);
        }
        title(g, f, "Игра · " + r.preset(), x + 22, y + 8, w - 30, NightShell.accent().color);
        int ty = y + 22;
        for (String line : sentence) {
            g.text(f, line, x + 8, ty, NightShell.INK, false);
            ty += 10;
        }
        if (rows > 0) {
            int ry = ty + 4;
            cx = 0;
            for (String c : r.chips()) {
                String shown = chipWidth(f, c) > inner ? fit(f, c, inner - 10) : c;
                int cw = chipWidth(f, shown);
                if (cx > 0 && cx + cw > inner) {
                    ry += 16;
                    cx = 0;
                }
                staticChip(g, f, x + 8 + cx, ry, shown);
                cx += cw + 4;
            }
        }
        return y + h;
    }

    // ---- input helpers ----

    /** Click regions collected while drawing; the last added wins. */
    static final class Hits {
        private record R(int x, int y, int w, int h, Runnable action) {}

        private final List<R> list = new ArrayList<>();

        void clear() { list.clear(); }

        void add(int x, int y, int w, int h, Runnable r) { list.add(new R(x, y, w, h, r)); }

        boolean click(double mx, double my) {
            for (int i = list.size() - 1; i >= 0; i--) {
                var r = list.get(i);
                if (mx >= r.x && my >= r.y && mx < r.x + r.w && my < r.y + r.h) {
                    if (r.action != null) r.action.run();
                    return true;
                }
            }
            return false;
        }

        boolean over(double mx, double my) {
            for (int i = list.size() - 1; i >= 0; i--) {
                var r = list.get(i);
                if (mx >= r.x && my >= r.y && mx < r.x + r.w && my < r.y + r.h) return true;
            }
            return false;
        }
    }

    /** Vertical scroll offset of a list (content and view heights in logical units). */
    static final class Scroll {
        int offset;

        void clamp(int content, int view) {
            offset = Math.clamp(offset, 0, Math.max(0, content - view));
        }

        /** amount > 0 = wheel up; returns true when the list can scroll at all. */
        boolean wheel(double amount, int step, int content, int view) {
            if (content <= view) {
                offset = 0;
                return false;
            }
            offset -= (int) Math.round(Math.signum(amount) * Math.max(1, step));
            clamp(content, view);
            return true;
        }
    }
}
