package dev.minihub.questshud;

import dev.minihub.questshud.BingoData.Phase;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * Small match panels drawn while a Bingo match is live: score per team, a slim time bar and a coordinates + time of day
 * line above the hotbar. Fixed style, not themed.
 */
final class MatchPanelsHud {
    enum Kind { SCORE, TIME, INFO }

    private static final int BG = 0xD912102A, BORDER = 0xFF000000, HIGHLIGHT = 0x14FFFFFF;
    private static final int INK = 0xFFF4F1FF, DIM = 0xFFCFCBF0, MUTED = 0xFFA9A4D6, ROSE = 0xFFFF5D73;
    private static final int BAR_FILL = 0xFF4CC2FF, BAR_FREE = 0xFF45408A, BAR_BACK = 0x88000000;
    private static final int PAD = 5, ROW = 10, MAX_ROWS = 8, MIN_SCORE_WIDTH = 110, MAX_NAME_WIDTH = 90;
    private static final int TIME_W = 150, TIME_H = 17, BAR_Y = 12, BAR_H = 5;
    private static final int INFO_PAD = 4, INFO_BOTTOM = 62;

    private record Row(int color, String name, String score, boolean mine) {}

    private record Box(int width, int height) {}

    private static final List<Row> SAMPLE = List.of(new Row(0xFF5D5D, "Красные", "7 · 1 лин.", true),
        new Row(0x4C9BFF, "Синие", "5", false), new Row(0x4ADE80, "Зелёные", "2", false));
    private static final long SAMPLE_REMAINING = 12 * 60 + 40, SAMPLE_INGAME = 17 * 60 + 20;
    private static final String SAMPLE_COORDS = "120 64 -340", SAMPLE_CLOCK = "14:20 день";

    static void register(JournalOptions options) {
        for (Kind kind : Kind.values()) {
            HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("minihub_quests_hud", "match_" + kind.name().toLowerCase(java.util.Locale.ROOT)),
                (graphics, time) -> draw(graphics, Minecraft.getInstance(), options, kind));
        }
    }

    static JournalOptions.HudPanel panel(JournalOptions options, Kind kind) {
        return switch (kind) {
            case SCORE -> options.scoreHud();
            case TIME -> options.timeHud();
            case INFO -> options.infoHud();
        };
    }

    /** Fractional HUD position of a box whose top-left corner is at (left, top) in GUI pixels. */
    static JournalOptions.HudPosition toPos(int screenW, int screenH, float left, float top, float w, float h) {
        int edge = MatchEventHud.edgeMargin();
        return JournalOptions.HudPosition.fromRect(screenW, screenH, left, top, w, h, edge, MatchEventHud.topMargin(), edge);
    }

    /**
     * The Стандарт positions: score at the right edge (vertically centred), time bar top centre, plate centred under it,
     * info automatic, map pointer centred above the info line. On-off states, sizes and the Bingo card stay as they are.
     */
    static void layoutStandard(Minecraft client, JournalOptions options, boolean force) {
        int sw = client.getWindow().getGuiScaledWidth(), sh = client.getWindow().getGuiScaledHeight();
        float[] plate = MatchEventHud.previewSize(client, options), time = previewSize(client, options, Kind.TIME);
        float[] info = previewSize(client, options, Kind.INFO);
        options.scoreHud().setPosition(new JournalOptions.HudPosition(1, 0.5));
        options.timeHud().setPosition(new JournalOptions.HudPosition(0.5, 0));
        // force = false (update of an older config): a plate or pointer the player has moved stays where it is
        if (force || options.eventHudPosition().equals(JournalOptions.HudPosition.TOP_RIGHT)) {
            options.setEventHudPosition(toPos(sw, sh, (sw - plate[0]) / 2f, MatchEventHud.topMargin() + time[1] + 2, plate[0], plate[1]));
        }
        options.infoHud().setPosition(null);
        if (force || MapSlotLink.atDefault()) MapSlotLink.placeAbove(Math.round(sh - INFO_BOTTOM - (options.infoHud().enabled() ? info[1] + 2 : 0)), sh);
    }

    /** Once per layout version (config from an older build, or none): the Стандарт positions. */
    static void firstLayout(Minecraft client, JournalOptions options) {
        if (!options.layoutPending()) return;
        layoutStandard(client, options, options.layoutForce());
        options.finishLayout();
    }

    private static void draw(GuiGraphicsExtractor g, Minecraft client, JournalOptions options, Kind kind) {
        if (client.level != null && client.player != null) firstLayout(client, options);
        var panel = panel(options, kind);
        if (!panel.enabled() || !BingoBridge.present()) return;
        if (client.level == null || client.player == null) return;
        Snapshot s = BingoBridge.snapshot();
        if (s == null || s.phase() != Phase.LIVE) return;
        if (BingoBridge.engine() && !EngineCardHud.inMatchWorld(client)) return; // own engine: nothing in the hub
        Font font = client.font;
        switch (kind) {
            case SCORE -> {
                List<Row> rows = rows(font, s);
                if (!rows.isEmpty()) drawScore(g, client, panel, rows);
            }
            case TIME -> {
                // no time limit: Bingo reports NONE (or nothing left to count down), then the match clock is shown
                boolean limit = s.remainingSec() != BingoBridge.NONE && s.remainingSec() > 0;
                drawTime(g, client, panel, limit, limit ? s.remainingSec() : s.ingameSec(), Math.max(0, s.ingameSec()));
            }
            case INFO -> {
                long ticks = Math.floorMod(client.level.getOverworldClockTime(), 24000L);
                drawInfo(g, client, panel, client.player.getBlockX() + " " + client.player.getBlockY() + " " + client.player.getBlockZ(),
                    clock(ticks));
            }
        }
    }

    /** Daytime ticks to "14:20 день" (0 ticks = 6:00; night from tick 13000 to 22999). */
    private static String clock(long ticks) {
        long hours = (ticks / 1000 + 6) % 24, minutes = ticks % 1000 * 60 / 1000;
        boolean night = ticks >= 13000 && ticks < 23000;
        return String.format("%02d:%02d %s", hours, minutes, night ? "ночь" : "день");
    }

    private static List<Row> rows(Font font, Snapshot s) {
        List<Team> sorted = new ArrayList<>(s.teams());
        sorted.sort(Comparator.<Team>comparingInt(Team::lines).reversed().thenComparing(Comparator.<Team>comparingInt(Team::items).reversed()));
        List<Row> rows = new ArrayList<>();
        for (Team t : sorted) {
            if (rows.size() >= MAX_ROWS) break;
            String score = t.items() + (t.lines() > 0 ? " · " + t.lines() + " лин." : "");
            rows.add(new Row(t.color(), BingoDraw.fit(font, t.plainName(), MAX_NAME_WIDTH), score, t.key().equals(s.myTeam())));
        }
        return rows;
    }

    // ---- placement editor ----

    /** Rows for the editor: the running match when there is one (so sizes are the real ones), else the sample. */
    private static List<Row> editorRows(Font font) {
        Snapshot s = BingoBridge.present() ? BingoBridge.snapshot() : null;
        if (s == null || s.phase() != Phase.LIVE) return SAMPLE;
        List<Row> rows = rows(font, s);
        return rows.isEmpty() ? SAMPLE : rows;
    }

    private static Box editorBox(Minecraft client, Kind kind) {
        return switch (kind) {
            case SCORE -> scoreBox(client.font, editorRows(client.font));
            case TIME -> new Box(TIME_W, TIME_H);
            case INFO -> infoBox(client.font, coordinates(client), clockText(client));
        };
    }

    /** {left, top, width, height} of a panel on screen as the editor shows it (same maths as the real HUD). */
    static float[] rect(Minecraft client, JournalOptions options, Kind kind) {
        return origin(client, editorBox(client, kind), panel(options, kind));
    }

    static float[] previewSize(Minecraft client, JournalOptions options, Kind kind) {
        float[] r = rect(client, options, kind);
        return new float[] {r[2], r[3]};
    }

    static void preview(GuiGraphicsExtractor g, Minecraft client, JournalOptions options, Kind kind) {
        var panel = panel(options, kind);
        switch (kind) {
            case SCORE -> drawScore(g, client, panel, editorRows(client.font));
            case TIME -> {
                Snapshot s = BingoBridge.present() ? BingoBridge.snapshot() : null;
                if (s == null || s.phase() != Phase.LIVE) drawTime(g, client, panel, true, SAMPLE_REMAINING, SAMPLE_INGAME);
                else {
                    boolean limit = s.remainingSec() != BingoBridge.NONE && s.remainingSec() > 0;
                    drawTime(g, client, panel, limit, limit ? s.remainingSec() : s.ingameSec(), Math.max(0, s.ingameSec()));
                }
            }
            case INFO -> drawInfo(g, client, panel, coordinates(client), clockText(client));
        }
    }

    private static String coordinates(Minecraft client) {
        var p = client.player;
        return p == null ? SAMPLE_COORDS : p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ();
    }

    private static String clockText(Minecraft client) {
        return client.level == null ? SAMPLE_CLOCK : clock(Math.floorMod(client.level.getOverworldClockTime(), 24000L));
    }

    // ---- placement ----

    private static float scale(Minecraft client, Box box, JournalOptions.HudPanel panel) {
        int screenWidth = client.getWindow().getGuiScaledWidth();
        int screenHeight = client.getWindow().getGuiScaledHeight();
        int edge = MatchEventHud.edgeMargin(), top = MatchEventHud.topMargin();
        float scale = Math.min(panel.scale() > 0 ? panel.scale() : 1f, (screenWidth - 2 * edge) / (float) box.width());
        return Math.max(0.1f, Math.min(scale, (screenHeight - top - edge) / (float) box.height()));
    }

    /** {left, top, on-screen width, on-screen height, scale}; position null = centred, bottom edge 62 px above the screen bottom. */
    private static float[] origin(Minecraft client, Box box, JournalOptions.HudPanel panel) {
        int screenWidth = client.getWindow().getGuiScaledWidth();
        int screenHeight = client.getWindow().getGuiScaledHeight();
        float scale = scale(client, box, panel), w = box.width() * scale, h = box.height() * scale;
        var pos = panel.position();
        if (pos == null) return new float[] {(screenWidth - w) / 2f, screenHeight - INFO_BOTTOM - h, w, h, scale};
        return new float[] {pos.left(screenWidth, w, MatchEventHud.edgeMargin()),
            pos.top(screenHeight, h, MatchEventHud.topMargin(), MatchEventHud.edgeMargin()), w, h, scale};
    }

    private static void begin(GuiGraphicsExtractor g, Minecraft client, Box box, JournalOptions.HudPanel panel) {
        float[] o = origin(client, box, panel);
        g.pose().pushMatrix();
        g.pose().translate(o[0], o[1]).scale(o[4]);
    }

    // ---- drawing ----

    private static void frame(GuiGraphicsExtractor g, Box box) {
        g.fill(0, 0, box.width(), box.height(), BG);
        BingoDraw.border(g, 0, 0, box.width(), box.height(), 1, BORDER);
        g.fill(1, 1, box.width() - 1, 2, HIGHLIGHT);
        g.fill(1, 2, 2, box.height() - 1, HIGHLIGHT);
    }

    private static Box scoreBox(Font font, List<Row> rows) {
        int width = MIN_SCORE_WIDTH;
        for (Row r : rows) width = Math.max(width, 2 * PAD + 6 + 4 + font.width(r.name()) + 8 + font.width(r.score()));
        return new Box(width, 16 + rows.size() * ROW + 3);
    }

    private static void drawScore(GuiGraphicsExtractor g, Minecraft client, JournalOptions.HudPanel panel, List<Row> rows) {
        Font font = client.font;
        Box box = scoreBox(font, rows);
        begin(g, client, box, panel);
        frame(g, box);
        var align = panel.align();
        g.text(font, "СЧЁТ", align.x(PAD, box.width() - PAD, font.width("СЧЁТ")), PAD, MUTED, false);
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            int y = 16 + i * ROW;
            int ink = r.mine() ? INK : DIM;
            int nameW = font.width(r.name()), scoreW = font.width(r.score());
            int swatch, nameX, scoreX;
            switch (align) {
                case CENTER -> {
                    swatch = align.x(PAD, box.width() - PAD, 10 + nameW + 8 + scoreW);
                    nameX = swatch + 10;
                    scoreX = nameX + nameW + 8;
                }
                case RIGHT -> {
                    swatch = box.width() - PAD - 6;
                    nameX = swatch - 4 - nameW;
                    scoreX = PAD;
                }
                default -> {
                    swatch = PAD;
                    nameX = PAD + 10;
                    scoreX = box.width() - PAD - scoreW;
                }
            }
            g.fill(swatch, y + 1, swatch + 6, y + 7, 0xFF000000 | r.color());
            g.text(font, r.name(), nameX, y, ink, false);
            g.text(font, r.score(), scoreX, y, ink, false);
        }
        g.pose().popMatrix();
    }

    /** Slim bar without a box: one centred line with a shadow, then a 150 x 5 bar (remaining share of the match). */
    private static void drawTime(GuiGraphicsExtractor g, Minecraft client, JournalOptions.HudPanel panel, boolean limit,
            long seconds, long ingame) {
        Font font = client.font;
        Box box = new Box(TIME_W, TIME_H);
        begin(g, client, box, panel);
        String text = (limit ? "Осталось " : "Идёт матч ") + BingoDraw.time(seconds);
        g.text(font, text, panel.align().x(0, TIME_W, font.width(text)), 0, INK, true);
        BingoDraw.border(g, 0, BAR_Y, TIME_W, BAR_H, 1, BORDER);
        g.fill(1, BAR_Y + 1, TIME_W - 1, BAR_Y + BAR_H - 1, BAR_BACK);
        int inner = TIME_W - 2;
        if (limit) {
            double share = Math.clamp((double) seconds / Math.max(1, ingame + seconds), 0, 1);
            g.fill(1, BAR_Y + 1, 1 + (int) Math.round(inner * share), BAR_Y + BAR_H - 1, seconds <= 60 ? ROSE : BAR_FILL);
        } else {
            g.fill(1, BAR_Y + 1, TIME_W - 1, BAR_Y + BAR_H - 1, BAR_FREE);
        }
        g.pose().popMatrix();
    }

    /** The width never drops below the sample line, so the frame does not twitch while the numbers change. */
    private static Box infoBox(Font font, String coords, String clock) {
        int sample = font.width(SAMPLE_COORDS + " · " + SAMPLE_CLOCK), text = font.width(coords + " · " + clock);
        return new Box(Math.max(sample, text) + 2 * INFO_PAD, 8 + 2 * INFO_PAD);
    }

    private static void drawInfo(GuiGraphicsExtractor g, Minecraft client, JournalOptions.HudPanel panel, String coords, String clock) {
        Font font = client.font;
        Box box = infoBox(font, coords, clock);
        begin(g, client, box, panel);
        frame(g, box);
        int x = panel.align().x(INFO_PAD, box.width() - INFO_PAD, font.width(coords + " · " + clock));
        g.text(font, coords, x, INFO_PAD, INK, false);
        x += font.width(coords);
        g.text(font, " · ", x, INFO_PAD, MUTED, false);
        g.text(font, clock, x + font.width(" · "), INFO_PAD, INK, false);
        g.pose().popMatrix();
    }

    private MatchPanelsHud() {}
}
