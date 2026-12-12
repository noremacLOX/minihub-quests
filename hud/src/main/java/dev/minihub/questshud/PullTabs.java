package dev.minihub.questshud;

import dev.minihub.questshud.MenuTheme.Tone;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * Shared strip of pull-out tabs that hang from the bottom edge of a window (results screen and journal).
 * Self-contained: only depends on {@link MenuTheme}. Draw the window first, then call {@link #draw}.
 *
 * <p>Tabs: section tabs (right = false) start at the left, the others are aligned to the right edge.
 * The active tab is joined to the window (window body fill, green underline, its name under it).
 * Icons are coloured 9x9 pixel bitmaps drawn at 2 px per pixel; the Minecraft font has no emoji.
 */
final class PullTabs {
    private PullTabs() {}

    /** id = what {@link #hit} returns, icon = key of {@link #icon} (or an emoji), name = tooltip and active label. */
    record Tab(String id, String icon, String name, boolean right) {}

    static final int W = 32;
    static final int H = 28;
    static final int GAP = 3;
    private static final int MARGIN = 12;

    /** Atlas of generated icons, 9 columns x 3 rows; the 32 px copy is sharper for small draws. */
    private static final Identifier ATLAS = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/itogi-icons.png");
    private static final Identifier ATLAS_SMALL = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/itogi-icons-32.png");
    /** Second atlas (settings and admin), 9 columns x 1 row. */
    private static final Identifier ATLAS2 = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/itogi-icons-2.png");
    private static final Identifier ATLAS2_SMALL = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/itogi-icons-2-32.png");
    private static final List<String> ATLAS2_KEYS = List.of("back", "plate", "theme", "hint", "size", "events", "prices", "rewards", "general");
    /** Third atlas (Bingo window), 9 columns x 1 row. */
    private static final Identifier ATLAS3 = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/itogi-icons-3.png");
    private static final Identifier ATLAS3_SMALL = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/itogi-icons-3-32.png");
    private static final List<String> ATLAS3_KEYS = List.of("teams", "feed", "ready", "recipe", "bell", "search", "medal", "bingo_x", "next");
    private static final List<String> ATLAS_KEYS = List.of("map", "stats", "nominations", "race", "chaos", "history", "cells", "camera",
        "admin", "settings", "close", "tasks", "shop", "window", "effects", "markers", "dim_o", "dim_n", "dim_e", "door", "skull",
        "portal", "bingo", "coins", "tracks", "podium", "compass");

    private static final Map<String, String[]> ICONS = new HashMap<>();
    private static final Map<String, String> EMOJI = new HashMap<>();
    private static final Map<Character, Integer> COLORS = new HashMap<>();

    static {
        String[][] c = {{"w", "F4F4F4"}, {"g", "6DC060"}, {"G", "3D8B3D"}, {"b", "4D9BFF"}, {"B", "2B5FB0"}, {"y", "FFC93C"},
            {"Y", "B5822A"}, {"r", "E5544C"}, {"R", "9C2F2F"}, {"o", "FF9E3D"}, {"p", "B06BFF"}, {"P", "6C3FB5"},
            {"s", "9AA0AA"}, {"S", "5A606B"}, {"c", "48DBDB"}, {"n", "8C5A34"}, {"x", "3A3F4A"}, {"e", "EAD9AE"},
            {"E", "B89B63"}, {"l", "C9CED6"}};
        for (var entry : c) COLORS.put(entry[0].charAt(0), 0xFF000000 | Integer.parseInt(entry[1], 16));

        icon("map", "EEEEEEEEE", "EggeEebeE", "EgeeEbeeE", "EeebEeeeE", "EeeeEeggE", "EbbeEeggE", "EeebbEeeE", "EeeeEbbbE",
            "EEEEEEEEE");
        icon("stats", ".........", "......gg.", "......gg.", "...bb.gg.", "...bb.gg.", "rr.bb.gg.", "rr.bb.gg.", "rr.bb.gg.",
            "xxxxxxxxx");
        icon("nominations", "yyyyyyyyy", "y.yyyyy.y", "y.yyyyy.y", ".yyyyyyy.", "..yyyyy..", "...yyy...", "....y....", "..YYYYY..",
            ".YYYYYYY.");
        icon("race", "S........", "S.......g", "S......g.", "S.....g..", "S....g...", "S..ggg...", "S.g......", "Sg.......",
            "SSSSSSSSS");
        icon("chaos", "p.......p", "pp.....pp", ".ppppppp.", "ppypppypp", "ppypppypp", "ppppppppp", ".pRRRRRp.", "..ppppp..",
            "...ppp...");
        icon("history", "nneeeeenn", ".neeeeen.", ".nexxxen.", ".neeeeen.", ".nexxxen.", ".neeeeen.", ".nexxeen.", ".neeeeen.",
            "nneeeeenn");
        icon("cells", "...gg....", "...gg....", ".gggggg..", ".gggggggg", ".gggggggg", ".gggggg..", ".gggggg..", ".gggggg..",
            ".........");
        icon("camera", ".........", "..sss....", "sssssssss", "sscccccss", "sccwwwccs", "sccwwwccs", "sscccccss", "sssssssss",
            ".........");
        icon("admin", "...oo.oo.", "...ooooo.", "....ooo..", "...ooo...", "..ooo....", ".ooo.....", "ooo......", "oo.......",
            ".........");
        icon("settings", "....s....", ".s.sss.s.", "..sssss..", ".sss.sss.", "sss...sss", ".sss.sss.", "..sssss..", ".s.sss.s.",
            "....s....");
        icon("close", "rr.....rr", ".rr...rr.", "..rr.rr..", "...rrr...", "....r....", "...rrr...", "..rr.rr..", ".rr...rr.",
            "rr.....rr");
        icon("tasks", "lllllllll", "lwwwwwwwl", "lwgwxxxwl", "lwwwwwwwl", "lwgwxxxwl", "lwwwwwwwl", "lwgwxxxwl", "lwwwwwwwl",
            "lllllllll");
        icon("shop", "nn.......", ".n.......", ".nyyyyyyy", "..yyyyyy.", "..yyyyyy.", "...yyyyy.", "...sssss.", "...x...x.",
            "..xx..xx.");
        icon("window", "sssssssss", "sbbbsbbbs", "sbbbsbbbs", "sbbbsbbbs", "sssssssss", "sbbbsbbbs", "sbbbsbbbs", "sbbbsbbbs",
            "sssssssss");
        icon("effects", "....y....", "....y....", "...yyy...", "yyyyyyyyy", "yyyywyyyy", "yyyyyyyyy", "...yyy...", "....y....",
            "....y....");
        icon("markers", "..rrrrr..", ".rrrrrrr.", ".rrwwwrr.", ".rrwwwrr.", ".rrrrrrr.", "..rrrrr..", "...rrr...", "....r....",
            ".........");

        alias("🗺", "map"); alias("📊", "stats"); alias("🏆", "nominations"); alias("📈", "race"); alias("😈", "chaos");
        alias("📜", "history"); alias("🧩", "cells"); alias("📷", "camera"); alias("🛠", "admin"); alias("⚙", "settings");
        alias("✖", "close"); alias("📋", "tasks"); alias("🛒", "shop"); alias("🪟", "window"); alias("✨", "effects");
        alias("📍", "markers");
    }

    private static void icon(String key, String... rows) { ICONS.put(key, rows); }
    private static void alias(String emoji, String key) { EMOJI.put(emoji, key); }

    /** True when the key has a generated icon in the atlas. */
    static boolean hasAtlas(String key) { return key != null && (ATLAS_KEYS.contains(key) || ATLAS2_KEYS.contains(key) || ATLAS3_KEYS.contains(key)); }

    /** Draws the atlas icon of a key at size x size screen pixels. Returns false (nothing drawn) for unknown keys. */
    static boolean iconSized(GuiGraphicsExtractor g, String keyOrEmoji, int x, int y, int size) {
        String key = keyOrEmoji;
        if (!hasAtlas(key) && keyOrEmoji != null) key = EMOJI.get(keyOrEmoji.replace("️", ""));
        int index = key == null ? -1 : ATLAS_KEYS.indexOf(key);
        int index2 = key == null ? -1 : ATLAS2_KEYS.indexOf(key);
        int index3 = key == null ? -1 : ATLAS3_KEYS.indexOf(key);
        if (index < 0 && index3 >= 0) {
            float u = index3 / 9f;
            g.blit(size <= 24 ? ATLAS3_SMALL : ATLAS3, x, y, x + size, y + size, u + .0005f, u + 1f / 9 - .0005f, .001f, 1f - .001f);
            return true;
        }
        if (index < 0 && index2 >= 0) {
            float u = index2 / 9f;
            float left = u + .0005f;
            float right = u + 1f / 9 - .0005f;
            // the back arrow is drawn mirrored (flipped horizontally) so it points the other way
            if ("back".equals(key)) {
                float swap = left;
                left = right;
                right = swap;
            }
            g.blit(size <= 24 ? ATLAS2_SMALL : ATLAS2, x, y, x + size, y + size, left, right, .001f, 1f - .001f);
            return true;
        }
        if (index < 0) return false;
        float u0 = index % 9 / 9f, v0 = index / 9 / 3f;
        g.blit(size <= 24 ? ATLAS_SMALL : ATLAS, x, y, x + size, y + size, u0 + .0005f, u0 + 1f / 9 - .0005f, v0 + .001f, v0 + 1f / 3 - .001f);
        return true;
    }

    /** Draws one icon given as key ("map", "stats", ...) or emoji; px = screen pixels per icon pixel (2 in tabs). */
    static void icon(GuiGraphicsExtractor g, String keyOrEmoji, int x, int y, int px) {
        if (iconSized(g, keyOrEmoji, x, y, 9 * px)) return;
        var rows = ICONS.get(keyOrEmoji);
        if (rows == null) rows = ICONS.get(EMOJI.get(keyOrEmoji == null ? "" : keyOrEmoji.replace("️", "")));
        if (rows == null) return;
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            for (int cIndex = 0; cIndex < row.length(); cIndex++) {
                char ch = row.charAt(cIndex);
                if (ch == '.') continue;
                g.fill(x + cIndex * px, y + r * px, x + (cIndex + 1) * px, y + (r + 1) * px, COLORS.getOrDefault(ch, 0xFFFFFFFF));
            }
        }
    }

    /** True when {@link #icon} knows this key or emoji. */
    static boolean hasIcon(String keyOrEmoji) {
        return keyOrEmoji != null && (hasAtlas(keyOrEmoji) || ICONS.containsKey(keyOrEmoji) || EMOJI.containsKey(keyOrEmoji.replace("️", "")));
    }

    /** Tab width and gap: the full size, or squeezed so left and right groups never overlap in a narrow window. */
    private static int[] metrics(List<Tab> tabs, int winW) {
        int n = Math.max(1, tabs.size());
        int avail = winW - 2 * MARGIN;
        if (n * (W + GAP) - GAP <= avail) return new int[] {W, GAP};
        int w = Math.clamp((avail - (n - 1)) / n, 14, W);
        return new int[] {w, 1};
    }

    private static int[] place(List<Tab> tabs, int index, int winX, int winY, int winW, int winH) {
        int[] mt = metrics(tabs, winW);
        int tw = mt[0], gap = mt[1];
        boolean right = tabs.get(index).right();
        int before = 0;
        int sameSide = 0;
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).right() != right) continue;
            sameSide++;
            if (i < index) before++;
        }
        int x = right ? winX + winW - MARGIN - sameSide * (tw + gap) + gap + before * (tw + gap) : winX + MARGIN + before * (tw + gap);
        return new int[] {x, winY + winH - 1};
    }

    /** Id of the tab under the mouse or null. */
    static String hit(int winX, int winY, int winW, int winH, List<Tab> tabs, double mouseX, double mouseY) {
        int tw = metrics(tabs, winW)[0];
        for (int i = tabs.size() - 1; i >= 0; i--) { // topmost (drawn last) first
            int[] p = place(tabs, i, winX, winY, winW, winH);
            if (mouseX >= p[0] && mouseX < p[0] + tw && mouseY >= p[1] && mouseY < p[1] + H) return tabs.get(i).id();
        }
        return null;
    }

    /**
     * Draws the strip under the window rectangle (winX, winY, winW, winH). Returns the name of the hovered tab
     * (for a tooltip) or null. activeId may be null or "" (no active tab).
     */
    /** Inverted colours (open tab dark, closed light); set from the client options. */
    static volatile boolean inverted = true;

    static String draw(GuiGraphicsExtractor g, Font font, MenuTheme theme, int winX, int winY, int winW, int winH,
            List<Tab> tabs, String activeId, int mouseX, int mouseY) {
        int green = theme.shade(0xFF788C4E, Tone.ACTION);
        int bright = theme.shade(0xFF9CC25F, Tone.EMPHASIS); // frame of the open tab
        int border = theme.shade(0xFF68523E, Tone.LINE);
        // every colour comes from the current theme: inactive tabs are plain window body, the open tab is the lighter card tone
        int bodyTop = theme.shade(0xFFEDD9B2, Tone.PAPER);
        int bodyBottom = theme.shade(0xFFE9D3A6, Tone.PAPER);
        int openTop = theme.shade(0xFFFCEDCE, Tone.CARD);
        int openBottom = theme.shade(0xFFF1DDB5, Tone.CARD);
        int hoverTop = theme.shade(0xFFF7E9CA, Tone.CARD);
        int hoverBottom = theme.shade(0xFFEBD8AE, Tone.CARD);
        int veil = 0x78000000 | bodyBottom & 0xFFFFFF;
        boolean inv = inverted;
        if (inv) { // open tab dark, closed tabs light card tone
            openTop = theme.shade(0xFF4E3C2D, Tone.HEADER);
            openBottom = theme.shade(0xFF372B22, Tone.HEADER);
            bodyTop = theme.shade(0xFFFCEDCE, Tone.CARD);
            bodyBottom = theme.shade(0xFFF1DDB5, Tone.CARD);
            hoverTop = theme.shade(0xFFFFF4DC, Tone.CARD);
            hoverBottom = theme.shade(0xFFF7E8C6, Tone.CARD);
        }
        String hovered = null;
        boolean night = theme.night();
        int W = metrics(tabs, winW)[0];
        String hitId = hit(winX, winY, winW, winH, tabs, mouseX, mouseY);
        // inactive tabs first, the open one last so it overlaps the window frame
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < tabs.size(); i++) {
                var tab = tabs.get(i);
                boolean active = tab.id().equals(activeId);
                if (active != (pass == 1)) continue;
                int[] p = place(tabs, i, winX, winY, winW, winH);
                int x = p[0];
                int y = p[1];
                boolean hover = tab.id().equals(hitId);
                if (hover && !active) hovered = tab.name();
                int bottom = y + H;
                if (night) {
                    nightTab(g, theme, x, y, W, active, hover, inv);
                } else if (active) {
                    // raised by 4 px and taller by 2: covers the window's bottom frame lines, open at the top (no seam line)
                    int top = y - 4;
                    g.fill(x, top, x + W, bottom + 2, bright);
                    g.fillGradient(x + 1, top, x + W - 1, bottom + 1, openTop, openBottom);
                    g.fill(x + 2, bottom - 2, x + W - 2, bottom, green);
                } else {
                    g.fill(x, y, x + W, bottom, border);
                    g.fillGradient(x + 1, y, x + W - 1, bottom - 1, hover ? hoverTop : bodyTop, hover ? hoverBottom : bodyBottom);
                }
                int is = Math.min(20, W - 4);
                int iy = y + 3;
                if (!iconSized(g, tab.icon(), x + (W - is) / 2, iy, is)) icon(g, tab.icon(), x + (W - 18) / 2, y + 4, W >= 22 ? 2 : 1);
                // inactive tabs are dimmed with a veil of their own plate colour; the hovered one is half dimmed
                if (!active && !inv && !night) g.fill(x + 2, iy - 1, x + W - 2, iy + is + 1, hover ? (veil & 0x00FFFFFF | 0x38000000) : veil);
                if (active) {
                    g.pose().pushMatrix();
                    float s = .75f;
                    int tw = font.width(tab.name());
                    g.pose().translate(x + (W - tw * s) / 2f, y + H + 4).scale(s);
                    // the label sits on the dark game backdrop: own dark box and light text in every theme
                    g.fill(-3, -2, tw + 3, 9, 0xB0101318);
                    g.text(font, tab.name(), 0, 0, night ? theme.swatchColor(Tone.EMPHASIS) : 0xFFF1F2F5, false);
                    g.pose().popMatrix();
                }
            }
        }
        return hovered;
    }

    /**
     * Night and gold tab (prototype .nav): closed = dark tile with a black outline, hovered = raised tile; the open one is
     * raised above the window edge, joined to the window body (no seam line) and carries the gold stripe on its left.
     * Inverted ("Цвет язычков"): the open tab is the dark header tile, closed tabs are the raised card tile.
     */
    private static void nightTab(GuiGraphicsExtractor g, MenuTheme theme, int x, int y, int w, boolean active, boolean hover, boolean inverted) {
        int bottom = y + H;
        int raise = theme.swatchColor(Tone.CARD);
        int dark = theme.swatchColor(Tone.HEADER);
        if (active) {
            int top = y - 4;
            g.fill(x, top, x + w, bottom + 2, 0xFF000000);
            g.fill(x + 2, top, x + w - 2, bottom, inverted ? dark : raise);
            g.fill(x + 2, top, x + 5, bottom, theme.swatchColor(Tone.ACTION));
        } else {
            g.fill(x, y, x + w, bottom, 0xFF000000);
            g.fill(x + 2, y, x + w - 2, bottom - 2, inverted ? (hover ? NightShell.HOVER : raise) : (hover ? raise : dark));
            WindowArt.bevel(g, x + 1, y - 1, w - 2, H - 1);
        }
    }

    /** Space the top corner tab needs above the window. */
    static final int TOP_EXTRA = H - 2;

    /** slot 0 = the close cross at the corner, slot 1 = the back arrow to its left. */
    private static int[] topPlace(int winX, int winY, int winW, int slot) {
        return new int[] {winX + winW - MARGIN - W - slot * (W + GAP), winY - H + 3};
    }

    /** True when the point is on the close tab that sticks out above the top right corner of the window. */
    static boolean hitTop(int winX, int winY, int winW, double mouseX, double mouseY) { return hitTop(winX, winY, winW, mouseX, mouseY, 0); }

    /** True on the back arrow tab left of the close cross (only drawn when there is somewhere to go back to). */
    static boolean hitTopBack(int winX, int winY, int winW, double mouseX, double mouseY) { return hitTop(winX, winY, winW, mouseX, mouseY, 1); }

    private static boolean hitTop(int winX, int winY, int winW, double mouseX, double mouseY, int slot) {
        int[] p = topPlace(winX, winY, winW, slot);
        return mouseX >= p[0] && mouseX < p[0] + W && mouseY >= p[1] && mouseY < p[1] + H - 3;
    }

    /** Draws a close tab ("close" icon) that sticks out above the top right corner. */
    static void drawTop(GuiGraphicsExtractor g, MenuTheme theme, int winX, int winY, int winW, String icon,
            int mouseX, int mouseY) {
        drawTop(g, theme, winX, winY, winW, icon, mouseX, mouseY, 0);
    }

    /** Draws the back arrow tab left of the close cross, same title-bar material; the icon is mirrored by the atlas. */
    static void drawTopBack(GuiGraphicsExtractor g, MenuTheme theme, int winX, int winY, int winW, int mouseX, int mouseY) {
        drawTop(g, theme, winX, winY, winW, hasAtlas("back") ? "back" : "close", mouseX, mouseY, 1);
    }

    private static void drawTop(GuiGraphicsExtractor g, MenuTheme theme, int winX, int winY, int winW, String icon,
            int mouseX, int mouseY, int slot) {
        int[] p = topPlace(winX, winY, winW, slot);
        int x = p[0];
        int y = p[1];
        boolean hover = hitTop(winX, winY, winW, mouseX, mouseY, slot);
        if (theme.night()) {
            // dark tile with a black outline that grows out of the header; the close cross turns dark rose on hover
            int seamNight = winY + 3;
            g.fill(x, y, x + W, seamNight, 0xFF000000);
            g.fill(x + 2, y + 2, x + W - 2, seamNight, hover ? slot == 0 ? 0xFF5A1F2C : NightShell.HOVER : theme.swatchColor(Tone.CARD));
            g.fill(x + 2, y + 2, x + W - 2, y + 3, 0x24FFFFFF);
            int isNight = Math.min(20, W - 4);
            if (!iconSized(g, icon, x + (W - isNight) / 2, y + 3, isNight)) icon(g, icon, x + (W - 18) / 2, y + 4, 2);
            return;
        }
        // same material as the title bar (frame colour, dark header gradient); the tab grows out of the header's top edge
        int frame = theme.shade(0xFF8B6A45, Tone.LINE);
        int top1 = theme.shade(hover ? 0xFF6E5842 : 0xFF5F4A39, Tone.HEADER);
        int top2 = theme.shade(hover ? 0xFF5C4838 : 0xFF4E3C2D, Tone.HEADER);
        int seam = winY + 3;
        g.fill(x, y, x + W, seam, frame);
        g.fillGradient(x + 1, y + 1, x + W - 1, seam, top1, top2); // no bottom border: it continues into the title bar
        int is = Math.min(20, W - 4);
        if (!iconSized(g, icon, x + (W - is) / 2, y + 3, is)) icon(g, icon, x + (W - 18) / 2, y + 4, 2);
    }
}
