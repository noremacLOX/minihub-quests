package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiData.Event;
import dev.minihub.questwire.ItogiData.Player;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.MapColor;

/**
 * Map tab of the results screen (ideas 1-5 and the map part of 17): tracks, visited chunks, replay, events, terrain.
 * Tracks, chunks and terrain are rasterised into one CPU pixel buffer (size of the map viewport) that is uploaded
 * to a DynamicTexture only when the view changes; heads, flags and event icons are drawn on top per frame.
 */
public final class MapPanel implements ItogiPanel {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("minihub_quests_hud", "itogi_map");
    private static final int LEGEND_W = 148;
    private static final int BAR_H = 20;
    private static final int BAR_LEFT = 4 * 24 + 24 + 8;
    /** Layer ids: tracks, chunks, both, heat map. */
    private static final int HEAT = 3;
    private static final int LAYERS = 4;
    private static final int BG = 0xFF181B21;
    private static final int GRID = 0xFF22262E;
    private static final int OVERLAY = 0xE0101318;
    /** Night theme (prototype palette): map background, chunk grid and translucent HUD box fill. */
    private static final int NIGHT_OVERLAY = 0xE0000000 | NightShell.NIGHT_BG & 0xFFFFFF;
    /** True while the window draws the night theme; read by the raster (BG, GRID) and the HUD colours. */
    private boolean night;

    private int bg() { return night ? NightShell.NIGHT_BG : BG; }
    private int grid() { return night ? NightShell.PANEL : GRID; }
    private int overlay() { return night ? NIGHT_OVERLAY : OVERLAY; }
    /** Pure white of the old look; palette ink in night. */
    private int white() { return night ? NightShell.INK : 0xFFFFFFFF; }
    /** Light grey HUD captions of the old look; palette ink in night. */
    private int capInk() { return night ? NightShell.INK : 0xFFD8DCE4; }
    /** Icon or text on a map button: dark on the gold selected button in night, white or ink otherwise. */
    private int onButton(boolean on, int off) { return night ? (on ? NightShell.ON_GOLD : NightShell.INK) : on ? 0xFFFFFFFF : off; }

    /** Translucent HUD box over the map; night adds the prototype's 2 px black ring around it. */
    private void hudBox(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        if (night) NightKit.ring(g, x0 - 2, y0 - 2, x1 - x0 + 4, y1 - y0 + 4, 2, NightShell.BLACK);
        g.fill(x0, y0, x1, y1, overlay());
    }
    private static final String[] KINDS = {"DEATH", "CELL", "TELEPORT", "QUEST", "SABOTAGE", "STRUCTURE", "DIMENSION", "JOIN", "LEAVE"};
    private static final int EVENT_KINDS = 5;
    private static final int STRUCTURE = 5;
    private static final int DIMENSION = 6;
    private static final int JOIN = 7;
    /** Highest zoom: 4 px per block, one chunk is 64 px. */
    private static final double MAX_SCALE = 4;
    private static final double MIN_SCALE = 0.05;
    private static final String[] KIND_NAMES = {"Смерти", "Клетки Бинго", "Телепорты", "Квесты MiniHub", "Переполох"};
    private static final String[] KIND_ICONS = {"skull", "diamond", "teleport", "star", "bolt", "pin", "portal", "door", "door"};
    private static final int[] SPEEDS = {1, 4, 16, 60};
    /** Blue to red ramp of the heat layer, 0..1 maps along these stops. */
    private static final int[] HEAT_STOPS = {0x2B4C9B, 0x2FA4D6, 0x3FBF6A, 0xF2D43A, 0xE8452C};

    /** Players to keep on the map when it opens next (set by the compare view); consumed on the next frame. */
    private static volatile java.util.Set<UUID> pendingFocus;

    /** Asks the map to show only these players' tracks the next time it is drawn. */
    static void focus(java.util.Collection<UUID> ids) { pendingFocus = ids == null || ids.isEmpty() ? null : new HashSet<>(ids); }
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM");

    // prepared match data
    private ItogiData.Match prepared;
    private final Map<UUID, Player> players = new HashMap<>();
    private final Map<String, ItogiData.Team> teams = new HashMap<>();
    private final Map<UUID, Integer> drawColor = new HashMap<>();
    private final Map<String, Map<Long, int[]>> terrain = new HashMap<>();
    private final Map<String, ItemStack> stacks = new HashMap<>();
    private final List<String> dims = new ArrayList<>();
    private String dim = "minecraft:overworld";
    private boolean hasTerrain;
    private boolean needFit = true;
    private boolean colorsDirty = true;
    private boolean lastTeamMode;
    private String lastTeam = "";
    private UUID selected;

    // view
    private double cx, cz, scale = 1;
    private double fitScale = 1;
    private double ms = 1;
    private int layer = 0; // 0 tracks, 1 chunks, 2 both
    private boolean showTerrain = true;
    private boolean showGrid = true;
    private boolean eventsOn;
    private boolean joinOn = true;
    private final Map<UUID, Integer> joinTime = new HashMap<>();
    private final Map<String, Integer> dimPlayers = new HashMap<>();
    private final List<String> dimOrder = new ArrayList<>();
    private final Map<String, Map<UUID, Long>> dimDist = new HashMap<>();
    private final Map<UUID, Integer> chunkCounts = new HashMap<>();
    private Map<UUID, Integer> deathCounts = new HashMap<>();
    private Map<UUID, int[]> dimSecs = new HashMap<>();
    private int totalChunks;
    private int cardX, cardY, cardCell, cardCols, cardRows;
    private boolean showStructures = true;
    private final Set<String> hiddenStructures = new HashSet<>();
    private final Map<String, Integer> structureCounts = new java.util.LinkedHashMap<>();
    private final Map<String, String> structureNames = new HashMap<>();
    private int page;
    private int legendScroll;
    private final boolean[] kindOn = {true, true, true, true, false};
    private final Set<UUID> hiddenPlayers = new HashSet<>();
    private final Set<String> hiddenTeams = new HashSet<>();

    // replay
    private boolean replay;
    private boolean playing;
    private double t;
    private int speed = 1;
    private long lastNano;
    private int pendingT = -1;
    private int lastRasterT = -1;
    private boolean visible;
    private int[] kinds = new int[0];
    private List<Player> flagList;
    private List<Player> sortedCache;
    private String sortedKey = "";

    // input
    private boolean dragging, moved, scrubbing;
    private double downX, downY;
    private int hoverEvent = -1;
    private int hoverHead = -1;

    // raster
    private DynamicTexture texture;
    private int texW, texH;
    private int[] buf = new int[0];
    private boolean dirty = true;

    // geometry of the last frame
    private int px, py, pw, ph, mx, my, mw, mh;
    private int[] evX = new int[0], evY = new int[0], evIdx = new int[0];
    private int evCount;
    private final int[] headX = new int[64], headY = new int[64];
    private final UUID[] headId = new UUID[64];
    private final int[] headWorldY = new int[64];
    private int headCount;

    @Override public String icon() { return "🗺️"; }
    @Override public String title() { return "Карта"; }

    /** Jumps the replay to second t and pauses (called from ItogiScreen.openMapAt). */
    public void jumpTo(int seconds) {
        pendingT = Math.max(0, seconds);
        dirty = true;
    }

    @Override
    public void reset(ItogiView view) {
        playing = false;
        lastNano = System.nanoTime();
        dirty = true;
    }

    /** Releases the GPU texture; called when the screen closes. */
    void dispose() {
        playing = false;
        if (texture != null && !headless) Minecraft.getInstance().getTextureManager().release(TEXTURE);
        texture = null;
        texW = 0; texH = 0;
        buf = new int[0];
        prepared = null;
    }

    // ---------------------------------------------------------------- preparation

    private void prepare(ItogiData.Match m) {
        prepared = m;
        players.clear(); teams.clear(); terrain.clear(); dims.clear(); drawColor.clear(); stacks.clear();
        hiddenPlayers.clear(); hiddenTeams.clear(); hiddenStructures.clear(); chunkCounts.clear(); dimPlayers.clear(); dimOrder.clear(); dimDist.clear(); joinTime.clear(); structureCounts.clear(); structureNames.clear();
        if (m.events() != null) for (var e : m.events()) {
            if ("JOIN".equals(e.kind()) && e.actor() != null && e.t() > 0) joinTime.merge(e.actor(), e.t(), Math::min);
            if (!"STRUCTURE".equals(e.kind())) continue;
            structureCounts.merge(e.item(), 1, Integer::sum);
            structureNames.putIfAbsent(e.item(), e.text() == null || e.text().isEmpty() ? e.item() : e.text());
        }
        kinds = new int[m.events() == null ? 0 : m.events().size()];
        for (int i = 0; i < kinds.length; i++) kinds[i] = eventKind(m.events().get(i));
        flagList = null; sortedCache = null;
        deathCounts = MatchInsights.deaths(m);
        dimSecs = MatchInsights.dimSeconds(m);
        totalChunks = m.chunks() == null ? 0 : m.chunks().size();
        for (var p : m.players()) players.put(p.id(), p);
        for (var team : m.teams()) teams.put(team.id(), team);
        var seen = new LinkedHashSet<String>();
        for (var track : m.tracks()) seen.add(track.dimension());
        if (m.terrain() != null) {
            for (var chunk : m.terrain()) {
                seen.add(chunk.dimension());
                int[] colors = decodeTerrain(chunk.colors());
                if (colors != null) {
                    terrain.computeIfAbsent(chunk.dimension(), k -> new HashMap<>()).put(key(chunk.cx(), chunk.cz()), colors);
                }
            }
        }
        if (m.chunks() != null) for (var c : m.chunks()) { seen.add(c.dimension()); chunkCounts.merge(c.player(), 1, Integer::sum); }
        dims.addAll(seen);
        var visitors = new HashMap<String, Set<UUID>>();
        for (var track : m.tracks()) visitors.computeIfAbsent(track.dimension(), k -> new HashSet<>()).add(track.player());
        for (var track : m.tracks()) {
            long len = 0;
            for (int i = 1; i < track.t().length; i++) len += Math.round(Math.hypot(track.x()[i] - track.x()[i - 1], track.z()[i] - track.z()[i - 1]) * 100);
            dimDist.computeIfAbsent(track.dimension(), k -> new HashMap<>()).merge(track.player(), len, Long::sum);
        }
        for (var d : dims) dimPlayers.put(d, visitors.getOrDefault(d, Set.of()).size());
        for (String d : new String[] {"minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"}) {
            if (dims.contains(d) && dimPlayers.getOrDefault(d, 0) > 0) dimOrder.add(d);
        }
        dim = dims.contains("minecraft:overworld") || dims.isEmpty() ? "minecraft:overworld" : dims.getFirst();
        hasTerrain = !terrain.isEmpty();
        showTerrain = false;
        replay = false; playing = false; t = m.durationSec(); lastRasterT = -1;
        page = 0; legendScroll = 0;
        needFit = true; colorsDirty = true; dirty = true;
    }

    private static long key(int cx, int cz) { return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL); }

    private static int[] decodeTerrain(String base64) {
        try {
            byte[] raw = Base64.getDecoder().decode(base64);
            int[] out = new int[256];
            for (int i = 0; i < 256 && i < raw.length; i++) {
                int argb = MapColor.getColorFromPackedId(raw[i] & 0xFF);
                if ((argb >>> 24) != 0) out[i] = argb | 0xFF000000;
            }
            return out;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void fit(ItogiData.Match m) {
        boolean overworld = dim.equals("minecraft:overworld");
        double k = dim.contains("nether") ? 0.125 : 1;
        double sxw = overworld || k != 1 ? m.spawnX() * k : 0, szw = overworld || k != 1 ? m.spawnZ() * k : 0;
        double minX = sxw, maxX = sxw, minZ = szw, maxZ = szw;
        boolean any = false;
        for (var track : m.tracks()) {
            if (!track.dimension().equals(dim)) continue;
            for (int i = 0; i < track.t().length; i++) {
                minX = Math.min(minX, track.x()[i]); maxX = Math.max(maxX, track.x()[i]);
                minZ = Math.min(minZ, track.z()[i]); maxZ = Math.max(maxZ, track.z()[i]);
                any = true;
            }
        }
        if (!any) { minX -= 64; maxX += 64; minZ -= 64; maxZ += 64; }
        cx = (minX + maxX) / 2;
        cz = (minZ + maxZ) / 2;
        double bw = Math.max(32, maxX - minX), bh = Math.max(32, maxZ - minZ);
        scale = Math.clamp(Math.min(mw / (bw * 1.12), mh / (bh * 1.12)), MIN_SCALE, MAX_SCALE);
        fitScale = scale;
        needFit = false;
        dirty = true;
    }

    // ---------------------------------------------------------------- colours and visibility

    private boolean shown(Player p, ItogiView view) {
        if (view.teamMode()) {
            String team = p.teamId() == null ? "" : p.teamId();
            if (!view.selectedTeam().isEmpty() && !view.selectedTeam().equals(team)) return false;
            return !hiddenTeams.contains(team);
        }
        return !hiddenPlayers.contains(p.id());
    }

    private int baseColor(Player p, ItogiView view) {
        if (view.teamMode()) {
            var team = teams.get(p.teamId());
            if (team != null) {
                var members = team.members();
                int i = Math.max(0, members.indexOf(p.id()));
                int k = Math.max(1, members.size());
                double f = k == 1 ? 1 : 0.62 + 0.62 * i / (k - 1);
                return shade(team.color(), f);
            }
        }
        return p.color() & 0xFFFFFF;
    }

    private static int shade(int rgb, double f) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        if (f > 1) {
            double u = f - 1;
            r += (int) ((255 - r) * u); g += (int) ((255 - g) * u); b += (int) ((255 - b) * u);
        } else {
            r *= f; g *= f; b *= f;
        }
        return Math.clamp(r, 0, 255) << 16 | Math.clamp(g, 0, 255) << 8 | Math.clamp(b, 0, 255);
    }

    private void refreshColors(ItogiView view) {
        drawColor.clear();
        for (var p : prepared.players()) if (shown(p, view)) drawColor.put(p.id(), 0xFF000000 | baseColor(p, view));
        colorsDirty = false;
        flagList = null;
        dirty = true;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        var m = view.match();
        if (m == null) return;
        if (m != prepared) prepare(m);
        var focusIds = pendingFocus;
        if (focusIds != null) {
            pendingFocus = null;
            hiddenPlayers.clear(); hiddenTeams.clear();
            for (var p : m.players()) if (!focusIds.contains(p.id())) hiddenPlayers.add(p.id());
            colorsDirty = true; legendScroll = 0; page = 0;
        }
        px = x; py = y; pw = w; ph = h;
        boolean nightNow = view.theme() != null && view.theme().night();
        if (nightNow != night) { night = nightNow; dirty = true; }
        int mapW = w - LEGEND_W - 4;
        int mapH = h - BAR_H - 4;
        if (mapW != mw || mapH != mh) { mw = mapW; mh = mapH; if (!needFit) dirty = true; }
        mx = x; my = y;
        visible = mw >= 40 && mh >= 40;
        if (!visible) { playing = false; return; }
        if (needFit) fit(m);
        if (pendingT >= 0) {
            replay = true; playing = false;
            t = Math.min(pendingT, m.durationSec());
            pendingT = -1; dirty = true;
        }
        if (view.teamMode() != lastTeamMode || !view.selectedTeam().equals(lastTeam)) {
            lastTeamMode = view.teamMode(); lastTeam = view.selectedTeam(); colorsDirty = true;
        }
        if (!java.util.Objects.equals(selected, view.selectedPlayer())) { selected = view.selectedPlayer(); dirty = true; }
        if (colorsDirty) refreshColors(view);

        long now = System.nanoTime();
        if (playing) {
            t += Math.min((now - lastNano) / 1e9, 0.25) * speed;
            if (t >= m.durationSec()) { t = m.durationSec(); playing = false; dirty = true; }
            int step = (int) t;
            if (step != lastRasterT) dirty = true;
        }
        lastNano = now;

        if (dirty) { render(m); dirty = false; lastRasterT = (int) t; }
        if (night) NightKit.ring(g, mx - 2, my - 2, mw + 4, mh + 4, 2, NightShell.BLACK);
        else g.fill(mx - 1, my - 1, mx + mw + 1, my + mh + 1, view.line());
        if (texture != null || headless) g.blit(TEXTURE, mx, my, mx + mw, my + mh, 0f, 1f, 0f, 1f);

        g.enableScissor(mx, my, mx + mw, my + mh);
        drawOverlay(g, view, m, mouseX, mouseY);
        g.disableScissor();
        drawMapHud(g, view, m, mouseX, mouseY);
        drawLegend(g, view, m, mouseX, mouseY);
        drawBar(g, view, m, mouseX, mouseY);
    }

    // --- raster ---

    /** Offline renderer for screenshots: no GPU texture, the raster buffer is read through {@link #frame()}. */
    static boolean headless;
    int[] frame() { return buf; }
    // hooks for the offline renderer
    void setLayer(int value) { layer = value; dirty = true; }
    void zoomTo(double wx, double wz, double sc) { cx = wx; cz = wz; scale = Math.min(sc, MAX_SCALE); dirty = true; }
    void setDim(String value) { dim = value; needFit = true; dirty = true; }
    void setPage(int value) { page = value; if (value == 1) eventsOn = true; }
    void setTerrain(boolean on) { showTerrain = on; dirty = true; }
    int[] firstHead() { return headCount > 0 ? new int[] {headX[0], headY[0]} : new int[] {0, 0}; }
    int[] firstEvent() { return evCount > 0 ? new int[] {evX[evCount / 2], evY[evCount / 2]} : new int[] {0, 0}; }

    private void ensureTexture() {
        if (headless) {
            if (buf.length != mw * mh) buf = new int[mw * mh];
            texW = mw; texH = mh;
            return;
        }
        if (texture != null && texW == mw && texH == mh) return;
        var manager = Minecraft.getInstance().getTextureManager();
        if (texture != null) manager.release(TEXTURE);
        texture = new DynamicTexture(() -> "itogi_map", mw, mh, false);
        manager.register(TEXTURE, texture);
        texW = mw; texH = mh;
        buf = new int[mw * mh];
    }

    private double sx(double wx) { return (wx - cx) * scale + mw / 2.0; }
    private double sz(double wz) { return (wz - cz) * scale + mh / 2.0; }

    private void render(ItogiData.Match m) {
        ensureTexture();
        java.util.Arrays.fill(buf, dim.contains("nether") ? 0xFF211417 : dim.contains("end") ? 0xFF1A1724 : bg());
        double limit = replay ? t : Double.MAX_VALUE;
        if (showTerrain && hasTerrain) drawTerrain();
        if (showGrid) drawGrid();
        if (layer == 1 || layer == 2) drawChunks(m, limit);
        if (layer == HEAT) drawHeat(m, limit);
        if (layer == 0 || layer == 2) drawTracks(m, limit);
        if (headless) return;
        var pixels = texture.getPixels();
        for (int yy = 0; yy < mh; yy++) {
            int row = yy * mw;
            for (int xx = 0; xx < mw; xx++) pixels.setPixel(xx, yy, buf[row + xx]);
        }
        texture.upload();
    }

    private void drawGrid() {
        double step = 16;
        while (step * scale < 10) step *= 4;
        double size = step * scale;
        double startX = sx(Math.floor((cx - mw / 2.0 / scale) / step) * step);
        double startZ = sz(Math.floor((cz - mh / 2.0 / scale) / step) * step);
        for (double gx = startX; gx < mw; gx += size) {
            int ix = (int) Math.floor(gx);
            if (ix >= 0) for (int yy = 0; yy < mh; yy++) blend(ix, yy, grid(), showTerrain && hasTerrain ? 90 : 255);
        }
        for (double gz = startZ; gz < mh; gz += size) {
            int iz = (int) Math.floor(gz);
            if (iz >= 0) for (int xx = 0; xx < mw; xx++) blend(xx, iz, grid(), showTerrain && hasTerrain ? 90 : 255);
        }
    }

    private void drawTerrain() {
        var chunks = terrain.get(dim);
        if (chunks == null) return;
        int minCx = (int) Math.floor((cx - mw / 2.0 / scale) / 16) - 1, maxCx = (int) Math.ceil((cx + mw / 2.0 / scale) / 16) + 1;
        int minCz = (int) Math.floor((cz - mh / 2.0 / scale) / 16) - 1, maxCz = (int) Math.ceil((cz + mh / 2.0 / scale) / 16) + 1;
        long area = (long) (maxCx - minCx + 1) * (maxCz - minCz + 1);
        if (area > chunks.size()) {
            for (var entry : chunks.entrySet()) {
                int ccx = (int) (entry.getKey() >> 32), ccz = (int) (long) entry.getKey();
                if (ccx < minCx || ccx > maxCx || ccz < minCz || ccz > maxCz) continue;
                paintTerrainChunk(ccx, ccz, entry.getValue());
            }
            return;
        }
        for (int ccz = minCz; ccz <= maxCz; ccz++) {
            for (int ccx = minCx; ccx <= maxCx; ccx++) {
                int[] colors = chunks.get(key(ccx, ccz));
                if (colors == null) continue;
                paintTerrainChunk(ccx, ccz, colors);
            }
        }
    }

    private void paintTerrainChunk(int ccx, int ccz, int[] colors) {
        {
            {
                int x0 = (int) Math.floor(sx(ccx * 16.0)), x1 = (int) Math.floor(sx(ccx * 16.0 + 16));
                int z0 = (int) Math.floor(sz(ccz * 16.0)), z1 = (int) Math.floor(sz(ccz * 16.0 + 16));
                for (int yy = Math.max(0, z0); yy < Math.min(mh, z1); yy++) {
                    int bz = Math.clamp((int) ((yy + 0.5 - sz(ccz * 16.0)) / scale), 0, 15);
                    for (int xx = Math.max(0, x0); xx < Math.min(mw, x1); xx++) {
                        int bx = Math.clamp((int) ((xx + 0.5 - sx(ccx * 16.0)) / scale), 0, 15);
                        int c = colors[bz * 16 + bx];
                        if (c != 0) buf[yy * mw + xx] = c;
                    }
                }
            }
        }
    }

    private void drawChunks(ItogiData.Match m, double limit) {
        if (m.chunks() == null) return;
        int alpha = showTerrain && hasTerrain ? 110 : 140;
        for (var c : m.chunks()) {
            if (!c.dimension().equals(dim) || c.t() > limit) continue;
            Integer color = drawColor.get(c.player());
            if (color == null) continue;
            int x0 = (int) Math.floor(sx(c.cx() * 16.0)), x1 = (int) Math.floor(sx(c.cx() * 16.0 + 16));
            int z0 = (int) Math.floor(sz(c.cz() * 16.0)), z1 = (int) Math.floor(sz(c.cz() * 16.0 + 16));
            if (x1 < 0 || z1 < 0 || x0 >= mw || z0 >= mh) continue;
            boolean edge = x1 - x0 >= 4 && z1 - z0 >= 4;
            if (x1 <= x0) x1 = x0 + 1;
            if (z1 <= z0) z1 = z0 + 1;
            for (int yy = Math.max(0, z0); yy < Math.min(mh, z1); yy++) {
                for (int xx = Math.max(0, x0); xx < Math.min(mw, x1); xx++) {
                    blend(xx, yy, color, alpha);
                    if (edge && (xx == x1 - 1 || yy == z1 - 1)) blend(xx, yy, 0xFF000000, 90);
                }
            }
        }
    }

    /** Seconds spent per chunk summed from the track samples (the selected player, else every shown player), blue to red. */
    private void drawHeat(ItogiData.Match m, double limit) {
        var cells = new HashMap<Long, float[]>();
        float max = 0;
        for (var track : m.tracks()) {
            if (!track.dimension().equals(dim) || !drawColor.containsKey(track.player())) continue;
            if (selected != null && !selected.equals(track.player())) continue;
            int n = track.t().length;
            for (int i = 0; i < n; i++) {
                if (track.t()[i] > limit) break;
                float dt = i < n - 1 ? Math.min(track.t()[i + 1] - track.t()[i], 6) : 2;
                var cell = cells.computeIfAbsent(key(Math.floorDiv(track.x()[i], 16), Math.floorDiv(track.z()[i], 16)), k -> new float[1]);
                cell[0] += dt;
                if (cell[0] > max) max = cell[0];
            }
        }
        heatMax = max;
        if (max <= 0) return;
        for (var entry : cells.entrySet()) {
            int ccx = (int) (entry.getKey() >> 32), ccz = (int) (long) entry.getKey();
            int x0 = (int) Math.floor(sx(ccx * 16.0)), x1 = (int) Math.floor(sx(ccx * 16.0 + 16));
            int z0 = (int) Math.floor(sz(ccz * 16.0)), z1 = (int) Math.floor(sz(ccz * 16.0 + 16));
            if (x1 < 0 || z1 < 0 || x0 >= mw || z0 >= mh) continue;
            if (x1 <= x0) x1 = x0 + 1;
            if (z1 <= z0) z1 = z0 + 1;
            int color = heatColor(Math.sqrt(entry.getValue()[0] / max));
            for (int yy = Math.max(0, z0); yy < Math.min(mh, z1); yy++) {
                for (int xx = Math.max(0, x0); xx < Math.min(mw, x1); xx++) blend(xx, yy, color, 200);
            }
        }
    }

    private float heatMax;

    static int heatColor(double u) {
        double pos = Math.clamp(u, 0, 1) * (HEAT_STOPS.length - 1);
        int i = Math.min(HEAT_STOPS.length - 2, (int) pos);
        double f = pos - i;
        int a = HEAT_STOPS[i], b = HEAT_STOPS[i + 1];
        int r = (int) Math.round((a >> 16 & 255) * (1 - f) + (b >> 16 & 255) * f);
        int g = (int) Math.round((a >> 8 & 255) * (1 - f) + (b >> 8 & 255) * f);
        int bl = (int) Math.round((a & 255) * (1 - f) + (b & 255) * f);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    private void drawTracks(ItogiData.Match m, double limit) {
        for (var track : m.tracks()) {
            if (!track.dimension().equals(dim)) continue;
            Integer color = drawColor.get(track.player());
            if (color == null) continue;
            int n = track.t().length;
            if (n == 0 || track.t()[0] > limit) continue;
            boolean thick = track.player().equals(selected) || ms > 0.8;
            double ox = sx(track.x()[0]), oz = sz(track.z()[0]);
            for (int i = 1; i < n; i++) {
                double ex, ez;
                boolean last = false;
                if (track.t()[i] > limit) {
                    double f = (limit - track.t()[i - 1]) / Math.max(1, track.t()[i] - track.t()[i - 1]);
                    ex = sx(track.x()[i - 1] + (track.x()[i] - track.x()[i - 1]) * f);
                    ez = sz(track.z()[i - 1] + (track.z()[i] - track.z()[i - 1]) * f);
                    last = true;
                } else {
                    ex = sx(track.x()[i]); ez = sz(track.z()[i]);
                }
                line((int) Math.round(ox), (int) Math.round(oz), (int) Math.round(ex), (int) Math.round(ez), color, thick);
                ox = ex; oz = ez;
                if (last) break;
            }
        }
    }


    private void line(int x0, int y0, int x1, int y1, int color, boolean thick) {
        if (Math.max(x0, x1) < 0 || Math.min(x0, x1) >= mw || Math.max(y0, y1) < 0 || Math.min(y0, y1) >= mh) return;
        if (x0 < -2 || y0 < -2 || x1 < -2 || y1 < -2 || x0 > mw + 1 || y0 > mh + 1 || x1 > mw + 1 || y1 > mh + 1) {
            // Liang-Barsky against the raster (with a 2 px margin for thick lines)
            double ddx = x1 - x0, ddy = y1 - y0, u0 = 0, u1 = 1;
            double[] pp = {-ddx, ddx, -ddy, ddy};
            double[] qq = {x0 + 2, mw + 1 - x0, y0 + 2, mh + 1 - y0};
            for (int i = 0; i < 4; i++) {
                if (pp[i] == 0) { if (qq[i] < 0) return; continue; }
                double r = qq[i] / pp[i];
                if (pp[i] < 0) { if (r > u1) return; if (r > u0) u0 = r; }
                else { if (r < u0) return; if (r < u1) u1 = r; }
            }
            int nx0 = (int) Math.round(x0 + u0 * ddx), ny0 = (int) Math.round(y0 + u0 * ddy);
            int nx1 = (int) Math.round(x0 + u1 * ddx), ny1 = (int) Math.round(y0 + u1 * ddy);
            x0 = nx0; y0 = ny0; x1 = nx1; y1 = ny1;
        }
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0);
        int stepX = x0 < x1 ? 1 : -1, stepY = y0 < y1 ? 1 : -1;
        int err = dx + dy;
        int guard = dx - dy + 2;
        while (guard-- > 0) {
            plot(x0, y0, color);
            if (thick) { plot(x0 + 1, y0, color); plot(x0, y0 + 1, color); }
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 >= dy) { err += dy; x0 += stepX; }
            if (e2 <= dx) { err += dx; y0 += stepY; }
        }
    }

    private void plot(int x, int y, int color) {
        if (x >= 0 && y >= 0 && x < mw && y < mh) buf[y * mw + x] = color;
    }

    private void blend(int x, int y, int src, int alpha) {
        if (x < 0 || y < 0 || x >= mw || y >= mh) return;
        int i = y * mw + x;
        int dst = buf[i];
        int inv = 255 - alpha;
        int r = ((src >> 16 & 255) * alpha + (dst >> 16 & 255) * inv) / 255;
        int gr = ((src >> 8 & 255) * alpha + (dst >> 8 & 255) * inv) / 255;
        int b = ((src & 255) * alpha + (dst & 255) * inv) / 255;
        buf[i] = 0xFF000000 | r << 16 | gr << 8 | b;
    }

    // --- overlay (per frame) ---

    private int eventKind(Event e) {
        for (int i = 0; i < KINDS.length; i++) if (KINDS[i].equals(e.kind())) return i;
        return -1;
    }

    private void drawOverlay(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, int mouseX, int mouseY) {
        double limit = replay ? t : Double.MAX_VALUE;
        double u = fitScale >= MAX_SCALE ? 0 : Math.clamp(Math.log(scale / fitScale) / Math.log(MAX_SCALE / fitScale), 0, 1);
        ms = Math.max(1 - 0.55 * u, 6 / 9.0);
        Font font = view.font();
        boolean inMap = mouseX >= mx && mouseY >= my && mouseX < mx + mw && mouseY < my + mh;

        // spawn marker
        if (dim.equals("minecraft:overworld") || dim.contains("nether")) {
            double k = dim.contains("nether") ? 0.125 : 1;
            int sxp = mx + (int) Math.round(sx(m.spawnX() * k)), szp = my + (int) Math.round(sz(m.spawnZ() * k));
            int sr = Math.max(1, (int) Math.round(1.5 * ms));
            g.fill(sxp - sr, szp - sr, sxp + sr + 1, szp + sr + 1, white());
        }

        // events
        hoverEvent = -1;
        evCount = 0;
        var events = m.events();
        if (events != null) {
            if (evX.length < events.size()) {
                evX = new int[events.size()]; evY = new int[events.size()]; evIdx = new int[events.size()];
            }
            int reach = (int) Math.ceil(6 * ms);
            int best = reach * reach;
            for (int i = 0; i < events.size(); i++) {
                var e = events.get(i);
                int kind = i < kinds.length ? kinds[i] : eventKind(e);
                if (kind < 0 || (kind == DIMENSION ? false : kind == STRUCTURE ? !showStructures || hiddenStructures.contains(e.item()) : kind >= JOIN ? !eventsOn || !joinOn : kind == 0 ? !kindOn[0] : !eventsOn || !kindOn[kind]) || e.t() > limit || !e.dimension().equals(dim)) continue;
                var actor = players.get(e.actor());
                if (actor != null && !shown(actor, view)) continue;
                int ex = mx + (int) Math.round(sx(e.x())), ez = my + (int) Math.round(sz(e.z()));
                if (ex < mx - 8 || ez < my - 8 || ex > mx + mw + 8 || ez > my + mh + 8) continue;
                evX[evCount] = ex; evY[evCount] = ez; evIdx[evCount] = i; evCount++;
                if (inMap) {
                    int d = (mouseX - ex) * (mouseX - ex) + (mouseY - ez) * (mouseY - ez);
                    if (d < best) { best = d; hoverEvent = evCount - 1; }
                }
            }
            for (int k = 0; k < evCount; k++) drawEventIcon(g, font, events.get(evIdx[k]), evX[k], evY[k], k == hoverEvent);
        }

        // flags at the farthest points
        if ((layer != 0 || selected != null) && dim.equals("minecraft:overworld")) drawFlags(g, view, m, font, mouseX, mouseY);

        // heads while replaying
        headCount = 0;
        hoverHead = -1;
        if (replay) {
            for (var track : m.tracks()) {
                if (!track.dimension().equals(dim)) continue;
                Integer color = drawColor.get(track.player());
                int n = track.t().length;
                if (color == null || n == 0 || track.t()[0] > t || headCount >= headId.length) continue;
                double lastT = track.t()[n - 1];
                double at = Math.min(t, lastT);
                int i = 1;
                while (i < n - 1 && track.t()[i] < at) i++;
                double f = n == 1 ? 0 : Math.clamp((at - track.t()[i - 1]) / Math.max(1, track.t()[i] - track.t()[i - 1]), 0, 1);
                double wx = n == 1 ? track.x()[0] : track.x()[i - 1] + (track.x()[i] - track.x()[i - 1]) * f;
                double wz = n == 1 ? track.z()[0] : track.z()[i - 1] + (track.z()[i] - track.z()[i - 1]) * f;
                double wy = n == 1 ? track.y()[0] : track.y()[i - 1] + (track.y()[i] - track.y()[i - 1]) * f;
                int hx = mx + (int) Math.round(sx(wx)), hz = my + (int) Math.round(sz(wz));
                headId[headCount] = track.player(); headX[headCount] = hx; headY[headCount] = hz;
                headWorldY[headCount] = (int) Math.round(wy);
                headCount++;
                g.pose().pushMatrix();
                g.pose().translate(hx, hz).scale((float) ms);
                g.fill(-5, -5, 5, 5, 0xFF000000);
                g.fill(-4, -4, 4, 4, color);
                view.head(g, track.player(), -3, -3, 6);
                g.pose().popMatrix();
            }
            if (inMap) {
                for (int i = 0; i < headCount; i++) {
                    if (Math.abs(mouseX - headX[i]) <= 5 * ms && Math.abs(mouseY - headY[i]) <= 5 * ms) { hoverHead = i; break; }
                }
            }
        }

        // tooltips of hovered things
        if (hoverEvent >= 0) {
            var e = events.get(evIdx[hoverEvent]);
            var actor = players.get(e.actor());
            if (eventKind(e) == DIMENSION) {
                var other = counterpart(m, e);
                drawBox(g, font, mouseX, mouseY, "Портал · " + time(e.t()) + (actor == null ? "" : " · " + actor.name()),
                    other == null ? "" : "Клик: перейти в " + dimName(other.dimension()), 0xFFB06BFF);
            } else if (eventKind(e) == STRUCTURE) {
                drawBox(g, font, mouseX, mouseY, e.text() == null ? "" : e.text(), "найдено в " + time(e.t())
                    + (actor == null ? "" : " · " + actor.name()), 0xFFFFC15A);
            } else if (eventKind(e) == 0) {
                drawBox(g, font, mouseX, mouseY, "смерть · " + MatchInsights.deathCause(e, actor == null ? "" : actor.name()) + " · " + time(e.t()),
                    actor == null ? "" : actor.name(), actor == null ? white() : 0xFF000000 | baseColor(actor, view));
            } else drawBox(g, font, mouseX, mouseY, time(e.t()) + " · " + (actor == null ? "?" : actor.name()),
                detail(e, actor), actor == null ? white() : 0xFF000000 | baseColor(actor, view));
        } else if (hoverHead >= 0) {
            var p = players.get(headId[hoverHead]);
            drawBox(g, font, mouseX, mouseY, (p == null ? "?" : p.name()) + " · " + time((int) t) + " · Y " + headWorldY[hoverHead],
                "", p == null ? white() : 0xFF000000 | baseColor(p, view));
        }
    }

    /** The DIMENSION event of the same player in another dimension closest in time: the linked portal. */
    private Event counterpart(ItogiData.Match m, Event e) {
        Event best = null;
        for (var o : m.events()) {
            if (!"DIMENSION".equals(o.kind()) || o == e || o.dimension().equals(e.dimension())) continue;
            if (e.actor() != null && !e.actor().equals(o.actor())) continue;
            if (best == null || Math.abs(o.t() - e.t()) < Math.abs(best.t() - e.t())) best = o;
        }
        return best;
    }

    private String detail(Event e, Player actor) {
        if ("CELL".equals(e.kind()) && actor != null && e.item() != null && !e.item().isEmpty()) {
            try {
                return actor.name() + " взял " + ObjectiveLabels.name(e.item());
            } catch (RuntimeException ignored) {
                // fall back to the server text
            }
        }
        return e.text() == null ? "" : e.text();
    }

    private void drawEventIcon(GuiGraphicsExtractor g, Font font, Event e, int x, int y, boolean hover) {
        int kind = eventKind(e);
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale((float) ms);
        if (hover) g.outline(-6, -6, 12, 12, white());
        ItemStack shown = ItemStack.EMPTY;
        if (kind == 1 && e.item() != null && !e.item().isEmpty()) {
            shown = stacks.computeIfAbsent(e.item(), id -> {
                try {
                    var identifier = Identifier.tryParse(ObjectiveLabels.icon(id));
                    return identifier == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.getValue(identifier));
                } catch (RuntimeException unknown) {
                    return ItemStack.EMPTY;
                }
            });
        }
        if (!shown.isEmpty()) {
            g.pose().pushMatrix();
            g.pose().translate(-5, -5).scale(0.625f);
            g.fakeItem(shown, 0, 0);
            g.pose().popMatrix();
        } else {
            MapIcons.draw(g, kind == STRUCTURE ? structureIcon(e.item()) : KIND_ICONS[kind], -4, -4, 1, white());
        }
        g.pose().popMatrix();
    }

    private static String structureIcon(String id) {
        String s = id == null ? "" : id;
        if (s.contains("village")) return "house";
        if (s.contains("portal")) return "portal";
        if (s.contains("pyramid") || s.contains("temple")) return "pyramid";
        return "pin";
    }

    private void drawFlags(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, Font font, int mouseX, int mouseY) {
        if (flagList == null) {
            flagList = new ArrayList<>();
            for (var p : m.players()) if (shown(p, view) && (p.farX() != 0 || p.farZ() != 0)) flagList.add(p);
            flagList.sort(Comparator.comparingDouble((Player p) -> -far(m, p)));
        }
        var list = flagList;
        var taken = new ArrayList<int[]>();
        for (int i = 0; i < list.size(); i++) {
            var p = list.get(i);
            if (layer == 0 && !p.id().equals(selected)) continue;
            int fx =mx + (int) Math.round(sx(p.farX())), fz = my + (int) Math.round(sz(p.farZ()));
            if (fx < mx - 4 || fz < my - 10 || fx > mx + mw + 80 || fz > my + mh + 10) continue;
            int color = 0xFF000000 | baseColor(p, view);
            g.pose().pushMatrix();
            g.pose().translate(fx, fz).scale((float) ms);
            g.fill(0, -9, 1, 1, white());
            g.fill(1, -9, 8, -4, color);
            g.pose().popMatrix();
            boolean hover = Math.abs(mouseX - fx - 3) < 6 && mouseY >= fz - 10 && mouseY <= fz;
            if (i < 2 || hover || p.id().equals(view.selectedPlayer())) {
                String label = p.name() + " · " + num((int) far(m, p)) + " бл.";
                int lw = view.font().width(label) + 10;
                int bx = fx + 9 + lw > mx + mw - 2 ? fx - lw - 2 : fx + 9;
                bx = Math.clamp(bx, mx + 2, Math.max(mx + 2, mx + mw - lw - 2));
                int by = Math.clamp(fz - 11, my + 2, my + mh - 32);
                boolean free = true;
                for (var r : taken) if (bx < r[0] + r[2] && bx + lw > r[0] && by < r[1] + 12 && by + 12 > r[1]) free = false;
                if (free || hover || p.id().equals(view.selectedPlayer())) {
                    taken.add(new int[] {bx, by, lw});
                    hudBox(g, bx, by, bx + lw, by + 12);
                    g.fill(bx, by, bx + 2, by + 12, color);
                    g.text(font, label, bx + 5, by + 2, white(), false);
                }
            }
        }
    }

    private static double far(ItogiData.Match m, Player p) {
        return Math.hypot(p.farX() - m.spawnX(), p.farZ() - m.spawnZ());
    }

    private void drawBox(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY, String l1, String l2, int accent) {
        int w = Math.max(font.width(l1), font.width(l2)) + 12;
        int h = l2.isEmpty() ? 16 : 27;
        int x = Math.min(mouseX + 8, mx + mw - w - 2);
        int y = Math.min(mouseY + 8, my + mh - h - 2);
        x = Math.max(mx + 2, x); y = Math.max(my + 2, y);
        if (night) { // prototype tooltip: night box, 2 px black ring, the event colour as a left bar
            NightKit.ring(g, x - 2, y - 2, w + 4, h + 4, 2, NightShell.BLACK);
            g.fill(x, y, x + w, y + h, 0xF0000000 | NightShell.NIGHT_BG & 0xFFFFFF);
            g.fill(x, y, x + 2, y + h, accent);
            g.text(font, l1, x + 6, y + 4, NightShell.INK, false);
            if (!l2.isEmpty()) g.text(font, l2, x + 6, y + 15, NightShell.MUTED, false);
            return;
        }
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, accent);
        g.fill(x, y, x + w, y + h, 0xF0101318);
        g.text(font, l1, x + 6, y + 4, 0xFFFFFFFF, false);
        if (!l2.isEmpty()) g.text(font, l2, x + 6, y + 15, 0xFFACDCC3, false);
    }

    private void drawMapHud(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, int mouseX, int mouseY) {
        Font font = view.font();
        // spawn label top-left
        String spawn = "Спавн " + m.spawnX() + ", " + m.spawnZ();
        if (night) hudBox(g, mx + 4, my + 4, mx + 12 + font.width(spawn) + 4, my + 17);
        else {
            g.fill(mx + 4, my + 4, mx + 6, my + 17, 0xFFFFFFFF);
            g.fill(mx + 6, my + 4, mx + 12 + font.width(spawn) + 4, my + 17, OVERLAY);
        }
        MapIcons.draw(g, "spawn", mx + 8, my + 6, 1, white());
        g.text(font, spawn, mx + 19, my + 6, white(), false);
        // caption bottom-left
        String caption = caption(m);
        int cw = Math.min(mw - 8, font.width(caption) + 10);
        hudBox(g, mx + 4, my + mh - 16, mx + 4 + cw, my + mh - 4);
        g.text(font, font.plainSubstrByWidth(caption, cw - 8), mx + 9, my + mh - 14, capInk(), false);
        // dimension switch and fit, top-right
        int bx = mx + mw - 18;
        int by = my + 4;
        view.button(g, bx, by, 14, 14, "", false, mouseX, mouseY);
        MapIcons.draw(g, "fit", bx + 2, by + 2, 1, white());
        if (mouseX >= bx && mouseX < bx + 14 && mouseY >= by && mouseY < by + 14) view.tooltip("Вся карта");
        for (int i = 0; i < dimOrder.size(); i++) {
            int dx = dimX(i);
            String d = dimOrder.get(i);
            boolean on = d.equals(dim);
            view.button(g, dx, by, 26, 14, "", on, mouseX, mouseY);
            MapIcons.draw(g, dimIcon(d), dx + 3, by + 2, 1, night ? onButton(on, 0) : 0xFFFFFFFF);
            g.text(font, String.valueOf(dimPlayers.getOrDefault(d, 0)), dx + 15, by + 3, onButton(on, view.ink()), false);
            if (mouseX >= dx && mouseX < dx + 26 && mouseY >= by && mouseY < by + 14) {
                view.tooltip(dimName(d) + " · игроков: " + dimPlayers.getOrDefault(d, 0));
            }
        }
        int chipY = my + 19;
        if (dimOrder.size() > 1 || dim.contains("nether")) {
            // current dimension, always visible when the match has more than one
            String hint = dimName(dim) + (dim.contains("nether") ? " · ×8 в обычном мире" : "");
            int hc = dim.contains("nether") ? 0xFFFFA08A : dim.contains("end") ? 0xFFC9A8FF : 0xFFB6E08A;
            if (night) hudBox(g, mx + 4, chipY, mx + 12 + font.width(hint), chipY + 12);
            g.fill(mx + 4, chipY, mx + 4 + 2, chipY + 12, hc);
            if (!night) g.fill(mx + 6, chipY, mx + 12 + font.width(hint), chipY + 12, OVERLAY);
            g.text(font, hint, mx + 9, chipY + 2, hc, false);
            chipY += 14;
        }
        if (layer == HEAT) {
            int gw = 80;
            hudBox(g, mx + 4, chipY, mx + 12 + gw, chipY + 24);
            for (int i = 0; i < gw - 8; i++) g.fill(mx + 8 + i, chipY + 3, mx + 9 + i, chipY + 9, heatColor(i / (double) (gw - 9)));
            g.text(font, "мало", mx + 8, chipY + 12, night ? NightShell.MUTED : 0xFFD8DCE4, false);
            String more = "много";
            g.text(font, more, mx + 4 + gw - font.width(more), chipY + 12, night ? NightShell.MUTED : 0xFFD8DCE4, false);
            if (heatMax > 0 && mouseX >= mx + 4 && mouseX < mx + 12 + gw && mouseY >= chipY && mouseY < chipY + 24) {
                view.tooltip("Время в чанке, до " + time(Math.round(heatMax)) + (selected == null ? " · все игроки" : " · выбранный игрок"));
            }
        }
        drawMiniCard(g, view, m, mouseX, mouseY);
        if (mouseX >= mx && mouseY >= my && mouseX < mx + mw && mouseY < my + mh) {
            int wx = (int) Math.round(cx + (mouseX - mx - mw / 2.0) / scale);
            int wz = (int) Math.round(cz + (mouseY - my - mh / 2.0) / scale);
            String pos = wx + ", " + wz + (dim.contains("nether") ? " · ×8: " + wx * 8 + ", " + wz * 8 : "");
            int pw2 = font.width(pos) + 10;
            hudBox(g, mx + mw - pw2 - 4, my + mh - 16, mx + mw - 4, my + mh - 4);
            g.text(font, pos, mx + mw - pw2 + 1, my + mh - 14, capInk(), false);
        }
    }

    /** Small bingo card in the lower-left corner of the map: a cell takes its capturer's colour once replay time passes cell.t. */
    private void drawMiniCard(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, int mouseX, int mouseY) {
        var cells = m.cells();
        cardCell = 0;
        if (cells == null || cells.isEmpty() || mh < 120) return;
        Font font = view.font();
        int n = cells.size();
        int cols = Math.max(1, (int) Math.round(Math.sqrt(n))), rows = (n + cols - 1) / cols;
        int cell = 8, gap = 1;
        double limit = replay ? t : Double.MAX_VALUE;
        int done = 0;
        for (var c : cells) if (c.t() >= 0 && c.t() <= limit) done++;
        String head = "Карточка " + done + "/" + n;
        int gw = cols * (cell + gap) - gap, gh = rows * (cell + gap) - gap;
        int pw2 = Math.max(gw, font.width(head)) + 8, ph2 = gh + 8 + 11;
        int x0 = mx + 4, y0 = my + mh - 20 - ph2;
        hudBox(g, x0, y0, x0 + pw2, y0 + ph2);
        g.text(font, head, x0 + 4, y0 + 3, capInk(), false);
        int gx = x0 + 4, gy = y0 + 14;
        cardX = gx; cardY = gy; cardCell = cell + gap; cardCols = cols; cardRows = rows;
        for (int i = 0; i < n; i++) {
            var c = cells.get(i);
            int cx = gx + i % cols * (cell + gap), cy = gy + i / cols * (cell + gap);
            boolean taken = c.t() >= 0 && c.t() <= limit;
            int color = night ? NightShell.RAISE : 0xFF2A2F38;
            if (taken) {
                var who = players.get(c.firstPlayer());
                if (who != null) color = 0xFF000000 | baseColor(who, view);
                else if (c.capturedBy() != null && !c.capturedBy().isEmpty() && teams.get(c.capturedBy().get(0)) != null) color = 0xFF000000 | teams.get(c.capturedBy().get(0)).color();
                else color = night ? NightShell.MUTED : 0xFFB0B6C2;
            }
            g.fill(cx, cy, cx + cell, cy + cell, taken || night ? 0xFF000000 : 0xFF3A404B);
            g.fill(cx + 1, cy + 1, cx + cell - 1, cy + cell - 1, color);
        }
        if (mouseX >= gx && mouseY >= gy && mouseX < gx + gw && mouseY < gy + gh) {
            int ix = (mouseX - gx) / (cell + gap), iy = (mouseY - gy) / (cell + gap), idx = iy * cols + ix;
            if (ix < cols && idx < n) {
                var c = cells.get(idx);
                String name;
                try { name = ObjectiveLabels.name(c.item()); } catch (RuntimeException e) { name = c.item(); }
                var who = players.get(c.firstPlayer());
                boolean taken = c.t() >= 0 && c.t() <= limit;
                view.tooltip(name + (taken ? " · " + (who == null ? "?" : who.name()) + " · " + time(c.t()) : " · не закрыта"));
            }
        }
    }

    private int dimX(int index) { return mx + mw - 22 - dimOrder.size() * 28 + index * 28; }

    private static String dimIcon(String d) { return d.contains("nether") ? "dim_n" : d.contains("end") ? "dim_e" : "dim_o"; }
    private static String dimName(String d) { return d.contains("nether") ? "Незер" : d.contains("end") ? "Энд" : "Верхний мир"; }

    private String caption(ItogiData.Match m) {
        String winner = "";
        for (var team : m.teams()) if (team.place() == 1) winner = team.name();
        if (winner.isEmpty()) for (var p : m.players()) if (p.place() == 1) winner = p.name();
        var sb = new StringBuilder(DATE.format(Instant.ofEpochMilli(m.startedAt()).atZone(ZoneId.systemDefault())));
        sb.append(" · ").append(time(m.durationSec()));
        if (m.goal() != null && !m.goal().isEmpty()) sb.append(" · ").append(m.goal());
        if (!winner.isEmpty()) sb.append(" · победа ").append(winner);
        return sb.toString();
    }

    // --- legend ---

    private int legX() { return px + pw - LEGEND_W; }
    private int pageBtnX(int i) { return legX() + 5 + i * 20; }

    private void drawLegend(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, int mouseX, int mouseY) {
        Font font = view.font();
        int lx = legX(), ly = py, lw = LEGEND_W, lh = mh;
        infoOn = !view.teamMode() && view.selectedPlayer() != null && players.containsKey(view.selectedPlayer()) && mh >= 170;
        if (night) NightKit.card(g, lx, ly - 1, lw, lh + 2, NightShell.RAISE);
        else {
            g.fill(lx, ly - 1, lx + lw, ly + lh + 1, view.line());
            g.fill(lx + 1, ly, lx + lw - 1, ly + lh, view.card());
        }
        String[] pageIcons = {"list", "skull", "terrain"};
        String[] pageNames = {"Игроки", "События", "Фон карты"};
        for (int i = 0; i < 3; i++) {
            view.button(g, pageBtnX(i), ly + 4, 18, 14, "", page == i, mouseX, mouseY);
            MapIcons.draw(g, pageIcons[i], pageBtnX(i) + 4, ly + 6, 1, onButton(page == i, view.ink()));
            if (inside(mouseX, mouseY, pageBtnX(i), ly + 4, 18, 14)) view.tooltip(pageNames[i]);
        }
        int y = ly + 24;
        if (page == 0) drawPlayers(g, view, m, y, mouseX, mouseY);
        else if (page == 1) drawEventsPage(g, view, m, y, mouseX, mouseY);
        else drawBackgroundPage(g, view, y, mouseX, mouseY);
        if (page == 0 && infoOn) drawPlayerInfo(g, view, m, lx, ly + lh - INFO_LINES * 10 - 6, mouseX, mouseY);
        else if (page == 0) {
            g.text(font, "Колесо · масштаб", lx + 6, ly + lh - 20, view.accent(), false);
            g.text(font, "Перетащить · двигать", lx + 6, ly + lh - 10, view.accent(), false);
        }
    }

    private static final int INFO_LINES = 4;
    private boolean infoOn;

    /** Details of the selected player under the list: chunks and share, farthest point, time per dimension, deaths. */
    private void drawPlayerInfo(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, int lx, int y, int mouseX, int mouseY) {
        Font font = view.font();
        var p = players.get(view.selectedPlayer());
        if (p == null) return;
        g.fill(lx + 4, y - 3, lx + LEGEND_W - 4, y - 2, view.line());
        int maxW = LEGEND_W - 12;
        int chunks = chunkCounts.getOrDefault(p.id(), 0);
        String l1 = "Чанков " + chunks + (totalChunks > 0 ? " · " + Math.round(100.0 * chunks / totalChunks) + "% от всех" : "");
        int far = (int) Math.round(far(m, p));
        String l2 = "Дальше от спавна: " + (p.farX() == 0 && p.farZ() == 0 ? "-" : num(far) + " бл.");
        int[] secs = dimSecs.getOrDefault(p.id(), new int[3]);
        var sb = new StringBuilder("Время: ");
        String[] shortNames = {"Верх", "Незер", "Энд"};
        boolean any = false;
        for (int i = 0; i < 3; i++) if (secs[i] > 0) { sb.append(any ? " · " : "").append(shortNames[i]).append(' ').append(time(secs[i])); any = true; }
        if (!any) sb.append("-");
        String l3 = sb.toString();
        String l4 = "Смертей: " + deathCounts.getOrDefault(p.id(), 0);
        String[] lines = {l1, l2, l3, l4};
        for (int i = 0; i < lines.length; i++) {
            g.text(font, font.plainSubstrByWidth(lines[i], maxW), lx + 6, y + i * 10, i == 3 ? view.muted() : view.ink(), false);
            if (i == 2 && font.width(lines[i]) > maxW && inside(mouseX, mouseY, lx + 6, y + i * 10, maxW, 10)) view.tooltip(lines[i]);
        }
    }

    private static boolean inside(double x, double y, int rx, int ry, int rw, int rh) {
        return x >= rx && y >= ry && x < rx + rw && y < ry + rh;
    }

    private void checkbox(GuiGraphicsExtractor g, ItogiView view, int x, int y, boolean on) {
        if (night) { // prototype .sw in small: night well with a 2 px black ring, mint when on
            g.fill(x, y, x + 8, y + 8, NightShell.BLACK);
            g.fill(x + 2, y + 2, x + 6, y + 6, on ? NightShell.MINT : NightShell.NIGHT_BG);
            return;
        }
        g.fill(x, y, x + 8, y + 8, view.line());
        g.fill(x + 1, y + 1, x + 7, y + 7, view.paper());
        if (on) g.fill(x + 2, y + 2, x + 6, y + 6, view.accent());
    }

    /** Highlight of the selected legend row: night = NightKit row with the gold left bar, else the old green-grey fill. */
    private void selectedRow(GuiGraphicsExtractor g, int lx, int y) {
        if (night) NightKit.row(g, lx + 3, y - 2, LEGEND_W - 6, 12, true, false);
        else g.fill(lx + 3, y - 2, lx + LEGEND_W - 3, y + 10, 0xFF3D4A43);
    }

    private List<Player> sortedPlayers(ItogiData.Match m) {
        String key = chunkMode() + dim + perDim();
        if (sortedCache != null && key.equals(sortedKey)) return sortedCache;
        var list = new ArrayList<>(m.players());
        sortedKey = key; sortedCache = list;
        if (chunkMode()) list.sort(Comparator.comparingInt((Player p) -> -chunkCounts.getOrDefault(p.id(), 0)));
        else if (perDim()) list.sort(Comparator.comparingInt((Player p) -> inDim(p) ? 0 : 1)
            .thenComparingLong(p -> -dimDist.getOrDefault(dim, Map.of()).getOrDefault(p.id(), 0L)));
        else list.sort(Comparator.comparingLong((Player p) -> -p.stats().getOrDefault(ItogiData.Stat.DISTANCE, 0L)));
        return list;
    }

    private List<ItogiData.Team> sortedTeams(ItogiData.Match m) {
        var list = new ArrayList<>(m.teams());
        list.sort(Comparator.comparingInt((ItogiData.Team tm) -> tm.place() == 0 ? 99 : tm.place()));
        return list;
    }

    private int rows(ItogiView view, ItogiData.Match m) {
        return view.teamMode() ? m.teams().size() : m.players().size();
    }

    private int visibleRows() { return Math.max(1, (mh - 24 - 8 - (infoOn ? INFO_LINES * 10 + 8 : 22) - 14) / 11); }

    private void drawPlayers(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, int y, int mouseX, int mouseY) {
        Font font = view.font();
        int lx = legX();
        boolean team = view.teamMode();
        String head = chunkMode() ? "Чанков открыто" : (team ? "Команды" : "Игроки") + " · " + rows(view, m);
        g.text(font, head, lx + 6, y, view.accent(), false);
        // 👤 / 👥 toggle
        int tx = lx + LEGEND_W - 5 - 2 * 17;
        view.button(g, tx, y - 3, 15, 13, "👤", !team, mouseX, mouseY);
        view.button(g, tx + 17, y - 3, 15, 13, "👥", team, mouseX, mouseY);
        if (inside(mouseX, mouseY, tx, y - 3, 15, 13)) view.tooltip("Игроки");
        if (inside(mouseX, mouseY, tx + 17, y - 3, 15, 13)) view.tooltip("Команды");
        y += 14;
        int max = visibleRows();
        legendScroll = Math.clamp(legendScroll, 0, Math.max(0, rows(view, m) - max));
        if (team) {
            var list = sortedTeams(m);
            for (int i = legendScroll; i < Math.min(list.size(), legendScroll + max); i++) {
                var tm = list.get(i);
                boolean sel = tm.id().equals(view.selectedTeam());
                if (sel) selectedRow(g, lx, y);
                checkbox(g, view, lx + 6, y, !hiddenTeams.contains(tm.id()));
                g.fill(lx + 17, y + 1, lx + 24, y + 8, 0xFF000000 | tm.color());
                String d = teamVal(m, tm);
                g.text(font, font.plainSubstrByWidth(tm.name(), LEGEND_W - 36 - font.width(d)), lx + 28, y, view.ink(), false);
                g.text(font, d, lx + LEGEND_W - 6 - font.width(d), y, view.muted(), false);
                y += 11;
            }
            var sel = teams.get(view.selectedTeam());
            if (sel != null) {
                y += 2;
                g.text(font, "Состав", lx + 6, y, view.accent(), false);
                y += 11;
                for (var id : sel.members()) {
                    var p = players.get(id);
                    if (p == null || y > py + mh - 36) continue;
                    g.fill(lx + 8, y + 1, lx + 15, y + 8, 0xFF000000 | baseColor(p, view));
                    String d = val(p);
                    g.text(font, font.plainSubstrByWidth(p.name(), LEGEND_W - 36 - font.width(d)), lx + 19, y, view.ink(), false);
                    g.text(font, d, lx + LEGEND_W - 6 - font.width(d), y, view.muted(), false);
                    y += 11;
                }
            }
        } else {
            var list = sortedPlayers(m);
            for (int i = legendScroll; i < Math.min(list.size(), legendScroll + max); i++) {
                var p = list.get(i);
                boolean sel = p.id().equals(view.selectedPlayer());
                if (sel) selectedRow(g, lx, y);
                checkbox(g, view, lx + 6, y, !hiddenPlayers.contains(p.id()));
                g.fill(lx + 17, y + 1, lx + 24, y + 8, 0xFF000000 | p.color());
                String d = val(p);
                boolean here = !perDim() || inDim(p);
                int dc = chunkMode() ? 0 : deathCounts.getOrDefault(p.id(), 0);
                String dcs = String.valueOf(dc);
                int dStart = lx + LEGEND_W - 6 - font.width(d);
                int leftEdge = dc > 0 ? dStart - 4 - font.width(dcs) - 11 : dStart;
                String shownName = font.plainSubstrByWidth(p.name(), leftEdge - 4 - (lx + 28));
                g.text(font, shownName, lx + 28, y, here ? view.ink() : view.muted(), false);
                if (dc > 0) {
                    MapIcons.draw(g, "skull", leftEdge, y, 1, white());
                    g.text(font, dcs, dStart - 4 - font.width(dcs), y, view.muted(), false);
                    if (inside(mouseX, mouseY, leftEdge, y - 1, dStart - leftEdge, 10)) view.tooltip("Смертей: " + dc);
                }
                Integer joined = joinTime.get(p.id());
                if (joined != null) {
                    String since = "с " + time(joined);
                    int sxs = lx + 31 + font.width(shownName);
                    if (sxs + font.width(since) * 3 / 4 < leftEdge - 2) {
                        g.pose().pushMatrix();
                        g.pose().translate(sxs, y + 1).scale(.75f);
                        g.text(font, since, 0, 0, view.muted(), false);
                        g.pose().popMatrix();
                    }
                }
                g.text(font, d, lx + LEGEND_W - 6 - font.width(d), y, view.muted(), false);
                y += 11;
            }
            if (chunkMode() && !m.teams().isEmpty() && y < py + mh - 60) {
                y += 4;
                g.text(font, "Всего команда", lx + 6, y, view.accent(), false);
                y += 12;
                for (var tm : sortedTeams(m)) {
                    if (y > py + mh - 26) break;
                    String d = String.valueOf(teamChunks(tm));
                    g.text(font, font.plainSubstrByWidth(tm.name(), LEGEND_W - 36 - font.width(d)), lx + 6, y, view.ink(), false);
                    g.text(font, d, lx + LEGEND_W - 6 - font.width(d), y, view.muted(), false);
                    y += 11;
                }
            }
        }
    }

    private boolean chunkMode() { return layer == 1 || layer == 2; }

    /** True when the legend shows per-dimension numbers (the match has more than one visited dimension). */
    private boolean perDim() { return !chunkMode() && dimOrder.size() > 1; }

    private boolean inDim(Player p) { return dimDist.getOrDefault(dim, Map.of()).containsKey(p.id()); }

    private String val(Player p) {
        if (perDim()) return inDim(p) ? km(dimDist.get(dim).get(p.id())) : "";
        if (chunkMode()) {
            int count = chunkCounts.getOrDefault(p.id(), 0);
            return totalChunks > 0 ? count + " · " + Math.round(100.0 * count / totalChunks) + "%" : String.valueOf(count);
        }
        return km(p.stats().getOrDefault(ItogiData.Stat.DISTANCE, 0L));
    }

    private int teamChunks(ItogiData.Team tm) {
        int sum = 0;
        for (var id : tm.members()) sum += chunkCounts.getOrDefault(id, 0);
        return sum;
    }

    private String teamVal(ItogiData.Match m, ItogiData.Team tm) {
        return chunkMode() ? String.valueOf(teamChunks(tm)) : km(teamDistance(m, tm));
    }

    private long teamDistance(ItogiData.Match m, ItogiData.Team tm) {
        long own = tm.stats() == null ? 0 : tm.stats().getOrDefault(ItogiData.Stat.DISTANCE, 0L);
        if (own > 0) return own;
        long sum = 0;
        for (var id : tm.members()) {
            var p = players.get(id);
            if (p != null) sum += p.stats().getOrDefault(ItogiData.Stat.DISTANCE, 0L);
        }
        return sum;
    }

    private void drawEventsPage(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, int y, int mouseX, int mouseY) {
        Font font = view.font();
        int lx = legX();
        g.text(font, "Показывать", lx + 6, y, view.accent(), false);
        y += 14;
        int[] counts = new int[KINDS.length];
        if (m.events() != null) for (int i = 0; i < m.events().size(); i++) { int k = i < kinds.length ? kinds[i] : -1; if (k >= 0 && m.events().get(i).dimension().equals(dim)) counts[k]++; }
        for (int i = 0; i < EVENT_KINDS; i++) {
            checkbox(g, view, lx + 6, y, kindOn[i]);
            MapIcons.draw(g, KIND_ICONS[i], lx + 18, y, 1, view.ink());
            g.text(font, KIND_NAMES[i], lx + 31, y, view.ink(), false);
            String c = String.valueOf(counts[i]);
            g.text(font, c, lx + LEGEND_W - 6 - font.width(c), y, view.muted(), false);
            y += 13;
        }
        checkbox(g, view, lx + 6, y, joinOn);
        MapIcons.draw(g, "door", lx + 18, y, 1, view.ink());
        g.text(font, "Вход и выход", lx + 31, y, view.ink(), false);
        String jc = String.valueOf(counts[JOIN] + counts[JOIN + 1]);
        g.text(font, jc, lx + LEGEND_W - 6 - font.width(jc), y, view.muted(), false);
        y += 13;
        y += 6;
        g.text(font, "Наведи на значок,", lx + 6, y, view.accent(), false);
        g.text(font, "чтобы увидеть детали", lx + 6, y + 10, view.accent(), false);
    }

    private void drawBackgroundPage(GuiGraphicsExtractor g, ItogiView view, int y, int mouseX, int mouseY) {
        Font font = view.font();
        int lx = legX();
        g.text(font, "Фон карты", lx + 6, y, view.accent(), false);
        y += 14;
        checkbox(g, view, lx + 6, y, showTerrain && hasTerrain);
        g.text(font, "Местность", lx + 19, y, hasTerrain ? view.ink() : view.muted(), false);
        y += 13;
        checkbox(g, view, lx + 6, y, showGrid);
        g.text(font, "Сетка чанков", lx + 19, y, view.ink(), false);
        y += 18;
        y -= 4;
        checkbox(g, view, lx + 6, y, showStructures);
        g.text(font, "Найденные постройки", lx + 19, y, view.accent(), false);
        y += 13;
        if (structureCounts.isEmpty()) g.text(font, "Построек не найдено", lx + 19, y, view.muted(), false);
        int row = 0;
        for (var entry : structureCounts.entrySet()) {
            if (y > py + mh - 14) break;
            boolean on = showStructures && !hiddenStructures.contains(entry.getKey());
            checkbox(g, view, lx + 10, y, on);
            MapIcons.draw(g, structureIcon(entry.getKey()), lx + 22, y, 1, on ? view.ink() : view.muted());
            String name = structureNames.get(entry.getKey());
            String c = String.valueOf(entry.getValue());
            g.text(font, font.plainSubstrByWidth(name, LEGEND_W - 58 - font.width(c)), lx + 35, y, view.ink(), false);
            g.text(font, c, lx + LEGEND_W - 6 - font.width(c), y, view.muted(), false);
            y += 12;
            row++;
        }
        if (y <= py + mh - 24) {
            g.text(font, hasTerrain ? "Цвета как у карты мира" : "Цвета местности не записаны", lx + 6, py + mh - 22, view.muted(), false);
            if (hasTerrain) g.text(font, "по посещённым чанкам", lx + 6, py + mh - 12, view.muted(), false);
        }
    }

    // --- bottom bar ---

    private int barY() { return py + ph - BAR_H; }
    private int scrubX() { return px + BAR_LEFT + (SPEEDS.length + 1) * 24 + 8; }
    private int scrubW() { return pw - (scrubX() - px) - 84; }

    private void drawBar(GuiGraphicsExtractor g, ItogiView view, ItogiData.Match m, int mouseX, int mouseY) {
        Font font = view.font();
        int by = barY();
        String[] names = {"Следы", "Чанки", "Следы и чанки", "Тепловая карта"};
        for (int i = 0; i < LAYERS; i++) {
            int bx = px + i * 24;
            view.button(g, bx, by, 22, BAR_H, "", layer == i, mouseX, mouseY);
            int ink = onButton(layer == i, view.ink());
            if (i == 0) MapIcons.draw(g, "tracks", bx + 6, by + 6, 1, ink);
            else if (i == 1) MapIcons.draw(g, "chunks", bx + 6, by + 6, 1, ink);
            else if (i == HEAT) {
                for (int k = 0; k < 4; k++) g.fill(bx + 5 + k * 3, by + 6, bx + 8 + k * 3, by + 15, heatColor(k / 3.0));
            } else { MapIcons.draw(g, "chunks", bx + 6, by + 6, 1, ink); MapIcons.draw(g, "tracks", bx + 6, by + 6, 1, ink); }
            if (inside(mouseX, mouseY, bx, by, 22, BAR_H)) view.tooltip(names[i]);
        }
        int ex = px + LAYERS * 24;
        view.button(g, ex, by, 22, BAR_H, "", eventsOn, mouseX, mouseY);
        MapIcons.draw(g, "skull", ex + 6, by + 6, 1, onButton(eventsOn, view.ink()));
        if (inside(mouseX, mouseY, ex, by, 22, BAR_H)) view.tooltip(eventsOn ? "Скрыть значки событий" : "Показать значки событий");
        int rx = px + BAR_LEFT;
        view.button(g, rx, by, 22, BAR_H, playing ? "⏸" : "▶", playing, mouseX, mouseY);
        if (inside(mouseX, mouseY, rx, by, 22, BAR_H)) view.tooltip(playing ? "Пауза" : "Перемотка матча");
        for (int i = 0; i < SPEEDS.length; i++) {
            int bx = rx + 24 * (i + 1);
            view.button(g, bx, by, 22, BAR_H, "×" + SPEEDS[i], speed == SPEEDS[i], mouseX, mouseY);
        }
        int sx0 = scrubX(), sw = scrubW();
        if (sw < 20) return;
        int mid = by + BAR_H / 2;
        if (night) { // night bar: black ring, night track, gold fill, ink thumb in a black ring
            double part = m.durationSec() <= 0 ? 1 : Math.clamp(t / m.durationSec(), 0, 1);
            NightKit.bar(g, sx0, mid - 4, sw, 8, part, NightShell.GOLD);
            int kx = sx0 + 2 + (int) Math.round(part * (sw - 4));
            g.fill(kx - 3, mid - 6, kx + 3, mid + 6, NightShell.BLACK);
            g.fill(kx - 1, mid - 4, kx + 1, mid + 4, NightShell.INK);
            String clock = time((int) t) + " / " + time(m.durationSec());
            g.text(font, clock, px + pw - font.width(clock) - 2, by + 6, view.ink(), false);
            return;
        }
        g.fill(sx0, mid - 2, sx0 + sw, mid + 2, view.line());
        g.fill(sx0 + 1, mid - 1, sx0 + sw - 1, mid + 1, view.paper());
        double frac = m.durationSec() <= 0 ? 1 : Math.clamp(t / m.durationSec(), 0, 1);
        int fill = (int) Math.round(frac * (sw - 2));
        g.fillGradient(sx0 + 1, mid - 1, sx0 + 1 + fill, mid + 1, 0xFF9CCB7A, 0xFF6C9650);
        g.fill(sx0 + fill - 1, mid - 5, sx0 + fill + 2, mid + 5, 0xFF000000);
        g.fill(sx0 + fill, mid - 4, sx0 + fill + 1, mid + 4, 0xFFFFFFFF);
        String text = time((int) t) + " / " + time(m.durationSec());
        g.text(font, text, px + pw - font.width(text) - 2, by + 6, view.ink(), false);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean click(ItogiView view, double mouseX, double mouseY, int button) {
        var m = view.match();
        if (m == null || !visible || button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int by = barY();
        if (mouseY >= by && mouseY < by + BAR_H) {
            for (int i = 0; i < LAYERS; i++) if (inside(mouseX, mouseY, px + i * 24, by, 22, BAR_H)) { layer = i; dirty = true; sortedCache = null; return true; }
            if (inside(mouseX, mouseY, px + LAYERS * 24, by, 22, BAR_H)) { eventsOn = !eventsOn; return true; }
            int rx = px + BAR_LEFT;
            if (inside(mouseX, mouseY, rx, by, 22, BAR_H)) {
                if (!replay || t >= m.durationSec()) t = 0;
                replay = true;
                playing = !playing;
                lastNano = System.nanoTime();
                dirty = true;
                return true;
            }
            for (int i = 0; i < SPEEDS.length; i++) {
                if (inside(mouseX, mouseY, rx + 24 * (i + 1), by, 22, BAR_H)) { speed = SPEEDS[i]; return true; }
            }
            if (scrubW() >= 20 && mouseX >= scrubX() - 4 && mouseX <= scrubX() + scrubW() + 4) {
                scrubbing = true;
                scrub(m, mouseX);
                return true;
            }
            return false;
        }
        if (mouseX >= legX() && mouseX < legX() + LEGEND_W && mouseY < by) return clickLegend(view, m, mouseX, mouseY);
        if (inside(mouseX, mouseY, mx, my, mw, mh)) {
            int bx = mx + mw - 18;
            int bty = my + 4;
            if (inside(mouseX, mouseY, bx, bty, 14, 14)) { fit(m); return true; }
            for (int i = 0; i < dimOrder.size(); i++) {
                if (inside(mouseX, mouseY, dimX(i), bty, 26, 14)) {
                    dim = dimOrder.get(i);
                    fit(m);
                    return true;
                }
            }
            dragging = true; moved = false; downX = mouseX; downY = mouseY;
            return true;
        }
        return false;
    }

    private void scrub(ItogiData.Match m, double mouseX) {
        double f = Math.clamp((mouseX - scrubX()) / Math.max(1, scrubW()), 0, 1);
        t = f * m.durationSec();
        replay = true;
        dirty = true;
    }

    private boolean clickLegend(ItogiView view, ItogiData.Match m, double mouseX, double mouseY) {
        int ly = py;
        for (int i = 0; i < 3; i++) {
            if (inside(mouseX, mouseY, pageBtnX(i), ly + 4, 18, 14)) { page = i; if (i == 1) eventsOn = true; return true; }
        }
        int y = ly + 24;
        if (page == 0) {
            int tx = legX() + LEGEND_W - 5 - 2 * 17;
            if (inside(mouseX, mouseY, tx, y - 3, 15, 13)) { view.setTeamMode(false); colorsDirty = true; legendScroll = 0; return true; }
            if (inside(mouseX, mouseY, tx + 17, y - 3, 15, 13)) { view.setTeamMode(true); colorsDirty = true; legendScroll = 0; return true; }
            y += 14;
            int max = visibleRows();
            if (view.teamMode()) {
                var list = sortedTeams(m);
                for (int i = legendScroll; i < Math.min(list.size(), legendScroll + max); i++, y += 11) {
                    if (mouseY < y - 2 || mouseY >= y + 9) continue;
                    var tm = list.get(i);
                    if (mouseX < legX() + 16) {
                        if (!hiddenTeams.remove(tm.id())) hiddenTeams.add(tm.id());
                    } else {
                        view.selectTeam(tm.id().equals(view.selectedTeam()) ? "" : tm.id());
                    }
                    colorsDirty = true;
                    return true;
                }
            } else {
                var list = sortedPlayers(m);
                for (int i = legendScroll; i < Math.min(list.size(), legendScroll + max); i++, y += 11) {
                    if (mouseY < y - 2 || mouseY >= y + 9) continue;
                    var p = list.get(i);
                    if (mouseX < legX() + 16) {
                        if (!hiddenPlayers.remove(p.id())) hiddenPlayers.add(p.id());
                    } else {
                        view.selectPlayer(p.id().equals(view.selectedPlayer()) ? null : p.id());
                    }
                    colorsDirty = true;
                    return true;
                }
            }
        } else if (page == 1) {
            y += 14;
            for (int i = 0; i < EVENT_KINDS; i++, y += 13) {
                if (mouseY >= y - 2 && mouseY < y + 10) { kindOn[i] = !kindOn[i]; return true; }
            }
            if (mouseY >= y - 2 && mouseY < y + 10) { joinOn = !joinOn; return true; }
        } else {
            y += 14;
            if (mouseY >= y - 2 && mouseY < y + 10 && hasTerrain) { showTerrain = !showTerrain; dirty = true; return true; }
            y += 13;
            if (mouseY >= y - 2 && mouseY < y + 10) { showGrid = !showGrid; dirty = true; return true; }
            y += 14;
            if (mouseY >= y - 2 && mouseY < y + 10) { showStructures = !showStructures; return true; }
            y += 13;
            for (var key : structureCounts.keySet()) {
                if (y > py + mh - 14) break;
                if (mouseY >= y - 2 && mouseY < y + 10) {
                    if (!hiddenStructures.remove(key)) hiddenStructures.add(key);
                    return true;
                }
                y += 12;
            }
        }
        return true;
    }

    @Override
    public boolean drag(ItogiView view, double mouseX, double mouseY, double dx, double dy) {
        var m = view.match();
        if (!visible) return false;
        if (scrubbing && m != null) { scrub(m, mouseX); return true; }
        if (!dragging) return false;
        if (Math.abs(mouseX - downX) + Math.abs(mouseY - downY) > 3) moved = true;
        cx -= dx / scale;
        cz -= dy / scale;
        dirty = true;
        return true;
    }

    @Override
    public boolean release(ItogiView view, double mouseX, double mouseY) {
        boolean was = dragging || scrubbing;
        if (dragging && !moved && hoverEvent >= 0 && view.match() != null && view.match().events() != null) {
            var e = view.match().events().get(evIdx[hoverEvent]);
            var target = eventKind(e) == DIMENSION ? counterpart(view.match(), e) : null;
            if (target != null) {
                dim = target.dimension();
                cx = target.x(); cz = target.z();
                scale = Math.min(MAX_SCALE, Math.max(scale, 2));
            } else {
                cx = e.x(); cz = e.z();
                scale = Math.min(MAX_SCALE, Math.max(scale, 3));
            }
            dirty = true;
        }
        dragging = false;
        scrubbing = false;
        return was;
    }

    @Override
    public boolean scroll(ItogiView view, double mouseX, double mouseY, double amount) {
        if (!visible) return false;
        if (mouseX >= legX() && mouseY < barY()) {
            legendScroll -= amount > 0 ? 1 : -1;
            return true;
        }
        if (!inside(mouseX, mouseY, mx, my, mw, mh)) return false;
        double factor = Math.pow(1.25, amount);
        double next = Math.clamp(scale * factor, MIN_SCALE, MAX_SCALE);
        factor = next / scale;
        // keep the world point under the cursor fixed
        double lx = mouseX - mx - mw / 2.0, lz = mouseY - my - mh / 2.0;
        cx += lx / scale - lx / next;
        cz += lz / scale - lz / next;
        scale = next;
        dirty = true;
        return true;
    }

    @Override
    public boolean key(ItogiView view, KeyEvent event) {
        var m = view.match();
        if (m == null || !visible) return false;
        if (event.key() == InputConstants.KEY_SPACE) {
            if (!replay || t >= m.durationSec()) t = 0;
            replay = true;
            playing = !playing;
            lastNano = System.nanoTime();
            dirty = true;
            return true;
        }
        if (event.key() == InputConstants.KEY_EQUALS || event.key() == InputConstants.KEY_ADD
                || event.key() == InputConstants.KEY_MINUS) {
            boolean in = event.key() == InputConstants.KEY_EQUALS || event.key() == InputConstants.KEY_ADD;
            scale = Math.clamp(scale * (in ? 1.25 : 0.8), MIN_SCALE, MAX_SCALE);
            dirty = true;
            return true;
        }
        if (event.key() == InputConstants.KEY_LEFT || event.key() == InputConstants.KEY_RIGHT) {
            replay = true;
            t = Math.clamp(t + (event.key() == InputConstants.KEY_LEFT ? -10 : 10), 0, m.durationSec());
            dirty = true;
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- formatting

    static String time(int seconds) {
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    static String km(long centimetres) {
        double metres = centimetres / 100.0;
        if (metres < 1000) return Math.round(metres) + " м";
        return String.format(Locale.ROOT, "%.1f", metres / 1000).replace('.', ',') + " км";
    }

    static String num(int value) {
        String s = Integer.toString(Math.abs(value));
        var sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) sb.append(' ');
            sb.append(s.charAt(i));
        }
        return (value < 0 ? "-" : "") + sb;
    }
}
