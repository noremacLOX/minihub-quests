package dev.minihub.questshud;

import dev.minihub.questshud.BingoData.Feed;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questshud.BingoData.Tile;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Shared drawing helpers of the Bingo panels: card grids, tooltips, time text, click regions. */
final class BingoDraw {
    private BingoDraw() {}

    /** Hovered cell of a grid. */
    record Hit(Team team, int col, int row, Tile tile) {}

    /** Click regions collected while drawing; the panel's click() runs the topmost hit. */
    static final class Hits {
        private record R(int x, int y, int w, int h, Runnable action) {}

        private final List<R> list = new ArrayList<>();

        void clear() { list.clear(); }

        void add(int x, int y, int w, int h, Runnable action) { list.add(new R(x, y, w, h, action)); }

        boolean click(double mx, double my) {
            for (int i = list.size() - 1; i >= 0; i--) {
                var r = list.get(i);
                if (mx >= r.x && my >= r.y && mx < r.x + r.w && my < r.y + r.h) {
                    r.action.run();
                    return true;
                }
            }
            return false;
        }
    }

    static int opaque(int rgb) { return 0xFF000000 | rgb & 0xFFFFFF; }

    static int withAlpha(int rgb, int alpha) { return alpha << 24 | rgb & 0xFFFFFF; }

    static void border(GuiGraphicsExtractor g, int x, int y, int w, int h, int t, int color) {
        if (t == 1 && w >= 40 && h >= 30 && color == NightShell.LINE && WindowArt.night()) {
            // night: panel boxes get the prototype's 2 px black outline and inset highlight instead of the thin line
            t = 2;
            color = NightShell.BLACK;
            g.fill(x + 2, y + 2, x + w - 2, y + 3, 0x14FFFFFF);
            g.fill(x + 2, y + 3, x + 3, y + h - 2, 0x14FFFFFF);
            g.fill(x + 3, y + h - 3, x + w - 2, y + h - 2, 0x55000000);
            g.fill(x + w - 3, y + 3, x + w - 2, y + h - 3, 0x55000000);
        }
        rawBorder(g, x, y, w, h, t, color);
    }

    /** Plain outline with no night override (card cells keep their thin line at every size). */
    private static void rawBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int t, int color) {
        g.fill(x, y, x + w, y + t, color);
        g.fill(x, y + h - t, x + w, y + h, color);
        g.fill(x, y + t, x + t, y + h - t, color);
        g.fill(x + w - t, y + t, x + w, y + h - t, color);
    }

    /** Section heading: accent text; in the night theme the prototype's small muted letter-spaced capitals. */
    static void heading(GuiGraphicsExtractor g, ItogiView view, String text, int x, int y) {
        if (view.theme().night()) NightShell.heading(g, view.font(), text, x, y, view.muted());
        else g.text(view.font(), text, x, y, view.accent(), false);
    }

    static String time(long seconds) {
        if (seconds < 0 || seconds == BingoBridge.NONE) return "-";
        long h = seconds / 3600, m = seconds / 60 % 60, s = seconds % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%d:%02d", m, s);
    }

    /** Feed message without Bingo's own leading "[m:ss]" time prefix (the panels draw their own time column). */
    static String feedText(String raw) { return raw.replaceFirst("^\\[\\d+:\\d+(:\\d+)?\\]\\s*", ""); }

    /** Shows a tooltip at the panel position (mx, my): the results window converts it from its scaled frame. */
    static void tip(GuiGraphicsExtractor g, ItogiView view, List<Component> lines, int mx, int my) {
        if (view instanceof ItogiScreen screen) screen.componentTooltip(lines, mx, my);
        else g.setComponentTooltipForNextFrame(view.font(), lines, mx, my);
    }

    /** Component as plain text without player-head objects (Bingo puts "[unknown player head]" objects into names). */
    static String plain(Component c) {
        StringBuilder sb = new StringBuilder();
        c.visit((style, s) -> {
            if (!(style.getFont() instanceof FontDescription.PlayerSprite)) sb.append(s);
            return Optional.<Boolean>empty();
        }, Style.EMPTY);
        return sb.toString().strip();
    }

    /** Feed message as styled text (player heads stay, drawn by the font) without Bingo's leading "[m:ss]" prefix. */
    static FormattedText body(Component c) {
        List<FormattedText> parts = new ArrayList<>();
        boolean[] first = {true};
        c.visit((style, s) -> {
            if (first[0]) {
                String t = s.strip();
                if (t.isEmpty() || t.matches("\\[\\d+:\\d+(:\\d+)?\\]")) return Optional.<Boolean>empty(); // Bingo's own "[m:ss]" prefix
                first[0] = false;
                s = feedText(s);
            }
            if (!s.isEmpty()) parts.add(FormattedText.of(s, style));
            return Optional.<Boolean>empty();
        }, Style.EMPTY);
        return FormattedText.composite(parts);
    }

    /** Same text with Bingo's colours removed (they are made for the dark HUD and are unreadable on paper); heads and fonts stay. */
    static FormattedText flat(FormattedText t) {
        List<FormattedText> parts = new ArrayList<>();
        t.visit((style, s) -> {
            parts.add(FormattedText.of(s, style.withColor((net.minecraft.network.chat.TextColor) null)));
            return Optional.<Boolean>empty();
        }, Style.EMPTY);
        return FormattedText.composite(parts);
    }

    /** Draws styled text cut to maxWidth with an ellipsis; returns true when it was cut (callers add a hover tooltip). */
    static boolean text(GuiGraphicsExtractor g, Font font, FormattedText t, int x, int y, int color, int maxWidth) {
        t = flat(t);
        boolean cut = font.width(t) > maxWidth;
        FormattedText shown = cut ? FormattedText.composite(font.substrByWidth(t, Math.max(0, maxWidth - font.width("…"))), FormattedText.of("…")) : t;
        g.text(font, Language.getInstance().getVisualOrder(shown), x, y, color, false);
        return cut;
    }

    /** Themed button with an atlas icon at the left of the label. */
    static void iconButton(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, String label, String icon, boolean selected, int mx, int my) {
        view.button(g, x, y, w, h, "", selected, mx, my);
        var font = view.font();
        int is = Math.min(h - 3, 12);
        int total = is + 3 + font.width(label);
        int tx = x + Math.max(2, (w - total) / 2);
        PullTabs.iconSized(g, icon, tx, y + (h - is) / 2, is);
        boolean night = view.theme() != null && view.theme().night();
        g.text(font, label, tx + is + 3, y + (h - 8) / 2, selected ? (night ? NightShell.ON_GOLD : view.paper()) : view.ink(), false);
    }

    /** Fits the text to maxWidth with an ellipsis. */
    static String fit(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("…"))) + "…";
    }

    static MutableComponent teamName(Team t) {
        return Component.literal(t.plainName()).withColor(t.color() & 0xFFFFFF);
    }

    // ---- card grid ----

    /**
     * Draws the card grid of a team with the top-left corner at (x, y); cell = pitch in pixels.
     * Fill = captured by the card's own team, coloured outline = captured by another team, locked / hidden cells greyed.
     * Returns the cell under the mouse or null.
     */
    static Hit grid(GuiGraphicsExtractor g, ItogiView view, Snapshot snap, Team team, int x, int y, int cell, int mx, int my) {
        Hit hit = null;
        int n = team.size();
        int inner = cell - 2;
        int ink = view.ink();
        // night: prototype .cell (raised fill, 2 px black ring with bevel), gold hover ring, night veil on locked cells
        boolean night = view.theme() != null && view.theme().night();
        int base = night ? 2 : 0;
        for (int row = 0; row < n; row++) {
            for (int col = 0; col < n; col++) {
                Tile t = team.tile(col, row);
                int cx = x + col * cell;
                int cy = y + row * cell;
                int w = inner, h = inner;
                if (night) NightKit.card(g, cx, cy, w, h, NightShell.RAISE);
                else {
                    g.fill(cx, cy, cx + w, cy + h, view.card());
                    rawBorder(g, cx, cy, w, h, 1, view.line());
                }
                if (t == null) continue;
                boolean own = team.has(t);
                int th = cell >= 20 ? 2 : 1;
                int ring = base;
                if (own) {
                    // captured by this team: strong team-colour fill, solid border, check mark (see markOwn)
                    int in = Math.max(1, base);
                    g.fill(cx + in, cy + in, cx + w - in, cy + h - in, withAlpha(team.color(), OWN_ALPHA));
                    border(g, cx + base, cy + base, w - base * 2, h - base * 2, th, opaque(team.color()));
                    ring = base + th;
                }
                for (String key : t.captured()) {
                    if (key.equals(team.key())) continue;
                    Team other = snap.team(key);
                    int color = other == null ? (night ? NightShell.MUTED : 0x909090) : other.color();
                    border(g, cx + ring, cy + ring, w - ring * 2, h - ring * 2, th, opaque(color));
                    ring += th;
                }
                if (t.hidden()) {
                    String q = "?";
                    g.text(view.font(), q, cx + (w - view.font().width(q)) / 2, cy + (h - 8) / 2, ink, false);
                } else {
                    icon(g, t, cx + 1 + (w - 2 - iconSize(cell)) / 2, cy + 1 + (h - 2 - iconSize(cell)) / 2, iconSize(cell));
                }
                if (t.locked() || t.hidden()) {
                    int in = Math.max(1, base);
                    g.fill(cx + in, cy + in, cx + w - in, cy + h - in, night ? 0xA0000000 | NightShell.NIGHT_BG & 0xFFFFFF : 0x8C808080);
                }
                if (own && cell >= 18) check(g, cx + w - 10, cy + th + 1);
                if (mx >= cx && my >= cy && mx < cx + cell && my < cy + cell) {
                    hit = new Hit(team, col, row, t);
                    if (night) NightKit.ring(g, cx, cy, w, h, 2, NightShell.GOLD);
                    else border(g, cx, cy, w, h, 1, 0xFFFFFFFF);
                }
            }
        }
        return hit;
    }

    /** Fill opacity of a cell the card's own team has captured. */
    static final int OWN_ALPHA = 0xB0;

    private static final int[][] CHECK = {{0, 2}, {1, 3}, {2, 4}, {3, 3}, {4, 2}, {5, 1}, {6, 0}};

    /** Small pixel check mark (white with a black outline, 9 x 7) with its top-left corner at (x, y). */
    static void check(GuiGraphicsExtractor g, int x, int y) {
        for (int[] p : CHECK) g.fill(x + p[0] - 1, y + p[1] - 1, x + p[0] + 2, y + p[1] + 3, 0xFF000000);
        for (int[] p : CHECK) g.fill(x + p[0], y + p[1], x + p[0] + 1, y + p[1] + 2, 0xFFFFFFFF);
    }

    static int iconSize(int cell) { return Math.max(6, Math.min(32, cell - 6)); }

    /** Draws a tile's item scaled to size x size (cycles through the item list for tag cells). */
    static void icon(GuiGraphicsExtractor g, Tile t, int x, int y, int size) {
        var stack = t.stack();
        if (!t.cycle().isEmpty()) stack = t.cycle().get((int) (System.currentTimeMillis() / 1000 % t.cycle().size()));
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(size / 16f);
        g.fakeItem(stack, 0, 0);
        g.pose().popMatrix();
    }

    // ---- tooltips ----

    /** Plain "get this item" cell: Item action and the tile id is the item's registry id (not a task such as bells rung). */
    static boolean isPlainItem(Tile t) { return BingoClassify.classify(t) == BingoClassify.Kind.PLAIN_ITEM; }

    private static final java.util.Map<String, List<String>> CHALLENGES = new java.util.HashMap<>();

    /** Item ids of an "all_of" challenge, read from Bingo's objective JSON (data/.../objectives/challenge/*.json); empty otherwise. */
    static List<String> challengeItems(Tile t) {
        int colon = t.id().indexOf(':');
        String path = colon < 0 ? t.id() : t.id().substring(colon + 1);
        if (!path.startsWith("challenge/") && !path.startsWith("simplified/")) return List.of();
        return CHALLENGES.computeIfAbsent(path, p -> {
            try (var in = BingoBridge.class.getClassLoader().getResourceAsStream(
                    "data/yet-another-minecraft-bingo/yet-another-minecraft-bingo/objectives/" + p + ".json")) {
                if (in == null) return List.of();
                var json = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                if (!json.has("objectives") || !json.get("objectives").isJsonArray()) return List.of();
                List<String> ids = new ArrayList<>();
                for (var e : json.getAsJsonArray("objectives")) if (e.isJsonPrimitive()) ids.add(e.getAsString());
                return ids;
            } catch (Exception e) {
                return List.of();
            }
        });
    }

    /** Seconds when a team scored the item according to the feed, else -1. */
    private static long scoredAt(Snapshot s, String teamKey, Tile t) {
        for (Feed f : s.feed()) {
            if (f.teamKey().equals(teamKey) && !f.itemId().isEmpty() && f.itemId().equals(t.itemId())) return f.seconds();
        }
        return -1;
    }

    static List<Component> tooltip(Snapshot s, Team owner, Tile t) { return tooltip(s, owner, t, true); }

    /** {@code clickable}: false where a click does not open the details panel (no "Подробнее: клик" line). */
    static List<Component> tooltip(Snapshot s, Team owner, Tile t, boolean clickable) {
        List<Component> lines = new ArrayList<>();
        if (t.hidden()) {
            lines.add(Component.literal("???"));
            return lines;
        }
        lines.add(t.name().copy().withColor(0xFFFFFF));
        var keys = new ArrayList<>(t.captured());
        if (t.achieved() && !keys.contains(owner.key())) keys.add(0, owner.key());
        for (String key : keys) {
            Team who = s.team(key);
            MutableComponent line = who == null ? Component.literal(key) : teamName(who);
            long at = scoredAt(s, key, t);
            if (at >= 0) line.append(Component.literal(" · " + time(at)).withColor(0xFFFF55));
            lines.add(line);
        }
        if (!keys.contains(owner.key())) {
            lines.add(teamName(owner).append(Component.literal(": ещё нет").withColor(0xFF6A6A)));
        }
        if (t.progress() > 0 && t.progress() < 1) {
            lines.add(Component.literal("Прогресс: " + Math.round(t.progress() * 100) + "%").withColor(0xB0D8FF));
        }
        for (Component lore : t.lore()) lines.add(lore.copy().withColor(0xAAAAAA));
        if (t.locked()) lines.add(Component.literal("Закрыто").withColor(0x9A9A9A));
        // "Где взять" / JEI only for plain items and item collections (BingoClassify); tasks show Bingo's own text only.
        boolean jei = BingoBridge.jeiLoaded();
        var kind = BingoClassify.classify(t);
        var howto = BingoHowto.get(t);
        if (howto != null) {
            String where = kind == BingoClassify.Kind.TASK ? null : BingoWhere.get(t.itemId());
            if (where != null) {
                lines.add(Component.literal("Где взять: ").withColor(0x8BD450).append(Component.literal(shorten(where, 56)).withColor(0xDDDDDD)));
            } else if (howto.ways() != null && !howto.ways().isEmpty()) {
                var w = howto.ways().get(0);
                String text = (w.title() == null || w.title().isBlank() ? "" : w.title() + ": ") + (w.text() == null ? "" : w.text());
                String two = shorten(text, 100);
                int cut = two.length() > 50 ? two.lastIndexOf(' ', 50) : -1;
                if (cut < 20) lines.add(Component.literal(two).withColor(0xDDDDDD));
                else {
                    lines.add(Component.literal(two.substring(0, cut)).withColor(0xDDDDDD));
                    lines.add(Component.literal(two.substring(cut + 1)).withColor(0xDDDDDD));
                }
            }
            if (clickable) lines.add(Component.literal("Подробнее: клик").withColor(0x8BD450));
            if (kind != BingoClassify.Kind.TASK && jei && !t.itemId().isEmpty()) lines.add(Component.literal("[R] рецепт в JEI").withColor(0x8A8A8A));
            String blocks = blocksNote(t);
            if (kind == BingoClassify.Kind.TASK && blocks != null) lines.add(Component.literal(blocks).withColor(0xB0D8FF));
        } else if (kind == BingoClassify.Kind.PLAIN_ITEM) {
            hint(lines, t.itemId(), jei, false);
        } else if (kind == BingoClassify.Kind.COLLECTION) {
            List<String> ids = new ArrayList<>(challengeItems(t));
            if (ids.isEmpty()) for (var st : t.cycle()) ids.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).toString());
            if (ids.isEmpty() && !t.itemId().isEmpty()) ids.add(t.itemId());
            if (ids.size() == 1) hint(lines, ids.get(0), jei, false);
            else if (!ids.isEmpty()) {
                lines.add(Component.literal("Нужно:").withColor(0x8BD450));
                int shown = 0;
                for (String id : ids) {
                    if (shown++ >= 8) { lines.add(Component.literal("… и ещё " + (ids.size() - 8)).withColor(0x8A8A8A)); break; }
                    var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id));
                    MutableComponent line = Component.literal("· ").withColor(0x8A8A8A).append(new net.minecraft.world.item.ItemStack(item).getHoverName().copy().withColor(0xDDDDDD));
                    String where = BingoWhere.get(id);
                    if (where != null && where.length() <= 40) line.append(Component.literal(" - " + where).withColor(0x9A9A9A));
                    lines.add(line);
                }
                if (jei) lines.add(Component.literal("[R] рецепт в JEI").withColor(0x8A8A8A));
            }
        } else {
            String blocks = blocksNote(t);
            if (blocks != null) lines.add(Component.literal(blocks).withColor(0xB0D8FF));
        }
        return lines;
    }

    /** Cuts to about {@code max} characters at a word boundary, "…" on the end; the tooltip wraps it to two lines. */
    private static String shorten(String s, int max) {
        if (s.length() <= max) return s;
        int cut = s.lastIndexOf(' ', max);
        return s.substring(0, cut > max / 2 ? cut : max).stripTrailing() + "…";
    }

    private static void hint(List<Component> lines, String itemId, boolean jei, boolean shortOnly) {
        String where = BingoWhere.get(itemId);
        if (where != null) {
            lines.add(Component.literal("Где взять: ").withColor(0x8BD450).append(Component.literal(where).withColor(0xDDDDDD)));
            if (jei) lines.add(Component.literal("[R] рецепт в JEI").withColor(0x8A8A8A));
        } else if (jei) {
            lines.add(Component.literal("Крафт: [R] рецепт в JEI").withColor(0x8BD450));
        }
    }

    private static final java.util.regex.Pattern CM = java.util.regex.Pattern.compile("(\\d[\\d\u00a0 ]*)\\s*(?:см|cm)");

    /** "(42 блока)" note for stat tasks measured in centimetres (ride distances): cm / 100. */
    static String blocksNote(Tile t) {
        StringBuilder all = new StringBuilder(t.name().getString());
        for (var l : t.lore()) all.append(' ').append(l.getString());
        var m = CM.matcher(all);
        if (!m.find()) return null;
        try {
            long cm = Long.parseLong(m.group(1).replaceAll("[^0-9]", ""));
            long blocks = cm / 100;
            long mod10 = blocks % 10, mod100 = blocks % 100;
            String word = mod10 == 1 && mod100 != 11 ? "блок" : mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14) ? "блока" : "блоков";
            return cm + " см (" + blocks + " " + word + ")";
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---- scaled team layouts ----

    /** Result of {@link #fit}: how many cards per row, rows and the cell pitch so everything stays inside the area. */
    record Layout(int perRow, int rows, int cell, int slotW, int slotH) {}

    static Layout fit(int count, int w, int h, int n, int header, int footer, int gap) {
        Layout best = null;
        for (int perRow = 1; perRow <= Math.max(1, count); perRow++) {
            int rows = (count + perRow - 1) / perRow;
            int slotW = (w - (perRow - 1) * gap) / perRow;
            int slotH = (h - (rows - 1) * gap) / rows;
            int cell = Math.min((slotW - 6) / n, (slotH - header - footer - 6) / n);
            cell = Math.min(cell, 30);
            if (cell < 4) cell = 4;
            if (best == null || cell > best.cell()) best = new Layout(perRow, rows, cell, slotW, slotH);
        }
        return best;
    }
}
