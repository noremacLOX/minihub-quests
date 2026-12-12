package dev.minihub.questshud;

import dev.minihub.questwire.EngineWire;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * "Моменты": short popups at the top centre when something happens on the card of our own engine (a cell captured by the player's
 * team, by a rival, "one cell to a line") and a big "БИНГО!" stamp in the middle of the screen when a team completes a line.
 * They come from comparing two consecutive {@link EngineWire.State}s of the same live match (see {@link EngineClient}); the first State
 * of a connection is only the baseline, so nothing old is replayed. Hidden while a screen is open and in the hub.
 */
final class MomentsHud {
    private MomentsHud() {}

    private static final int LIFE_MS = 2400, BANNER_MS = 2600, STAMP_MS = 2600, IN_MS = 220, OUT_MS = 260;
    private static final int MAX_SHOWN = 3, MAX_PENDING = 6, STALE_MS = 8000;
    private static final int W = 200, H = 28, GAP = 5, BASE_TOP = 20;
    private static final int NIGHT = 0xF012102A, LINE = 0xFF45408A, INK = 0xFFF4F1FF, MUTED = 0xFFA9A4D6, GOLD = 0xFFFFC93C;
    private static final int BANNER_INK = 0xFF201500, BANNER_SUB = 0xFF4A3200;

    private static final class Popup {
        final ItemStack icon;
        final String lead, title, sub;
        final int color, lifeMs;
        final boolean banner;
        final long born = System.currentTimeMillis();
        long ageMs;

        Popup(ItemStack icon, String lead, String title, String sub, int color, boolean banner) {
            this.icon = icon;
            this.lead = lead;
            this.title = title;
            this.sub = sub;
            this.color = color;
            this.banner = banner;
            this.lifeMs = banner ? BANNER_MS : LIFE_MS;
        }
    }

    private static JournalOptions options;
    private static final List<Popup> SHOWN = new ArrayList<>(), PENDING = new ArrayList<>();
    private static String stampLead = "", stampText = "";
    private static int stampColor;
    private static long stampAge = -1, stampBorn, last;
    private static ItemStack book;

    static void register(JournalOptions opts) {
        options = opts;
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("minihub_quests_hud", "moments"),
            (graphics, time) -> draw(graphics, Minecraft.getInstance()));
    }

    static void clear() {
        SHOWN.clear();
        PENDING.clear();
        stampAge = -1;
        NightCelebration.clear();
    }

    // ---- State diff ----

    /** A new State arrived; prev is the one before it (null = the first State of this connection: only a baseline). */
    static void accept(EngineWire.State prev, EngineWire.State next) {
        if (prev == null || next == null || options == null) return;
        if (!prev.matchId().equals(next.matchId()) || prev.phase() != EngineWire.PHASE_LIVE) return;
        if (next.phase() != EngineWire.PHASE_LIVE && next.phase() != EngineWire.PHASE_OVER) return;
        if (prev.cells().isEmpty() || prev.cells().size() != next.cells().size()) return;
        String mine = next.myTeam();
        boolean captured = false;
        for (int i = 0; i < next.cells().size(); i++) {
            var before = prev.cells().get(i);
            var after = next.cells().get(i);
            if (!before.id().equals(after.id()) && !before.id().startsWith("night_hidden_")) return; // a different card: nothing to compare
            for (String key : after.captured()) {
                if (before.captured().contains(key)) continue;
                var team = team(next, key);
                if (team == null) continue;
                if (key.equals(mine)) {
                    captured = true;
                    if (options.momentCapture()) push(new Popup(icon(after), "", "Клетка закрыта", cellName(after), color(team), false));
                } else if (options.momentRival()) {
                    push(new Popup(icon(after), team.name(), " закрыли клетку", cellName(after) + " · у них уже " + owned(next, key),
                        color(team), false));
                }
            }
        }
        if (options.theme().night()) {
            if (captured) NightCelebration.play(options.cellSound());
            if (next.phase() == EngineWire.PHASE_OVER) NightCelebration.finish(next);
        }
        // a line completed: the stamp (own team first, else the first team that got one)
        EngineWire.Team scorer = null;
        for (var team : next.teams()) {
            if (lines(next, team.key()) <= lines(prev, team.key())) continue;
            if (scorer == null || team.key().equals(mine)) scorer = team;
        }
        if (scorer != null) {
            stampLead = scorer.name();
            stampText = " собрали линию";
            stampColor = color(scorer);
            stampAge = 0;
            stampBorn = System.currentTimeMillis();
        }
        boolean completedMine = scorer != null && scorer.key().equals(mine);
        if (options.momentNear() && !mine.isEmpty() && !completedMine && near(next, mine) && !near(prev, mine)) {
            push(new Popup(null, "", "ОДНА КЛЕТКА ДО ЛИНИИ", "открой карточку и посмотри какая", GOLD, true));
        }
    }

    private static void push(Popup popup) {
        PENDING.add(popup);
        while (PENDING.size() > MAX_PENDING) PENDING.removeFirst();
    }

    private static EngineWire.Team team(EngineWire.State s, String key) {
        for (var team : s.teams()) if (team.key().equals(key)) return team;
        return null;
    }

    private static int color(EngineWire.Team team) { return 0xFF000000 | team.rgb() & 0xFFFFFF; }

    private static ItemStack icon(EngineWire.Cell cell) {
        ItemStack stack = EngineSnapshot.stack(cell.itemId());
        if (stack != null) return stack;
        for (String id : cell.items()) {
            stack = EngineSnapshot.stack(id);
            if (stack != null) return stack;
        }
        if (book == null) book = new ItemStack(Items.BOOK);
        return book;
    }

    private static String cellName(EngineWire.Cell cell) {
        return cell.name().isEmpty() ? icon(cell).getHoverName().getString() : cell.name();
    }

    private static int owned(EngineWire.State s, String key) {
        int n = 0;
        for (var cell : s.cells()) if (cell.captured().contains(key)) n++;
        return n;
    }

    private static int side(EngineWire.State s) { return Math.max(1, (int) Math.round(Math.sqrt(s.cells().size()))); }

    /** Completed rows, columns and diagonals of a team. */
    private static int lines(EngineWire.State s, String key) {
        int n = side(s), lines = 0;
        if (n * n != s.cells().size()) return 0;
        boolean d1 = true, d2 = true;
        for (int i = 0; i < n; i++) {
            boolean row = true, col = true;
            for (int j = 0; j < n; j++) {
                row &= s.cells().get(i * n + j).captured().contains(key);
                col &= s.cells().get(j * n + i).captured().contains(key);
            }
            if (row) lines++;
            if (col) lines++;
            d1 &= s.cells().get(i * n + i).captured().contains(key);
            d2 &= s.cells().get(i * n + (n - 1 - i)).captured().contains(key);
        }
        return lines + (d1 ? 1 : 0) + (d2 ? 1 : 0);
    }

    /** Some line has all cells but one, and the last one can still be taken by this team (not locked by another). */
    private static boolean near(EngineWire.State s, String key) {
        int n = side(s);
        if (n * n != s.cells().size()) return false;
        for (int i = 0; i < n; i++) {
            if (almost(s, key, n, i, 0, 0, 1) || almost(s, key, n, 0, i, 1, 0)) return true;
        }
        return almost(s, key, n, 0, 0, 1, 1) || almost(s, key, n, 0, n - 1, 1, -1);
    }

    /** One line: start (row, col) and the step per cell. */
    private static boolean almost(EngineWire.State s, String key, int n, int row, int col, int dr, int dc) {
        int have = 0;
        boolean freeMissing = false;
        for (int k = 0; k < n; k++) {
            var cell = s.cells().get((row + dr * k) * n + col + dc * k);
            if (cell.captured().contains(key)) have++;
            else freeMissing = cell.lockedBy().isEmpty() || cell.lockedBy().equals(key);
        }
        return have == n - 1 && freeMissing;
    }

    // ---- drawing ----

    private static int fade(int argb, float alpha) {
        return Math.round((argb >>> 24) * Math.clamp(alpha, 0f, 1f)) << 24 | argb & 0xFFFFFF;
    }

    private static void draw(GuiGraphicsExtractor g, Minecraft client) {
        long now = System.nanoTime();
        long dt = last == 0 ? 0 : Math.min(100, (now - last) / 1_000_000);
        last = now;
        // anything older than STALE_MS is dropped even while hidden (journal open, hub), so it never replays later
        long wall = System.currentTimeMillis();
        if (stampAge >= 0 && wall - stampBorn > STALE_MS) stampAge = -1;
        PENDING.removeIf(p -> wall - p.born > STALE_MS);
        if (options == null || client.level == null || client.player == null || client.gui.screen() != null) return;
        if (!BingoBridge.engine() || !EngineCardHud.inMatchWorld(client)) return;
        if (options.theme().night() && NightCelebration.draw(g, client, options.winFx())) {
            stampAge = -1;
            return;
        }
        if (SHOWN.isEmpty() && PENDING.isEmpty() && stampAge < 0) return;
        // time only runs while the popups are visible
        for (var it = SHOWN.iterator(); it.hasNext(); ) {
            var p = it.next();
            p.ageMs += dt;
            if (p.ageMs >= p.lifeMs) it.remove();
        }
        while (SHOWN.size() < MAX_SHOWN && !PENDING.isEmpty()) SHOWN.add(PENDING.removeFirst());
        if (stampAge >= 0) {
            stampAge += dt;
            if (stampAge >= STAMP_MS) stampAge = -1;
        }
        Font font = client.font;
        int sw = client.getWindow().getGuiScaledWidth(), sh = client.getWindow().getGuiScaledHeight();
        int y = top(client, sw);
        for (var p : SHOWN) {
            float in = Math.min(1f, p.ageMs / (float) IN_MS), out = Math.min(1f, (p.lifeMs - p.ageMs) / (float) OUT_MS);
            float alpha = Math.min(in, out);
            float ease = 1 - (1 - in) * (1 - in);
            popup(g, font, p, (sw - W) / 2, y + Math.round((1 - ease) * -10), alpha);
            y += H + GAP;
        }
        if (stampAge >= 0) stamp(g, font, sw, sh);
    }

    /** First y under the HUD panels that sit in the top centre (time bar, event plate, ...). */
    private static int top(Minecraft client, int sw) {
        int x0 = (sw - W) / 2 - 4, x1 = (sw + W) / 2 + 4, top = BASE_TOP;
        List<float[]> boxes = new ArrayList<>();
        if (options.timeHud().enabled()) boxes.add(MatchPanelsHud.rect(client, options, MatchPanelsHud.Kind.TIME));
        if (options.scoreHud().enabled()) boxes.add(MatchPanelsHud.rect(client, options, MatchPanelsHud.Kind.SCORE));
        if (options.infoHud().enabled()) boxes.add(MatchPanelsHud.rect(client, options, MatchPanelsHud.Kind.INFO));
        if (MatchEventHud.plateShown(options)) {
            float[] size = MatchEventHud.previewSize(client, options);
            var pos = options.eventHudPosition();
            boxes.add(new float[] {pos.left(sw, size[0], MatchEventHud.edgeMargin()),
                pos.top(client.getWindow().getGuiScaledHeight(), size[1], MatchEventHud.topMargin(), MatchEventHud.edgeMargin()), size[0], size[1]});
        }
        if (EngineCardHud.shown(options)) boxes.add(EngineCardHud.rect(client, options));
        for (float[] r : boxes) {
            if (r[0] + r[2] <= x0 || r[0] >= x1 || r[1] > 140) continue;
            top = Math.max(top, Math.round(r[1] + r[3]) + 4);
        }
        return top;
    }

    private static void popup(GuiGraphicsExtractor g, Font font, Popup p, int x, int y, float alpha) {
        if (alpha <= 0.02f) return;
        g.fill(x + 2, y + 2, x + W + 2, y + H + 2, fade(0x88000000, alpha));
        if (p.banner) {
            g.fill(x, y, x + W, y + H, fade(GOLD, alpha));
            BingoDraw.border(g, x, y, W, H, 1, fade(0xFF000000, alpha));
            g.fill(x + 1, y + 1, x + W - 1, y + 2, fade(0x66FFFFFF, alpha));
            g.text(font, p.title, x + (W - font.width(p.title)) / 2, y + 6, fade(BANNER_INK, alpha), false);
            g.text(font, p.sub, x + (W - font.width(p.sub)) / 2, y + 17, fade(BANNER_SUB, alpha), false);
            return;
        }
        g.fill(x, y, x + W, y + H, fade(NIGHT, alpha));
        BingoDraw.border(g, x, y, W, H, 1, fade(0xFF000000, alpha));
        g.fill(x + 1, y + 1, x + W - 1, y + 2, fade(0x14FFFFFF, alpha));
        g.fill(x + 1, y + 1, x + 4, y + H - 1, fade(p.color, alpha));
        int tx = x + 30, room = W - 30 - 6;
        if (p.icon != null) g.fakeItem(p.icon, x + 9, y + 6);
        String lead = BingoDraw.fit(font, p.lead, room);
        g.text(font, lead, tx, y + 5, fade(p.color, alpha), false);
        g.text(font, BingoDraw.fit(font, p.title, room - font.width(lead)), tx + font.width(lead), y + 5, fade(INK, alpha), false);
        g.text(font, BingoDraw.fit(font, p.sub, room), tx, y + 16, fade(MUTED, alpha), false);
    }

    /** "БИНГО!" in a rotated gold frame that drops in, then the line "<Team> собрали линию" under it. */
    private static void stamp(GuiGraphicsExtractor g, Font font, int sw, int sh) {
        float in = Math.min(1f, stampAge / 350f), out = Math.min(1f, (STAMP_MS - stampAge) / 300f);
        float alpha = Math.min(Math.min(1f, stampAge / 160f), out);
        float scale = 1f + 1.6f * (1 - in) * (1 - in);
        String text = "БИНГО!";
        int tw = font.width(text) * 4, th = 8 * 4;
        int bw = tw + 28, bh = th + 16, cy = Math.round(sh * 0.36f);
        g.pose().pushMatrix();
        g.pose().translate(sw / 2f, cy).rotate((float) Math.toRadians(-8)).scale(scale);
        g.fill(-bw / 2 + 4, -bh / 2 + 4, bw / 2 + 4, bh / 2 + 4, fade(0xFF000000, alpha));
        g.fill(-bw / 2, -bh / 2, bw / 2, bh / 2, fade(0xCC12102A, alpha));
        BingoDraw.border(g, -bw / 2, -bh / 2, bw, bh, 3, fade(GOLD, alpha));
        g.pose().pushMatrix();
        g.pose().translate(-tw / 2f, -th / 2f).scale(4f);
        g.text(font, text, 1, 1, fade(0xFF000000, alpha), false);
        g.text(font, text, 0, 0, fade(GOLD, alpha), false);
        g.pose().popMatrix();
        g.pose().popMatrix();
        String line = stampLead + stampText;
        int lw = font.width(line), ly = cy + Math.round(bh / 2f * scale) + 10;
        g.fill((sw - lw) / 2 - 6, ly - 4, (sw + lw) / 2 + 6, ly + 12, fade(0xB0000000, alpha));
        g.text(font, stampLead, (sw - lw) / 2, ly, fade(stampColor, alpha), false);
        g.text(font, stampText, (sw - lw) / 2 + font.width(stampLead), ly, fade(INK, alpha), false);
    }
}
