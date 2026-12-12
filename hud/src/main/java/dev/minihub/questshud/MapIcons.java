package dev.minihub.questshud;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Small pixel icons for the post-match screen. The Minecraft font has no colour emoji, so the emoji that
 * panels return from {@link ItogiPanel#icon()} are mapped to 9x9 bitmaps drawn with fills.
 * 'i' = the theme ink colour, other letters are fixed colours (see {@link #COLORS}).
 */
final class MapIcons {
    private MapIcons() {}

    static final int SIZE = 9;
    private static final Map<Character, Integer> COLORS = new HashMap<>();
    private static final Map<String, String[]> ICONS = new HashMap<>();
    private static final Map<String, String> EMOJI = new HashMap<>();

    static {
        COLORS.put('w', 0xFFF2F2F2); COLORS.put('g', 0xFF6DC060); COLORS.put('G', 0xFF3D8B3D);
        COLORS.put('b', 0xFF4D9BFF); COLORS.put('B', 0xFF2B5FB0); COLORS.put('y', 0xFFFFC93C);
        COLORS.put('Y', 0xFFB5822A); COLORS.put('r', 0xFFE5544C); COLORS.put('R', 0xFF9C2F2F);
        COLORS.put('o', 0xFFFF9E3D); COLORS.put('p', 0xFFB06BFF); COLORS.put('P', 0xFF6C3FB5);
        COLORS.put('s', 0xFF9AA0AA); COLORS.put('S', 0xFF5A606B); COLORS.put('c', 0xFF48DBDB);
        COLORS.put('n', 0xFF8C5A34); COLORS.put('k', 0xFF111111); COLORS.put('f', 0xFFE9B98A); COLORS.put('N', 0xFFB07A44);

        icon("map", ".........", "gggbbbyyy", "gGgbBbyYy", "gggbrbyyy", "gGgbBbyYy", "gggbbbyyy", "gGgbBbyYy",
            "gggbbbyyy", ".........");
        icon("stats", ".........", "......gg.", "......gg.", "...bb.gg.", "...bb.gg.", "rr.bb.gg.", "rr.bb.gg.",
            "rr.bb.gg.", "iiiiiiiii");
        icon("trophy", "yyyyyyyyy", "y.yyyyy.y", "y.yyyyy.y", ".yyyyyyy.", "..yyyyy..", "...yyy...", "....y....",
            "..YYYYY..", ".YYYYYYY.");
        icon("scroll", ".yyyyyyy.", "yYYYYYYYy", "yYwwwwwYy", "yYwiiiwYy", "yYwwwwwYy", "yYwiiiwYy", "yYwwwwwYy",
            "yYYYYYYYy", ".yyyyyyy.");
        icon("race", "s........", "s.......g", "s......g.", "s.....g..", "s....g...", "s..ggg...", "s.g......",
            "sg.......", "sssssssss");
        icon("chaos", "p.......p", "pp.....pp", ".ppppppp.", "ppypppypp", "ppypppypp",
            "ppppppppp", ".pRRRRRp.", "..ppppp..", "...ppp...");
        icon("camera", ".........", "..sss....", "sssssssss", "sscccccss", "sccwwwccs", "sccwwwccs", "sscccccss",
            "sssssssss", ".........");
        icon("tools", "ss.....ss", "sss...sss", ".sss.sss.", "..sssss..", "...sss...", "..nn.nn..", ".nn...nn.",
            "nn.....nn", "n.......n");
        icon("gear", "....s....", ".s.sss.s.", "..sssss..", ".sss.sss.", "sss...sss", ".sss.sss.", "..sssss..",
            ".s.sss.s.", "....s....");
        icon("close", "pp.....pp", ".pp...pp.", "..pp.pp..", "...ppp...", "....p....", "...ppp...", "..pp.pp..",
            ".pp...pp.", "pp.....pp");
        icon("person", "...sss...", "..sssss..", "..sssss..", "...sss...", ".........", ".sssssss.", "sssssssss",
            "sssssssss", ".........");
        icon("people", ".sss.sss.", ".sss.sss.", "..s...s..", "sssssssss", "sssssssss", "sssssssss", ".........",
            ".........", ".........");
        icon("tracks", ".........", ".........", ".........", "..gg..gg.", ".g..g.g.g", "g....g...", ".........",
            ".........", ".........");
        icon("chunks", "bb.gg.yy.", "bb.gg.yy.", ".........", "gg.yy.bb.", "gg.yy.bb.", ".........", "yy.bb.gg.",
            "yy.bb.gg.", ".........");
        icon("terrain", ".........", ".........", "....w....", "...www...", "..sssss..", ".sssssss.", "ggggggggg",
            "ggggggggg", ".........");
        icon("skull", ".wwwwwww.", "wwwwwwwww", "wwkwwwkww", "wwkwwwkww", "wwwwkwwww", ".wwwwwww.", "..wkwkw..",
            "..wwwww..", ".........");
        icon("star", "....y....", "...yyy...", "yyyyyyyyy", ".yyyyyyy.", "..yyyyy..", "..yyyyy..", ".yyy.yyy.",
            ".yy...yy.", ".........");
        icon("bolt", "...oooo..", "..ooo....", ".ooo.....", "ooooooo..", "...ooo...", "..ooo....", ".ooo.....",
            ".oo......", "o........");
        icon("diamond", ".........", "....c....", "...ccc...", "..ccccc..", ".ccccccc.", "..ccccc..", "...ccc...",
            "....c....", ".........");
        icon("teleport", ".........", "..ppppp..", ".pp...ppp", "pp.....pp", "p.......p", "pp.....pp", ".pp...pp.",
            "..ppppp..", ".........");
        icon("play", "i........", "iii......", "iiiii....", "iiiiiii..", "iiiiiiiii", "iiiiiii..", "iiiii....",
            "iii......", "i........");
        icon("pause", ".........", ".iii.iii.", ".iii.iii.", ".iii.iii.", ".iii.iii.", ".iii.iii.", ".iii.iii.",
            ".iii.iii.", ".........");
        icon("fit", "ss.....ss", "s.......s", ".........", ".........", ".........", ".........", ".........",
            "s.......s", "ss.....ss");
        icon("list", ".........", "iiiiiiiii", ".........", ".........", "iiiiiiiii", ".........", ".........",
            "iiiiiiiii", ".........");
        icon("flag", "nrrrrr...", "nrrrrr...", "nrrrrr...", "nrrrr....", "n........", "n........", "n........",
            "n........", "n........");
        icon("spawn", ".........", "....w....", "....w....", "....w....", ".wwwwwww.", "....w....", "....w....",
            "....w....", ".........");
        icon("door", ".nnnnnnn.", ".nNNNNNn.", ".nNNNNNn.", ".nNNNNNn.", ".nNNNYNn.", ".nNNNNNn.", ".nNNNNNn.", ".nNNNNNn.", ".nnnnnnn.");
        icon("house", ".........", "....r....", "...rrr...", "..rrrrr..", ".rrrrrrr.", "..wwwww..", "..wnnnw..", "..wnnnw..", "..wwwww..");
        icon("portal", ".........", "..ppppp..", ".pPPPPp..".substring(0, 9), ".pPpppPp.", ".pPpppPp.", ".pPpppPp.", ".pPpppPp.", "..ppppp..", ".........");
        icon("pyramid", ".........", "....y....", "...yyy...", "...yYy...", "..yyyyy..", "..yYyYy..", ".yyyyyyy.", ".yYyYyYy.", "yyyyyyyyy");
        icon("pin", "..ooooo..", ".ooooooo.", ".oowwwoo.", ".oowwwoo.", ".ooooooo.", "..ooooo..", "...ooo...", "....o....", ".........");
        icon("dim_o", "ggggggggg", "gGgggGggg", "ggggggggg", "nnnnnnnnn", "nYnnnnYnn", "nnnnnnnnn", "nnnYnnnnn",
            "nnnnnnnYn", "nnnnnnnnn");
        icon("dim_n", "rRrrRrrRr", "RrrrrrRrr", "rrRrrrrrR", "rrrrRrrrr", "RrrrrrrRr", "rrRrrRrrr", "rrrrrrRrr",
            "rRrrrrrrR", "rrrRrrrrr");
        icon("dim_e", "yyyyyyyyy", "yYyyyyYyy", "yyyyyyyyy", "yyyYyyyyy", "yyyyyyYyy", "yYyyyyyyy", "yyyyyyyYy",
            "yyYyyyyyy", "yyyyyyyyy");

        EMOJI.put("🗺", "map"); EMOJI.put("📊", "stats"); EMOJI.put("🏆", "trophy"); EMOJI.put("📜", "scroll");
        EMOJI.put("📈", "race"); EMOJI.put("😈", "chaos"); EMOJI.put("📷", "camera"); EMOJI.put("🛠", "tools");
        EMOJI.put("⚙", "gear"); EMOJI.put("✖", "close"); EMOJI.put("👤", "person"); EMOJI.put("👥", "people");
        EMOJI.put("〰", "tracks"); EMOJI.put("▦", "chunks"); EMOJI.put("☠", "skull"); EMOJI.put("★", "star");
        EMOJI.put("⚡", "bolt"); EMOJI.put("⟳", "teleport"); EMOJI.put("▶", "play"); EMOJI.put("⏸", "pause");
    }

    private static void icon(String key, String... rows) { ICONS.put(key, rows); }

    /** Maps an emoji (variation selectors ignored) to an icon key, or null if unknown. */
    static String keyFor(String emoji) {
        if (emoji == null) return null;
        return EMOJI.get(emoji.replace("️", "").replace("︎", ""));
    }

    /** Draws an icon by key; px = size of one icon pixel. */
    static void draw(GuiGraphicsExtractor g, String key, int x, int y, int px, int ink) {
        if (PullTabs.iconSized(g, key, x, y, SIZE * px)) return;
        var rows = ICONS.get(key);
        if (rows == null) return;
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            for (int c = 0; c < row.length(); c++) {
                char ch = row.charAt(c);
                if (ch == '.') continue;
                int color = ch == 'i' ? ink : COLORS.getOrDefault(ch, 0xFFFFFFFF);
                g.fill(x + c * px, y + r * px, x + (c + 1) * px, y + (r + 1) * px, color);
            }
        }
    }

    /** Draws a panel icon given as emoji; unknown emoji fall back to plain text. */
    static void drawEmoji(GuiGraphicsExtractor g, Font font, String emoji, int x, int y, int px, int ink) {
        String key = keyFor(emoji);
        if (key != null) draw(g, key, x, y, px, ink);
        else g.text(font, emoji, x, y, ink, false);
    }
}
