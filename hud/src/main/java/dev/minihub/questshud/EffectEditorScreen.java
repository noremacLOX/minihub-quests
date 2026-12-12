package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.EffectUi.Box;
import dev.minihub.questwire.EffectDef;
import dev.minihub.questwire.EffectFile;
import dev.minihub.questwire.EffectPng;
import dev.minihub.questwire.EffectWire;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

/** Painter (16x16, up to 4 frames), motion settings and vanilla-particle picker for one effect, in the admin style. */
final class EffectEditorScreen extends EffectWindow implements EffectClient.Listener {
    enum Mode { ADMIN, PLAYER }

    private enum Tool { PENCIL("Карандаш"), ERASER("Ластик"), FILL("Заливка"), PICK("Пипетка");
        final String label;
        Tool(String label) { this.label = label; }
    }

    /** Everything the user can change, for the unsaved check and for «Отменить изменения». */
    private record Snap(String name, EffectDef.Kind kind, String particle, EffectDef.Motion motion, EffectDef.Sound sound,
                        int fps, int price, boolean sold, int frames, int[] px, int color) {}

    private static final int CELL = 11;
    private static final Box CANVAS = new Box(14, 70, 16 * CELL, 16 * CELL);
    private static final Box HUE = new Box(14, 272, 192, 7);
    private static final Box PREVIEW = new Box(414, 92, 140, 90);
    private static final Box POPUP = new Box(262, 52, 292, 226);
    private static final Box EXIT_BOX = new Box(120, 96, 328, 112);
    private static final int[] PALETTE = {
        0xFF000000, 0xFF3D3D4A, 0xFF7A7A8C, 0xFFBDBDC9, 0xFFFFFFFF, 0xFF8B3A2E, 0xFFD6403C, 0xFFFF7A59,
        0xFFFFB04A, 0xFFFFD35E, 0xFFFFF29A, 0xFFB4DC54, 0xFF4FA856, 0xFF2E7D5B, 0xFF53F0CF, 0xFF6EC8F5,
        0xFF3F7FD6, 0xFF2D4FA3, 0xFF6B4FD6, 0xFFB883FC, 0xFFE57AD8, 0xFFFF9EC4, 0xFF8B5A3C, 0xFFD9B38C,
        0xFFF5E4C8, 0xFF9C6B30, 0xFF5C3A1E, 0xFF1F5F3A, 0xFFA8E6A1, 0xFFF9C6FF, 0xFFFFE08A, 0xFFFFA0A0};

    private final Screen parent;
    private final Mode mode;
    private String id;
    private int price;
    private boolean sold;
    private final String author;

    private final int[] px = new int[4 * 256];
    private int frames = 1;
    private int frame;
    private Tool tool = Tool.PENCIL;
    private boolean mirror;
    private int color = 0xFFFFD35E;
    private final ArrayDeque<int[]> undo = new ArrayDeque<>();
    private final ArrayDeque<int[]> redo = new ArrayDeque<>();
    private boolean stroking;

    private String name;
    private EffectDef.Kind kind;
    private String particle;
    private EffectDef.Motion motion;
    private EffectDef.Sound sound;
    private int fps;
    private String message = "";
    private boolean messageBad;
    private List<Path> popup;
    private boolean popupPng;

    private Identifier draftTex;
    private String draftHash = "";
    private boolean draftDirty = true;
    private int hashKey = Integer.MIN_VALUE;
    private String hashValue = "";

    private Snap savedSnap;
    private String savedKey;
    private boolean dirty;
    private boolean exitModal;
    private boolean exitAll;
    private boolean closeAfterSave;
    private boolean forceClose;
    private boolean saving;
    private long sentAt;
    private Snap pendingSnap;
    private boolean awaitId;
    private Set<String> knownIds = Set.of();
    private String sentName = "";

    EffectEditorScreen(Screen parent, Mode mode, EffectDef def, byte[] png) {
        super("Эффект");
        this.parent = parent;
        this.mode = mode;
        var d = def == null ? EffectDef.blank("") : def;
        this.id = def == null ? "" : d.id();
        this.price = d.price();
        this.sold = d.sold();
        this.author = d.author();
        this.name = d.name();
        this.kind = d.kind();
        this.particle = d.particle().isEmpty() ? "end_rod" : d.particle();
        this.motion = d.motion();
        this.sound = d.sound();
        this.fps = d.fps();
        if (png != null && png.length > 0) {
            try { loadStrip(EffectPng.decode(png)); } catch (IOException failure) { message = failure.getMessage(); messageBad = true; }
        }
        undo.clear();
        redo.clear();
        savedSnap = capture();
        savedKey = keyOf(savedSnap);
    }

    private void loadStrip(EffectPng.Strip strip) {
        Arrays.fill(px, 0);
        System.arraycopy(strip.argb(), 0, px, 0, strip.frames() * 256);
        frames = strip.frames();
        frame = 0;
        undo.clear();
        redo.clear();
        draftDirty = true;
    }

    @Override protected String heading() { return mode == Mode.ADMIN ? "Админка · Эффекты · редактор" : "Свой эффект"; }

    // ---- night shell: the kind tabs (Рисунок / Из частицы) are rail items under the back row ----
    @Override protected String backLabel() { return mode == Mode.ADMIN ? "Эффекты" : "Журнал"; }
    @Override protected NightShell.Chip chip() {
        return mode == Mode.ADMIN ? super.chip() : new NightShell.Chip("ЖУРНАЛ", NightShell.GOLD);
    }
    @Override protected String nightTitle() { return mode == Mode.ADMIN ? "Эффекты · редактор" : "Свой эффект"; }
    @Override protected List<NightShell.Item> railTabs() {
        return List.of(new NightShell.Item(EffectDef.Kind.TEXTURE.name(), "theme", "Рисунок", false),
            new NightShell.Item(EffectDef.Kind.VANILLA.name(), "effects", "Из частицы", false));
    }
    @Override protected String railActive() { return kind.name(); }
    @Override protected void railClick(String id) {
        if (exitModal || popup != null || saving) return;
        for (var k : EffectDef.Kind.values()) if (k.name().equals(id)) kind = k;
    }
    @Override protected String footerHint() {
        return (mode == Mode.ADMIN ? "Ctrl+S: сохранить" : "Ctrl+S: отправить") + " · Ctrl+Z: отменить · Esc: назад";
    }
    @Override protected String footerStatus() { return status()[0]; }
    @Override protected int footerColor() {
        return switch (status()[1]) {
            case "warn" -> NightShell.ROSE;
            case "accent" -> NightShell.GOLD;
            default -> NightShell.MUTED;
        };
    }

    /** Bar status text and its tone ("warn", "accent", "muted"). */
    private String[] status() {
        String problem = problem();
        if (!message.isEmpty() && (saving || !dirty || messageBad)) return new String[] {message, messageBad ? "warn" : "muted"};
        if (problem != null) return new String[] {problem, "warn"};
        if (dirty) return new String[] {mode == Mode.ADMIN ? "Есть несохранённые изменения" : "Не отправлено", "accent"};
        return new String[] {mode == Mode.ADMIN && id.isEmpty() ? "Новый эффект ещё не сохранён" : mode == Mode.ADMIN ? "Всё сохранено"
            : "Нарисуй эффект и отправь на проверку", "muted"};
    }

    @Override
    protected void init() {
        super.init();
        EffectClient.listener = this;
    }

    @Override
    public void removed() {
        if (EffectClient.listener == this) EffectClient.listener = null;
        EffectClient.releaseDrafts();
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void tick() {
        super.tick();
        if (saving && System.nanoTime() - sentAt >= 8_000_000_000L) {
            saving = false;
            closeAfterSave = false;
            awaitId = false;
            message = "Сервер не ответил. Проверь список эффектов.";
            messageBad = true;
        }
    }

    // ---- leaving and unsaved changes ---------------------------------------------------------------------------

    @Override
    protected void back() {
        if (exitModal) { exitModal = false; return; }
        if (popup != null) { popup = null; return; }
        leave(false);
    }

    @Override
    protected void closeAll() {
        if (exitModal) return;
        leave(true);
    }

    private void leave(boolean all) {
        ui.commitFocus();
        if (!forceClose && isDirty()) {
            exitAll = all;
            exitModal = true;
            return;
        }
        exit(all);
    }

    private void exit(boolean all) {
        if (all) minecraft.gui.setScreen(null);
        else onClose();
    }

    private Snap capture() {
        return new Snap(name, kind, particle, motion, sound, fps, price, sold, frames, Arrays.copyOf(px, px.length), color);
    }

    private static String keyOf(Snap s) {
        int hash = 1;
        for (int i = 0; i < s.frames() * 256; i++) hash = hash * 31 + s.px()[i];
        boolean dust = s.kind() == EffectDef.Kind.VANILLA && s.particle().equals("dust");
        return String.join("|", s.name(), s.kind().name(), s.particle(), s.motion().toString(), s.sound().name(),
            String.valueOf(s.fps()), String.valueOf(s.price()), String.valueOf(s.sold()), String.valueOf(s.frames()),
            String.valueOf(hash), dust ? String.valueOf(s.color()) : "");
    }

    private boolean isDirty() { return !keyOf(capture()).equals(savedKey); }

    private void revertAll() {
        ui.cancelFocus();
        var s = savedSnap;
        name = s.name();
        kind = s.kind();
        particle = s.particle();
        motion = s.motion();
        sound = s.sound();
        fps = s.fps();
        price = s.price();
        sold = s.sold();
        frames = s.frames();
        System.arraycopy(s.px(), 0, px, 0, px.length);
        color = s.color();
        frame = Math.min(frame, frames - 1);
        undo.clear();
        redo.clear();
        draftDirty = true;
        message = "";
    }

    private void markSaved(Snap s) {
        savedSnap = s;
        savedKey = keyOf(s);
    }

    @Override
    public void onResult(String code, String text) {
        if (code.equals("submit_ok")) {
            saving = false;
            if (pendingSnap != null) markSaved(pendingSnap);
            message = text;
            messageBad = false;
            exit(false);
            return;
        }
        if (code.equals("admin") && saving) {
            saving = false;
            if (text.equals("Сохранено")) {
                if (pendingSnap != null) markSaved(pendingSnap);
                message = text;
                messageBad = false;
                if (closeAfterSave) { closeAfterSave = false; exit(false); }
            } else {
                message = text;
                messageBad = true;
                closeAfterSave = false;
                awaitId = false;
            }
        } else if (code.endsWith("_fail")) {
            saving = false;
            closeAfterSave = false;
            message = text;
            messageBad = true;
        }
    }

    /** The server gave a new effect its id; take it so the next save updates instead of creating a second effect. */
    @Override
    public void onAdmin(EffectWire.AdminState state) {
        if (!awaitId || saving) return;
        awaitId = false;
        EffectDef found = null;
        for (var c : state.customs()) {
            if (knownIds.contains(c.id())) continue;
            if (found == null || c.name().equals(sentName)) found = c;
        }
        if (found != null) id = found.id();
    }

    // ---- model ------------------------------------------------------------------------------------------------

    private int at(int f, int x, int y) { return px[f * 256 + y * 16 + x]; }

    private void snapshot() {
        var snap = new int[1 + px.length];
        snap[0] = frames;
        System.arraycopy(px, 0, snap, 1, px.length);
        undo.push(snap);
        if (undo.size() > 64) undo.removeLast();
        redo.clear();
    }

    private void restore(int[] snap) {
        frames = snap[0];
        System.arraycopy(snap, 1, px, 0, px.length);
        frame = Math.min(frame, frames - 1);
        draftDirty = true;
    }

    private void doUndo() {
        if (undo.isEmpty()) return;
        var now = new int[1 + px.length];
        now[0] = frames;
        System.arraycopy(px, 0, now, 1, px.length);
        redo.push(now);
        restore(undo.pop());
    }

    private void doRedo() {
        if (redo.isEmpty()) return;
        var now = new int[1 + px.length];
        now[0] = frames;
        System.arraycopy(px, 0, now, 1, px.length);
        undo.push(now);
        restore(redo.pop());
    }

    private void put(int x, int y, int argb) {
        if (x < 0 || y < 0 || x > 15 || y > 15) return;
        px[frame * 256 + y * 16 + x] = argb;
        draftDirty = true;
    }

    private void paint(int x, int y) {
        int argb = tool == Tool.ERASER ? 0 : color;
        put(x, y, argb);
        if (mirror) put(15 - x, y, argb);
    }

    private void flood(int x, int y) {
        int target = at(frame, x, y);
        if (target == color) return;
        var stack = new ArrayDeque<int[]>();
        stack.push(new int[]{x, y});
        while (!stack.isEmpty()) {
            var p = stack.pop();
            if (p[0] < 0 || p[1] < 0 || p[0] > 15 || p[1] > 15 || at(frame, p[0], p[1]) != target) continue;
            put(p[0], p[1], color);
            stack.push(new int[]{p[0] + 1, p[1]});
            stack.push(new int[]{p[0] - 1, p[1]});
            stack.push(new int[]{p[0], p[1] + 1});
            stack.push(new int[]{p[0], p[1] - 1});
        }
    }

    private EffectPng.Strip strip() { return new EffectPng.Strip(frames, Arrays.copyOf(px, frames * 256)); }

    private boolean blankImage() {
        for (int i = 0; i < frames * 256; i++) if ((px[i] >>> 24) != 0) return false;
        return true;
    }

    private EffectDef def() {
        String hash = "";
        if (kind == EffectDef.Kind.TEXTURE) {
            int key = frames;
            for (int i = 0; i < frames * 256; i++) key = key * 31 + px[i];
            if (key != hashKey) {
                hashValue = EffectPng.hash(EffectPng.encode(strip()));
                hashKey = key;
            }
            hash = hashValue;
        }
        int rgb = kind == EffectDef.Kind.VANILLA && particle.equals("dust") ? color & 0xFFFFFF : -1;
        return new EffectDef(id.isEmpty() ? "c_00000000" : id, name, kind, frames, fps, kind == EffectDef.Kind.VANILLA ? particle : "",
            rgb, motion, sound, price, sold, author, 1, hash).normalized();
    }

    private String problem() {
        if (kind == EffectDef.Kind.TEXTURE && blankImage()) return "Нарисуй хоть один пиксель";
        return def().problem();
    }

    // ---- drawing ----------------------------------------------------------------------------------------------

    private static final int COL = 262;
    /** Night: one height for the frame, tool and bottom action buttons. */
    private static final int BTN_H = 18;

    @Override
    protected void content(GuiGraphicsExtractor g) {
        dirty = isDirty();
        // name
        ui.text("Название", COL, 54, ui.muted());
        ui.textField("name", 320, 50, 234, name, "Название эффекта", EffectDef.MAX_NAME, v -> name = v);
        // kind: night has it in the rail, a line about the chosen kind takes the row
        if (night()) {
            ui.text(ui.fit(kind == EffectDef.Kind.TEXTURE ? "Рисунок 16x16, до 4 кадров. Вид выбирается слева."
                : "Частица из игры. Вид выбирается слева.", 292), COL, 74, ui.muted());
        } else {
            ui.button(COL, 70, 142, 16, "Рисунок", kind == EffectDef.Kind.TEXTURE, true, () -> kind = EffectDef.Kind.TEXTURE);
            ui.button(412, 70, 142, 16, "Из частицы", kind == EffectDef.Kind.VANILLA, true, () -> kind = EffectDef.Kind.VANILLA);
        }
        if (kind == EffectDef.Kind.TEXTURE) drawPainter(g); else drawParticles(g);
        drawMotion();
        // preview
        var def = def();
        if (kind == EffectDef.Kind.TEXTURE && draftDirty && !stroking) refreshDraft();
        EffectPreview.draw(g, def, draftTex, PREVIEW.x(), PREVIEW.y(), PREVIEW.w(), PREVIEW.h(), EffectPreview.now());
        drawBar();
        if (popup != null) drawPopup();
        if (exitModal) drawExitModal();
    }

    private void drawBar() {
        String problem = problem();
        if (!night()) { // night: the status is in the footer strip
            ui.g.fill(12, 291, 555, 292, ui.line());
            var st = status();
            int shade = switch (st[1]) {
                case "warn" -> ui.warn();
                case "accent" -> ui.accent();
                default -> ui.muted();
            };
            ui.paragraph(st[0], 17, 296, 276, 2, shade);
        }
        boolean idle = !saving && !exitModal && popup == null;
        int bh = night() ? BTN_H : 17;
        ui.button(297, 295, 124, bh, "Отменить изменения", false, idle && dirty, this::revertAll);
        boolean canSave = idle && problem == null && (dirty || id.isEmpty());
        ui.button(425, 295, 130, bh, mode == Mode.ADMIN ? "Сохранить (Ctrl+S)" : "Отправить на проверку", true, canSave, this::save);
    }

    private void refreshDraft() {
        draftDirty = false;
        try {
            byte[] canonical = EffectPng.encode(strip());
            String hash = EffectPng.hash(canonical);
            if (hash.equals(draftHash)) return;
            draftTex = EffectClient.draft(canonical);
            draftHash = hash;
        } catch (RuntimeException failure) {
            draftTex = null;
        }
    }

    private void drawPainter(GuiGraphicsExtractor g) {
        boolean night = night();
        int fy = night ? 49 : 50, fh = night ? BTN_H : 16; // night: one button height, still clear of the canvas ring
        for (int i = 0; i < frames; i++) {
            final int f = i;
            ui.button(14 + i * 46, fy, 44, fh, "Кадр " + (i + 1), i == frame, true, () -> frame = f);
        }
        if (frames < 4) ui.button(14 + frames * 46, fy, 22, fh, "+", false, true, () -> { snapshot(); frame = frames++; draftDirty = true; });
        if (frames > 1) ui.button(14 + frames * 46 + (frames < 4 ? 24 : 0), fy, 22, fh, "-", false, true, () -> {
            snapshot();
            frames--;
            frame = Math.min(frame, frames - 1);
            draftDirty = true;
        });
        // checkerboard and pixels (previous frame as faint onion skin); the board stays neutral so colours read true
        for (int cy = 0; cy < 16; cy++) for (int cx = 0; cx < 16; cx++) {
            int x0 = CANVAS.x() + cx * CELL;
            int y0 = CANVAS.y() + cy * CELL;
            g.fill(x0, y0, x0 + CELL, y0 + CELL, (cx + cy) % 2 == 0 ? 0xFF4A4650 : 0xFF3E3A44);
            if (frame > 0 && (at(frame - 1, cx, cy) >>> 24) != 0) g.fill(x0 + 3, y0 + 3, x0 + CELL - 3, y0 + CELL - 3, (at(frame - 1, cx, cy) & 0xFFFFFF) | 0x55000000);
            int argb = at(frame, cx, cy);
            if ((argb >>> 24) != 0) g.fill(x0, y0, x0 + CELL, y0 + CELL, argb);
        }
        if (night) NightKit.ring(g, CANVAS.x() - 2, CANVAS.y() - 2, CANVAS.w() + 4, CANVAS.h() + 4, 2, NightShell.BLACK);
        else g.outline(CANVAS.x() - 1, CANVAS.y() - 1, CANVAS.w() + 2, CANVAS.h() + 2, ui.line());
        if (mirror) g.fill(CANVAS.x() + 8 * CELL, CANVAS.y(), CANVAS.x() + 8 * CELL + 1, CANVAS.y() + CANVAS.h(), 0xAAFFFFFF);
        if (CANVAS.contains(mx, my) && popup == null && !exitModal) {
            int hx = (int) ((mx - CANVAS.x()) / CELL);
            int hy = (int) ((my - CANVAS.y()) / CELL);
            g.outline(CANVAS.x() + hx * CELL, CANVAS.y() + hy * CELL, CELL, CELL, night ? 0x80000000 | (NightShell.GOLD & 0xFFFFFF) : 0xFFFFFFFF);
        }
        int th = night ? BTN_H : 20;
        int t = 0;
        for (var tl : Tool.values()) {
            final Tool tt = tl;
            ui.button(196, 70 + t++ * 22, 54, th, tl.label, tl == tool, true, () -> tool = tt);
        }
        ui.button(196, 70 + 4 * 22, 54, th, "Зеркало", mirror, true, () -> mirror = !mirror);
        ui.button(196, 70 + 5 * 22, 54, th, "Назад", false, !undo.isEmpty(), this::doUndo);
        ui.button(196, 70 + 6 * 22, 54, th, "Вернуть", false, !redo.isEmpty(), this::doRedo);
        ui.button(196, 70 + 7 * 22, 54, th, "Очистить", false, true, () -> {
            snapshot();
            Arrays.fill(px, frame * 256, frame * 256 + 256, 0);
            draftDirty = true;
        });
        palette(g);
        for (int i = 0; i < HUE.w(); i++) {
            g.fill(HUE.x() + i, HUE.y(), HUE.x() + i + 1, HUE.y() + HUE.h(), java.awt.Color.HSBtoRGB(i / (float) HUE.w(), .85f, 1f));
        }
        g.fill(212, 250, 232, 280, color);
        if (night) { // 2 px black rings like the canvas
            NightKit.ring(g, HUE.x() - 2, HUE.y() - 2, HUE.w() + 4, HUE.h() + 4, 2, NightShell.BLACK);
            NightKit.ring(g, 210, 248, 24, 34, 2, NightShell.BLACK);
        } else {
            g.outline(212, 250, 20, 30, ui.line());
        }
    }

    private void palette(GuiGraphicsExtractor g) {
        for (int i = 0; i < PALETTE.length; i++) {
            final int c = PALETTE[i];
            int x0 = 14 + (i % 16) * 12;
            int y0 = 250 + (i / 16) * 10;
            g.fill(x0, y0, x0 + 12, y0 + 10, c);
            if (c == color) {
                if (night()) NightKit.ring(g, x0, y0, 12, 10, 1, NightShell.GOLD);
                else g.outline(x0, y0, 12, 10, 0xFFFFFFFF);
            }
            ui.hit(x0, y0, 12, 10, () -> color = c);
        }
    }

    private void drawParticles(GuiGraphicsExtractor g) {
        ui.paragraph("Выбери частицу из игры. Пыль берёт цвет палитры.", 14, 50, 236, 2, ui.muted());
        for (int i = 0; i < EffectDef.VANILLA_WHITELIST.size(); i++) {
            String n = EffectDef.VANILLA_WHITELIST.get(i);
            int x = 14 + (i % 5) * 47, y = 72 + (i / 5) * 25;
            if (night()) { // selectable tile, gold ring on the chosen particle
                boolean selected = n.equals(particle);
                NightKit.tile(g, x, y, 45, 23, selected, !selected && ui.over(x, y, 45, 23), false);
                ui.center(ui.fit(n, 41), x + 45 / 2, y + 8, selected ? NightShell.GOLD : NightShell.INK);
                ui.hit(x, y, 45, 23, () -> particle = n);
            } else {
                ui.button(x, y, 45, 23, n, n.equals(particle), true, () -> particle = n);
            }
        }
        palette(g);
    }

    private void num(String field, int y, String label, int value, int min, int max, int step, String unit, IntConsumer set) {
        ui.text(label, COL, y + 4, ui.ink());
        ui.stepper(field, 326, y, 78, value, min, max, v -> step, unit, set);
    }

    private void mo(int row, int v) {
        var m = motion;
        motion = (switch (row) {
            case 0 -> new EffectDef.Motion(m.preset(), v, m.speed(), m.size(), m.height(), m.spread(), m.glow(), m.fade());
            case 1 -> new EffectDef.Motion(m.preset(), m.count(), v, m.size(), m.height(), m.spread(), m.glow(), m.fade());
            case 2 -> new EffectDef.Motion(m.preset(), m.count(), m.speed(), v, m.height(), m.spread(), m.glow(), m.fade());
            case 3 -> new EffectDef.Motion(m.preset(), m.count(), m.speed(), m.size(), v, m.spread(), m.glow(), m.fade());
            case 4 -> new EffectDef.Motion(m.preset(), m.count(), m.speed(), m.size(), m.height(), v, m.glow(), m.fade());
            case 5 -> new EffectDef.Motion(m.preset(), m.count(), m.speed(), m.size(), m.height(), m.spread(), v != 0, m.fade());
            default -> new EffectDef.Motion(m.preset(), m.count(), m.speed(), m.size(), m.height(), m.spread(), m.glow(), v != 0);
        }).clamped();
    }

    private void drawMotion() {
        int i = 0;
        for (var p : EffectDef.Preset.values()) {
            final var preset = p;
            ui.button(COL + (i % 3) * 48, 92 + (i / 3) * 18, 46, 16, p.label, p == motion.preset(), true, () -> motion = motion.with(preset));
            i++;
        }
        num("count", 132, "Количество", motion.count(), 1, 24, 1, "", v -> mo(0, v));
        num("speed", 149, "Скорость", motion.speed(), 10, 300, 10, "%", v -> mo(1, v));
        num("size", 166, "Размер", motion.size(), 20, 300, 10, "%", v -> mo(2, v));
        num("height", 183, "Высота", motion.height(), -50, 250, 10, "см", v -> mo(3, v));
        num("spread", 200, "Разброс", motion.spread(), 0, 300, 10, "%", v -> mo(4, v));
        if (kind == EffectDef.Kind.TEXTURE && frames > 1) num("fps", 217, "Кадров/с", fps, 1, 12, 1, "", v -> fps = Math.clamp(v, 1, 12));
        ui.text("Свечение", COL, 239, ui.ink());
        ui.sw(326, 236, motion.glow(), () -> mo(5, motion.glow() ? 0 : 1));
        ui.text("Затухание", COL, 257, ui.ink());
        ui.sw(326, 254, motion.fade(), () -> mo(6, motion.fade() ? 0 : 1));
        // right column under the preview
        ui.text("Звук", 414, 192, ui.ink());
        ui.button(442, 188, 112, 16, sound.label, false, true, () -> {
            var s = EffectDef.Sound.values();
            sound = s[(sound.ordinal() + 1) % s.length];
        });
        if (mode == Mode.ADMIN) {
            ui.text("Цена", 414, 211, ui.ink());
            ui.stepper("price", 442, 207, 112, price, 0, EffectDef.MAX_PRICE, v -> 5, "", v -> price = v);
            ui.text("В продаже", 414, 229, ui.ink());
            ui.sw(484, 226, sold, () -> sold = !sold);
        }
        ui.button(414, 246, 68, 16, "Из PNG", false, true, () -> openPopup(true));
        ui.button(486, 246, 68, 16, "Из файла", false, true, () -> openPopup(false));
        ui.button(414, 266, 140, 16, "Экспорт", false, true, this::export);
    }

    private void drawPopup() {
        ui.modalBox(POPUP.x(), POPUP.y(), POPUP.w(), POPUP.h());
        ui.hit(POPUP.x(), POPUP.y(), POPUP.w(), POPUP.h(), () -> { });
        ui.text(popupPng ? "Выбери PNG из папки" : "Выбери файл эффекта (.mhfx.json)", POPUP.x() + 6, POPUP.y() + 6, ui.ink());
        ui.text("config/minihub-quests-hud/effects-import", POPUP.x() + 6, POPUP.y() + 17, ui.muted());
        if (popup.isEmpty()) ui.text("Папка пуста: положи туда файл и открой снова", POPUP.x() + 6, POPUP.y() + 36, ui.warn());
        for (int i = 0; i < Math.min(popup.size(), 9); i++) {
            final Path file = popup.get(i);
            ui.button(POPUP.x() + 6, POPUP.y() + 32 + i * 18, POPUP.w() - 12, 16, file.getFileName().toString(), false, true, () -> importPath(file));
        }
    }

    private void drawExitModal() {
        if (night()) ui.dim(0xAA000000);
        ui.modalBox(EXIT_BOX.x(), EXIT_BOX.y(), EXIT_BOX.w(), EXIT_BOX.h());
        ui.hit(EXIT_BOX.x(), EXIT_BOX.y(), EXIT_BOX.w(), EXIT_BOX.h(), () -> { });
        ui.text("Выйти без сохранения?", 134, 108, 1.2f, ui.ink());
        String problem = problem();
        ui.paragraph(problem != null ? problem + ". Сохранить не получится." : "В эффекте есть несохранённые изменения.", 134, 126, 300, 2, problem != null ? ui.warn() : ui.muted());
        ui.button(134, 150, 150, 18, mode == Mode.ADMIN ? "Сохранить и выйти" : "Отправить и выйти", true, problem == null && !saving, () -> {
            exitModal = false;
            closeAfterSave = true;
            save();
        });
        ui.button(294, 150, 140, 18, "Выйти без сохранения", false, true, () -> { forceClose = true; exit(exitAll); });
        ui.button(134, 176, 300, 18, "Остаться", false, true, () -> exitModal = false);
    }

    // ---- actions ----------------------------------------------------------------------------------------------

    private void openPopup(boolean png) {
        popupPng = png;
        var files = new ArrayList<Path>();
        try {
            Files.createDirectories(EffectClient.importDir());
            try (var stream = Files.list(EffectClient.importDir())) {
                stream.filter(p -> png ? p.toString().toLowerCase().endsWith(".png") : p.toString().toLowerCase().endsWith(".json"))
                    .sorted().limit(9).forEach(files::add);
            }
        } catch (IOException failure) { message = "Не удалось открыть папку импорта"; messageBad = true; }
        popup = files;
    }

    private void importPath(Path file) {
        try {
            if (popupPng) {
                var raw = EffectPng.decodeRaw(Files.readAllBytes(file), 262144, 256);
                var strip = raw.width() == 16 && raw.height() % 16 == 0 && raw.height() <= 64
                    ? new EffectPng.Strip(raw.height() / 16, raw.argb()) : EffectPng.fit(raw);
                kind = EffectDef.Kind.TEXTURE;
                loadStrip(strip);
                message = "PNG загружен: кадров " + strip.frames();
            } else {
                var loaded = EffectFile.read(Files.readString(file, StandardCharsets.UTF_8));
                var d = loaded.def();
                name = d.name();
                kind = d.kind();
                particle = d.particle().isEmpty() ? particle : d.particle();
                motion = d.motion();
                sound = d.sound();
                fps = d.fps();
                if (kind == EffectDef.Kind.TEXTURE) loadStrip(EffectPng.decode(loaded.png()));
                message = "Файл загружен";
            }
            messageBad = false;
        } catch (IOException | RuntimeException failure) {
            message = failure.getMessage() == null ? "Не удалось прочитать файл" : failure.getMessage();
            messageBad = true;
        }
        popup = null;
    }

    private void export() {
        try {
            Files.createDirectories(EffectClient.exportDir());
            String safe = name.replaceAll("[^\\p{L}\\p{N}]+", "_");
            if (safe.isBlank()) safe = "effect";
            var file = EffectClient.exportDir().resolve(safe + ".mhfx.json");
            byte[] png = kind == EffectDef.Kind.TEXTURE ? EffectPng.encode(strip()) : new byte[0];
            Files.writeString(file, EffectFile.write(def(), png), StandardCharsets.UTF_8);
            message = "Сохранено: config/minihub-quests-hud/effects-export/" + file.getFileName();
            messageBad = false;
        } catch (IOException failure) { message = "Не удалось записать файл"; messageBad = true; }
    }

    private void save() {
        ui.commitFocus();
        if (saving) return;
        String problem = problem();
        if (problem != null) { message = problem; messageBad = true; closeAfterSave = false; return; }
        var def = def();
        byte[] png = new byte[0];
        if (kind == EffectDef.Kind.TEXTURE) {
            png = EffectPng.encode(strip());
            if (png.length > EffectPng.MAX_BYTES) {
                message = "Рисунок слишком сложный (больше 6 КБ): упрости цвета";
                messageBad = true;
                closeAfterSave = false;
                return;
            }
        }
        pendingSnap = capture();
        if (mode == Mode.ADMIN) {
            var known = new HashSet<String>();
            var admin = EffectClient.admin;
            if (admin != null) for (var c : admin.customs()) known.add(c.id());
            knownIds = known;
            sentName = def.name();
            awaitId = id.isEmpty();
            saving = true;
            sentAt = System.nanoTime();
            EffectClient.send(new EffectWire.AdminEdit(EffectWire.Action.SAVE, id, def, png, "", 0, false));
            message = "Отправлено на сервер...";
            messageBad = false;
        } else if (ClientPlayNetworking.canSend(EffectWire.Submit.TYPE)) {
            saving = true;
            sentAt = System.nanoTime();
            ClientPlayNetworking.send(new EffectWire.Submit(def, png));
            message = "Отправка...";
            messageBad = false;
        } else {
            message = "Сервер не принимает заявки";
            messageBad = true;
            closeAfterSave = false;
        }
    }

    // ---- input ------------------------------------------------------------------------------------------------

    @Override
    protected boolean blocks(double x, double y) {
        if (exitModal) return !EXIT_BOX.contains(x, y);
        if (popup != null) {
            if (!POPUP.contains(x, y)) popup = null;
            return !POPUP.contains(x, y);
        }
        return false;
    }

    @Override
    protected boolean click(double x, double y, int button) {
        if (exitModal || popup != null || button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (kind == EffectDef.Kind.TEXTURE && HUE.contains(x, y)) {
            color = java.awt.Color.HSBtoRGB((float) ((x - HUE.x()) / HUE.w()), .85f, 1f) | 0xFF000000;
            return true;
        }
        if (kind == EffectDef.Kind.TEXTURE && CANVAS.contains(x, y)) {
            int cx = (int) ((x - CANVAS.x()) / CELL);
            int cy = (int) ((y - CANVAS.y()) / CELL);
            switch (tool) {
                case PICK -> { int c = at(frame, cx, cy); if ((c >>> 24) != 0) color = c | 0xFF000000; tool = Tool.PENCIL; }
                case FILL -> { snapshot(); flood(cx, cy); }
                default -> { snapshot(); stroking = true; paint(cx, cy); }
            }
            return true;
        }
        return false;
    }

    @Override
    protected boolean dragged(double x, double y) {
        if (!stroking || !CANVAS.contains(x, y)) return false;
        paint((int) ((x - CANVAS.x()) / CELL), (int) ((y - CANVAS.y()) / CELL));
        return true;
    }

    @Override
    protected boolean released(double x, double y) {
        boolean was = stroking;
        stroking = false;
        return was;
    }

    @Override
    protected boolean key(KeyEvent event) {
        int key = event.key();
        boolean ctrl = event.hasControlDown();
        if (ctrl && key == InputConstants.KEY_S) {
            if (!exitModal && popup == null) { ui.commitFocus(); save(); }
            return true;
        }
        if (ui.focused()) {
            if (key == InputConstants.KEY_ESCAPE) ui.cancelFocus();
            else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) ui.enter();
            else if (key == InputConstants.KEY_BACKSPACE) ui.backspace();
            return true;
        }
        if (exitModal || popup != null) {
            if (key == InputConstants.KEY_ESCAPE) { exitModal = false; popup = null; }
            return true;
        }
        if (ctrl && key == InputConstants.KEY_Z) { doUndo(); return true; }
        if (ctrl && key == InputConstants.KEY_Y) { doRedo(); return true; }
        return false;
    }
}
