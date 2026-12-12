package dev.minihub.questshud;

import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questwire.EngineWire;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * The on-screen card of our own engine (the Bingo mod draws its own): 5 x 5 cells of the player's team, 122 x 132 at 100 %
 * like the Bingo card, while the match is live or counting down. Plus the big countdown number. Position, size and on-off are
 * {@link JournalOptions#cardHud()}, edited on the "Экран" page.
 */
final class EngineCardHud {
    private EngineCardHud() {}

    private static final int W = BingoBridge.CARD_W, H = BingoBridge.CARD_H;
    private static final int BG = 0xD912102A, BORDER = 0xFF000000, HIGHLIGHT = 0x14FFFFFF, CELL_BG = 0xFF1C1940, CELL_LINE = 0xFF45408A;
    private static final int INK = 0xFFF4F1FF, MUTED = 0xFFA9A4D6, COUNT = 0xFFFFE08A;
    private static final int PAD = 6, GRID_X = 7, HEAD_Y = 4, GRID_Y = 16, PITCH = 22;

    static void register(JournalOptions options) {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("minihub_quests_hud", "engine_card"),
            (graphics, time) -> draw(graphics, Minecraft.getInstance(), options));
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("minihub_quests_hud", "engine_countdown"),
            (graphics, time) -> countdown(graphics, Minecraft.getInstance()));
    }

    /** The placement editor edits this card: the own engine runs, or the Bingo mod (which draws its own card) is not installed. */
    static boolean own() { return BingoBridge.engine() || !BingoBridge.modLoaded(); }

    /** The card is on screen now: engine live or counting down, switched on. */
    static boolean shown(JournalOptions options) {
        return (options.cardHud().enabled() || QuestHud.peeking()) && (EngineClient.phase(EngineWire.PHASE_LIVE) || EngineClient.phase(EngineWire.PHASE_COUNTDOWN));
    }

    /** {left, top, on-screen width, on-screen height, scale} of the card (same maths as the other HUD panels). */
    static float[] rect(Minecraft client, JournalOptions options) {
        var panel = options.cardHud();
        int sw = client.getWindow().getGuiScaledWidth(), sh = client.getWindow().getGuiScaledHeight();
        int edge = MatchEventHud.edgeMargin(), top = MatchEventHud.topMargin();
        float scale = Math.min(panel.scale() > 0 ? panel.scale() : 1f, (sw - 2 * edge) / (float) W);
        scale = Math.max(0.1f, Math.min(scale, (sh - top - edge) / (float) H));
        float w = W * scale, h = H * scale;
        var pos = panel.position() == null ? new JournalOptions.HudPosition(0, 0) : panel.position();
        return new float[] {pos.left(sw, w, edge), pos.top(sh, h, top, edge), w, h, scale};
    }

    private static void draw(GuiGraphicsExtractor g, Minecraft client, JournalOptions options) {
        if (!shown(options) || client.level == null || client.player == null) return;
        var snap = EngineClient.snapshot();
        var state = EngineClient.state();
        if (snap == null || state == null) return;
        if (!inMatchWorld(client) || state.myTeam().isEmpty()) return;
        Team team = snap.team(state.myTeam());
        if (team == null || team.tiles().size() < team.size() * team.size()) return;
        float[] o = rect(client, options);
        if (QuestHud.peeking() && client.gui.screen() == null) {
            int sw = client.getWindow().getGuiScaledWidth(), sh = client.getWindow().getGuiScaledHeight();
            float scale = Math.min(2.4f, Math.min(sw * .85f / W, sh * .78f / H));
            g.fill(0, 0, sw, sh, 0x66000000);
            o = new float[] {(sw - W * scale) / 2, (sh - H * scale) / 2, W * scale, H * scale, scale};
        }
        drawCard(g, client, snap, state, team, o);
    }

    static boolean preview(GuiGraphicsExtractor g, Minecraft client, float[] box) {
        var snap = EngineClient.snapshot();
        var state = EngineClient.state();
        if (snap == null || state == null) return false;
        Team team = snap.team(state.myTeam());
        if (team == null || team.tiles().size() < team.size() * team.size()) return false;
        drawCard(g, client, snap, state, team, new float[] {box[0], box[1], box[2], box[3], box[2] / W});
        return true;
    }

    private static void drawCard(GuiGraphicsExtractor g, Minecraft client, BingoData.Snapshot snap, EngineWire.State state, Team team, float[] o) {
        var font = client.font;
        g.pose().pushMatrix();
        g.pose().translate(o[0], o[1]).scale(o[4]);
        g.fill(0, 0, W, H, BG);
        BingoDraw.border(g, 0, 0, W, H, 1, BORDER);
        g.fill(1, 1, W - 1, 2, HIGHLIGHT);
        g.fill(1, 2, 2, H - 1, HIGHLIGHT);
        String score = team.items() + (team.lines() > 0 ? " · " + team.lines() + " лин." : "");
        g.text(font, score, W - PAD - font.width(score), HEAD_Y, MUTED, false);
        g.text(font, BingoDraw.fit(font, team.plainName(), W - 2 * PAD - font.width(score) - 6), PAD, HEAD_Y, BingoDraw.opaque(team.color()), false);
        int n = team.size();
        for (int row = 0; row < n; row++) {
            for (int col = 0; col < n; col++) {
                var tile = team.tile(col, row);
                if (tile == null) continue;
                int cx = GRID_X + col * PITCH, cy = GRID_Y + row * PITCH, size = PITCH - 2;
                g.fill(cx, cy, cx + size, cy + size, CELL_BG);
                BingoDraw.border(g, cx, cy, size, size, 1, CELL_LINE);
                boolean own = team.has(tile);
                int ring = 0;
                if (own) {
                    // captured: strong team-colour fill, solid 2 px border, check mark in the corner
                    g.fill(cx + 1, cy + 1, cx + size - 1, cy + size - 1, BingoDraw.withAlpha(team.color(), BingoDraw.OWN_ALPHA));
                    BingoDraw.border(g, cx, cy, size, size, 2, BingoDraw.opaque(team.color()));
                    ring = 2;
                }
                for (String key : tile.captured()) {
                    if (key.equals(team.key())) continue;
                    Team other = snap.team(key);
                    BingoDraw.border(g, cx + ring, cy + ring, size - ring * 2, size - ring * 2, 2, BingoDraw.opaque(other == null ? 0x909090 : other.color()));
                    ring += 2;
                }
                BingoDraw.icon(g, tile, cx + 2, cy + 2, BingoDraw.iconSize(PITCH));
                if (tile.locked()) g.fill(cx + 1, cy + 1, cx + size - 1, cy + size - 1, 0x8C808080);
                if (own) BingoDraw.check(g, cx + size - 10, cy + 3);
                int index = row * n + col;
                if (index < state.cells().size()) {
                    var cell = state.cells().get(index);
                    if (cell.kind() != EngineWire.KIND_TASK && cell.count() > 1) {
                        String count = String.valueOf(cell.count());
                        g.pose().pushMatrix();
                        g.pose().translate(cx + size - 1 - font.width(count) * 0.75f, cy + size - 7).scale(0.75f);
                        g.text(font, count, 0, 0, INK, true);
                        g.pose().popMatrix();
                    }
                }
            }
        }
        g.pose().popMatrix();
    }

    /** Not the hub dimension (MiniHub hides the card there, other modes run there). */
    static boolean inMatchWorld(Minecraft client) {
        return client.level != null && !client.level.dimension().identifier().toString().equals("minihub:hub");
    }

    /** The match start: one big centred number while the countdown runs, nothing else. */
    private static void countdown(GuiGraphicsExtractor g, Minecraft client) {
        var state = EngineClient.state();
        if (state == null || state.phase() != EngineWire.PHASE_COUNTDOWN || state.countdownSec() <= 0 || client.level == null) return;
        if (state.myTeam().isEmpty() || !inMatchWorld(client)) return; // only for players on a team, never in the hub
        String text = String.valueOf(state.countdownSec());
        float scale = 7f;
        g.pose().pushMatrix();
        g.pose().translate(client.getWindow().getGuiScaledWidth() / 2f, client.getWindow().getGuiScaledHeight() * 0.36f).scale(scale);
        g.text(client.font, text, -client.font.width(text) / 2, -4, COUNT, true);
        g.pose().popMatrix();
    }
}
