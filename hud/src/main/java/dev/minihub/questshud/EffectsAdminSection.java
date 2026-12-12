package dev.minihub.questshud;

import dev.minihub.questwire.EffectDef;
import dev.minihub.questwire.EffectWire;
import dev.minihub.questwire.JournalState;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * «Эффекты» section of the operator panel, laid out like «Цены»: search and a group selector, a scrolling list with
 * animated thumbnails, a detail box on the right. Prices and the sale switch are staged in the panel draft and saved
 * with its bottom bar: built-in effects are ordinary shop products there, custom ones live in {@link AdminDraft#fx}.
 * Requests, copy, delete and the editor act at once.
 */
final class EffectsAdminSection implements EffectClient.Listener {
    static final String TAB_ID = "EFFECTS";
    static final String NAME = "Эффекты";
    static final String TITLE = NAME;
    private static final long SENT_MS = 8000;

    private record Item(String id, String name, int price, boolean sold, boolean changed, EffectDef def, AdminDraft.Product product) {
        boolean custom() { return def != null; }
    }

    private record Sent(int price, boolean sold, long at) {}

    private final Screen host;
    private final Supplier<AdminDraft> draft;
    private final Supplier<AdminDraft> saved;
    private final Consumer<Runnable> change;
    /** Values already sent for custom effects and not yet echoed back by the server. */
    private final Map<String, Sent> sent = new HashMap<>();
    private boolean shown;
    private int group;
    private int scroll;
    private String search = "";
    private String sel = "";
    private String reason = "";
    private String confirm = "";
    private String message = "";

    EffectsAdminSection(Screen host, Supplier<AdminDraft> draft, Supplier<AdminDraft> saved, Consumer<Runnable> change) {
        this.host = host;
        this.draft = draft;
        this.saved = saved;
        this.change = change;
    }

    static PullTabs.Tab tab() {
        return new PullTabs.Tab(TAB_ID, PullTabs.hasIcon("effects") ? "effects" : "shop", NAME, false);
    }

    boolean open() { return shown; }

    boolean modal() { return !confirm.isEmpty(); }

    void dismiss() { confirm = ""; }

    void show() {
        shown = true;
        EffectClient.listener = this;
        if (ClientPlayNetworking.canSend(EffectWire.AdminRequest.TYPE)) ClientPlayNetworking.send(new EffectWire.AdminRequest());
    }

    void close() {
        shown = false;
        confirm = "";
        onClose();
    }

    void onClose() { if (EffectClient.listener == this) EffectClient.listener = null; }

    String message() { return message; }

    @Override
    public void onResult(String code, String text) { if (code.equals("admin")) message = text; }

    // ---------------------------------------------------------------- data

    private static AdminDraft.Product product(AdminDraft d, String id) {
        for (var p : d.products) if (p.id.equals(id)) return p;
        return null;
    }

    private EffectDef custom(String id) {
        var state = EffectClient.admin;
        if (state == null) return null;
        for (var d : state.customs()) if (d.id().equals(id)) return d;
        return null;
    }

    /** What the server (or our last send) says about a custom effect. */
    private AdminDraft.Fx baseline(EffectDef def) {
        var fx = new AdminDraft.Fx();
        var s = sent.get(def.id());
        fx.price = s != null ? s.price() : def.price();
        fx.sold = s != null ? s.sold() : def.sold();
        return fx;
    }

    private void purgeSent() {
        long now = System.currentTimeMillis();
        sent.entrySet().removeIf(e -> {
            var def = custom(e.getKey());
            return def == null || now - e.getValue().at() > SENT_MS
                || (def.price() == e.getValue().price() && def.sold() == e.getValue().sold());
        });
    }

    private boolean fits(String name) {
        return search.isEmpty() || name.toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT));
    }

    private List<Item> items() {
        var list = new ArrayList<Item>();
        var state = EffectClient.admin;
        if (state == null) return list;
        var d = draft.get();
        var base = saved.get();
        if (group == 0 || group == 1) {
            for (var b : state.builtins()) {
                var p = product(d, b.id());
                if (p == null || !fits(p.name)) continue;
                var old = product(base, b.id());
                list.add(new Item(p.id, p.name, p.price, p.on, old == null || old.price != p.price || old.on != p.on, null, p));
            }
        }
        if (group == 0 || group == 2) {
            for (var def : state.customs()) {
                if (!fits(def.name())) continue;
                var e = d.fx.get(def.id());
                var b = baseline(def);
                list.add(new Item(def.id(), def.name(), e != null ? e.price : b.price, e != null ? e.sold : b.sold, e != null, def, null));
            }
        }
        return list;
    }

    private List<EffectWire.Pending> pending() {
        var out = new ArrayList<EffectWire.Pending>();
        var state = EffectClient.admin;
        if (state == null) return out;
        for (var p : state.pending()) if (fits(p.def().name()) || fits(p.author())) out.add(p);
        return out;
    }

    /** Sends the staged custom-effect edits and clears them from the draft. */
    void flush(AdminDraft d) {
        long now = System.currentTimeMillis();
        for (var e : d.fx.entrySet()) {
            var def = custom(e.getKey());
            if (def == null) continue;
            var v = e.getValue();
            if (v.price != def.price()) EffectClient.send(new EffectWire.AdminEdit(EffectWire.Action.SET_PRICE, def.id(), null, new byte[0], "", v.price, v.sold));
            if (v.sold != def.sold()) EffectClient.send(new EffectWire.AdminEdit(EffectWire.Action.SET_SOLD, def.id(), null, new byte[0], "", v.price, v.sold));
            sent.put(def.id(), new Sent(v.price, v.sold, now));
        }
        d.fx.clear();
    }

    private void stage(Item it, int price, boolean sold) {
        change.accept(() -> {
            var d = draft.get();
            var b = baseline(it.def());
            if (b.price == price && b.sold == sold) d.fx.remove(it.id());
            else {
                var e = d.fx.computeIfAbsent(it.id(), k -> new AdminDraft.Fx());
                e.price = price;
                e.sold = sold;
            }
        });
    }

    private void setPrice(Item it, int price) {
        if (it.custom()) stage(it, price, it.sold());
        else change.accept(() -> product(draft.get(), it.id()).price = price);
    }

    private void setSold(Item it, boolean sold) {
        if (it.custom()) stage(it, it.price(), sold);
        else change.accept(() -> product(draft.get(), it.id()).on = sold);
    }

    private void revert(Item it) {
        if (it.custom()) change.accept(() -> draft.get().fx.remove(it.id()));
        else {
            var old = product(saved.get(), it.id());
            if (old != null) change.accept(() -> {
                var p = product(draft.get(), it.id());
                p.price = old.price;
                p.on = old.on;
            });
        }
    }

    // ---------------------------------------------------------------- drawing

    private void editor(EffectDef def, byte[] png) {
        Minecraft.getInstance().gui.setScreen(new EffectEditorScreen(host, EffectEditorScreen.Mode.ADMIN, def, png));
    }

    private void thumb(AdminUi ui, EffectDef d, int x, int y, int size) {
        ui.g.fill(x, y, x + size, y + size, WindowArt.night() ? NightShell.NIGHT_BG : 0xFF2C2724);
        if (d.kind() == EffectDef.Kind.TEXTURE) {
            var tex = EffectClient.texture(d.hash());
            if (tex == null) return;
            int frames = Math.max(1, d.frames());
            int f = (int) (EffectPreview.now() * d.fps() / 20) % frames;
            ui.g.blit(tex, x, y, x + size, y + size, 0f, 1f, f / (float) frames, (f + 1) / (float) frames);
        } else {
            int rgb = d.rgb() >= 0 ? d.rgb() : 0xFFD866;
            int c = x + size / 2, m = y + size / 2, r = Math.max(1, size / 6);
            ui.g.fill(c - r, m - r, c + r, m + r, 0xFF000000 | rgb);
        }
    }

    private void bigPreview(AdminUi ui, EffectDef def) {
        EffectPreview.draw(ui.g, def, def.kind() == EffectDef.Kind.TEXTURE ? EffectClient.texture(def.hash()) : null, 250, 58, 96, 76, EffectPreview.now());
    }

    private static String describe(EffectDef d) {
        return d.kind() == EffectDef.Kind.TEXTURE
            ? "Рисунок, кадров: " + d.frames() + ", " + d.fps() + " к/с." : "Частица игры «" + d.particle() + "».";
    }

    void draw(AdminUi ui) {
        if (EffectClient.listener != this) EffectClient.listener = this;
        var state = EffectClient.admin;
        purgeSent();
        int customs = state == null ? 0 : state.customs().size();
        int pendingTotal = state == null ? 0 : state.pending().size();
        ui.textField("fx-search", 12, 50, 222, search, "Поиск эффекта", 30, text -> { search = text.strip(); scroll = 0; });
        String[] labels = {"Все", "Встроенные", "Свои", "Заявки " + pendingTotal};
        int cx = 12;
        for (int i = 0; i < labels.length; i++) {
            final int g = i;
            cx += ui.chip(cx, 69, labels[i], group == i, () -> { group = g; scroll = 0; sel = ""; });
        }
        if (state == null) {
            ui.text("Загрузка списка...", 20, 100, ui.muted());
            return;
        }
        ui.button(12, 240, 106, 16, "Новый", false, customs < EffectDef.MAX_CUSTOM, () -> editor(null, null));
        ui.button(124, 240, 106, 16, "Из файла", false, customs < EffectDef.MAX_CUSTOM, () -> {
            message = "Открой «Из файла» в редакторе";
            editor(null, null);
        });
        ui.text("Свои эффекты: " + customs + " из " + EffectDef.MAX_CUSTOM, 16, 262, ui.muted());
        if (!message.isEmpty()) ui.paragraph(message, 16, 274, 214, 2, ui.muted());
        if (group == 3) drawRequests(ui);
        else drawItems(ui);
    }

    private void drawItems(AdminUi ui) {
        var list = items();
        scroll = ui.scrollList(12, 86, 218, 144, list.size(), 24, scroll, v -> scroll = v);
        if (list.stream().noneMatch(i -> i.id().equals(sel))) sel = list.isEmpty() ? "" : list.getFirst().id();
        for (int r = 0; r < 6; r++) {
            int index = scroll + r;
            if (index >= list.size()) break;
            var it = list.get(index);
            int y = 86 + r * 24;
            ui.rowFrame(12, y, 218, 23, it.id().equals(sel), !it.sold(), () -> sel = it.id());
            if (it.custom()) thumb(ui, it.def(), 15, y + 3, 17);
            else JournalScreen.shopArt(ui.g, it.id(), it.product().icon.isBlank() ? "minecraft:paper" : it.product().icon, 15, y + 3, 17);
            ui.text(ui.fit(ui.shown(it.name(), it.changed()), 112), 36, y + 7, it.sold() ? ui.ink() : ui.muted());
            String price = Integer.toString(it.price());
            ui.text(price, 192 - ui.font.width(price), y + 7, it.sold() ? ui.ink() : ui.muted());
            JournalScreen.coin(ui.g, 194, y + 7);
            ui.checkbox(214, y + 5, it.sold(), () -> setSold(it, !it.sold()));
        }
        if (list.isEmpty()) ui.text(search.isEmpty() ? "Здесь пока пусто" : "Ничего не найдено", 20, 100, ui.muted());
        var cur = list.stream().filter(i -> i.id().equals(sel)).findFirst().orElse(null);
        ui.box(240, 50, 315, 238);
        if (cur == null) return;
        drawDetail(ui, cur);
    }

    private void drawDetail(AdminUi ui, Item it) {
        if (it.custom()) bigPreview(ui, it.def());
        else {
            ui.g.fill(250, 58, 346, 134, WindowArt.night() ? NightShell.NIGHT_BG : 0xFF2C2724);
            JournalScreen.shopArt(ui.g, it.id(), it.product().icon.isBlank() ? "minecraft:paper" : it.product().icon, 274, 72, 48);
        }
        ui.text(ui.fit(it.name(), 190), 354, 60, 1.3f, ui.ink());
        String kind = it.custom() ? "Свой эффект" + (it.def().author().isEmpty() ? "" : ", автор " + it.def().author()) : "Встроенный эффект";
        ui.text(ui.fit(kind, 195), 354, 78, it.sold() ? ui.accent() : ui.warn());
        ui.paragraph(it.custom() ? describe(it.def()) : it.product().desc, 354, 92, 192, 4, ui.muted());
        ui.g.fill(250, 140, 545, 141, ui.line());
        ui.text("В продаже", 250, 152, ui.ink());
        ui.sw(480, 149, it.sold(), () -> setSold(it, !it.sold()));
        ui.text("Цена", 250, 178, ui.ink());
        int max = it.custom() ? EffectDef.MAX_PRICE : JournalState.COIN_LIMIT;
        ui.stepper("fx-price", 410, 174, 135, it.price(), 0, max, v -> it.custom() && v >= 500 ? (v >= 5000 ? 500 : 50) : 5, "монет", v -> setPrice(it, v));
        if (it.custom()) {
            ui.button(250, 202, 98, 18, "Править", false, true, () -> edit(it.def()));
            ui.button(352, 202, 98, 18, "Копия", false, true, () -> EffectClient.send(EffectClient.edit(EffectWire.Action.COPY, it.id())));
            ui.button(454, 202, 91, 18, "Удалить", false, true, () -> confirm = it.id());
        } else {
            ui.button(250, 202, 98, 18, "Копия", false, true, () -> EffectClient.send(EffectClient.edit(EffectWire.Action.COPY, it.id())));
        }
        if (it.changed()) {
            ui.text(ui.fit(wasText(it), 175), 250, 236, ui.accent());
            ui.button(430, 232, 115, 16, "Вернуть как было", false, true, () -> revert(it));
        }
        ui.paragraph("Цена и «В продаже» применяются кнопкой «Сохранить». Шаг цены 5, с Shift 50.", 250, 264, 295, 2, ui.muted());
    }

    private String wasText(Item it) {
        int price;
        boolean sold;
        if (it.custom()) {
            var b = baseline(it.def());
            price = b.price;
            sold = b.sold;
        } else {
            var old = product(saved.get(), it.id());
            if (old == null) return "";
            price = old.price;
            sold = old.on;
        }
        return "Было: " + price + " монет, " + (sold ? "в продаже" : "снят") + ".";
    }

    private void drawRequests(AdminUi ui) {
        var list = pending();
        scroll = ui.scrollList(12, 86, 218, 144, list.size(), 24, scroll, v -> scroll = v);
        if (list.stream().noneMatch(p -> p.pid().equals(sel))) sel = list.isEmpty() ? "" : list.getFirst().pid();
        for (int r = 0; r < 6; r++) {
            int index = scroll + r;
            if (index >= list.size()) break;
            var p = list.get(index);
            int y = 86 + r * 24;
            ui.rowFrame(12, y, 218, 23, p.pid().equals(sel), false, () -> sel = p.pid());
            thumb(ui, p.def(), 15, y + 3, 17);
            ui.text(ui.fit(p.def().name(), 170), 36, y + 3, ui.ink());
            ui.text(ui.fit(p.author() + ", " + p.ageMinutes() + " мин назад", 170), 36, y + 13, ui.muted());
        }
        if (list.isEmpty()) ui.text(search.isEmpty() ? "Заявок нет" : "Ничего не найдено", 20, 100, ui.muted());
        ui.box(240, 50, 315, 238);
        var cur = list.stream().filter(p -> p.pid().equals(sel)).findFirst().orElse(null);
        if (cur == null) return;
        bigPreview(ui, cur.def());
        ui.text(ui.fit(cur.def().name(), 190), 354, 60, 1.3f, ui.ink());
        ui.text(ui.fit("Автор: " + cur.author(), 195), 354, 78, ui.accent());
        ui.text(cur.ageMinutes() + " мин назад", 354, 90, ui.muted());
        ui.paragraph(describe(cur.def()), 354, 104, 192, 3, ui.muted());
        ui.g.fill(250, 140, 545, 141, ui.line());
        ui.text("Причина отказа (по желанию)", 250, 150, ui.ink());
        ui.textField("fx-reason", 250, 162, 295, reason, "Игрок увидит её в ответе", 80, text -> reason = text);
        ui.button(250, 186, 142, 20, "Одобрить", true, true, () -> EffectClient.send(EffectClient.edit(EffectWire.Action.APPROVE, cur.pid())));
        ui.button(403, 186, 142, 20, "Отклонить", false, true, () -> {
            EffectClient.send(new EffectWire.AdminEdit(EffectWire.Action.REJECT, cur.pid(), null, new byte[0], reason, 0, false));
            reason = "";
        });
        ui.paragraph("Заявки решаются сразу, без кнопки «Сохранить».", 250, 264, 295, 2, ui.muted());
    }

    void drawModal(AdminUi ui) {
        if (confirm.isEmpty()) return;
        var def = custom(confirm);
        if (def == null) {
            confirm = "";
            return;
        }
        ui.hit(-50, -50, 668, 500, () -> { });
        ui.dim(0xAA000000);
        ui.modalBox(130, 100, 308, 96);
        ui.text("Удалить эффект «" + ui.fit(def.name(), 150) + "»?", 144, 110, 1.2f, ui.ink());
        ui.text("Он исчезнет из магазина у всех. Отменить нельзя.", 144, 130, ui.muted());
        ui.button(144, 168, 130, 18, "Удалить", true, true, () -> {
            EffectClient.send(EffectClient.edit(EffectWire.Action.DELETE, confirm));
            draft.get().fx.remove(confirm);
            sent.remove(confirm);
            confirm = "";
        });
        ui.button(294, 168, 130, 18, "Отмена", false, true, () -> confirm = "");
    }

    private void edit(EffectDef def) {
        byte[] png = new byte[0];
        if (def.kind() == EffectDef.Kind.TEXTURE) {
            try {
                png = Files.readAllBytes(EffectClient.cacheDir().resolve(def.hash() + ".png"));
            } catch (IOException failure) {
                EffectClient.texture(def.hash());
                message = "Рисунок ещё загружается, нажми ещё раз";
                return;
            }
        }
        editor(def, png);
    }
}
