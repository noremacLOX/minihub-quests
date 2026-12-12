package dev.minihub.questshud;

import com.google.gson.Gson;
import dev.minihub.questwire.AdminWire;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Everything the operator panel edits, copied from the server state. The panel changes this draft freely; the unsaved
 * bar compares it with the last state the server sent, and saving turns the difference into the existing edit
 * payloads, one after the other (the plan is recomputed after every answer of the server).
 */
final class AdminDraft {
    private static final Gson GSON = new Gson();
    private static int sequence;

    static final class Quest { String id, name, desc, icon; int reward; boolean on; }

    static final class Product {
        String id, name, desc, icon, category, param = "";
        int price, limitPlayer, limitRound, seconds, witches;
        long min, max;
        boolean on, settings;
    }

    static final class Fx { int price; boolean sold; }

    static final class Reward { String id, name; int value; boolean on; }

    static final class Effect { String effect; int level = 1; long min, max; int seconds, witches; }

    static final class Ev { String id = "", title = ""; boolean on = true; int chance, seconds = 60; List<Effect> effects = new ArrayList<>(); }

    static final class Template { String id = "", title = ""; List<Ev> events = new ArrayList<>(); }

    boolean chaos, scan, eventsOn;
    int delay = 5, mode, interval = AdminWire.DEFAULT_EVENT_INTERVAL;
    String activeTemplate = "";
    List<Quest> quests = new ArrayList<>();
    List<Product> products = new ArrayList<>();
    List<Reward> rewards = new ArrayList<>();
    /** Staged price/sale edits of custom effects (id to values); built-in effects are ordinary products. */
    java.util.Map<String, Fx> fx = new java.util.LinkedHashMap<>();
    List<Template> templates = new ArrayList<>();
    boolean limitsKnown;

    static final String EFFECTS_CATEGORY = "Эффекты";

    static String newId() { return "new-" + ++sequence; }

    static boolean isNew(String id) { return id == null || id.isEmpty() || id.startsWith("new-"); }

    static AdminDraft from(AdminWire.State state, AdminWire.RulesState rules) {
        var d = new AdminDraft();
        d.limitsKnown = rules != null;
        d.delay = rules == null ? 5 : rules.teleportSeconds();
        for (var row : state.rows()) {
            switch (row.kind()) {
                case GENERAL -> {
                    switch (row.id()) {
                        case "chaos" -> d.chaos = row.enabled();
                        case "scan" -> d.scan = row.enabled();
                        case "events" -> d.eventsOn = row.enabled();
                        // the old «Одинаковые для всех» (2) is the same as the shared race for the operator
                        case "quest_mode" -> d.mode = row.value() == 2 ? 0 : row.value();
                        case "event_interval" -> d.interval = row.value();
                        default -> { }
                    }
                }
                case QUEST -> {
                    var q = new Quest();
                    q.id = row.id(); q.name = row.title(); q.desc = row.description(); q.icon = row.icon();
                    q.reward = row.value(); q.on = row.enabled();
                    d.quests.add(q);
                }
                case PRODUCT -> {
                    var p = new Product();
                    p.id = row.id(); p.name = row.title(); p.desc = row.description(); p.icon = row.icon();
                    p.category = row.category().endsWith(AdminWire.DISABLED_CATEGORY_SUFFIX)
                        ? row.category().substring(0, row.category().length() - AdminWire.DISABLED_CATEGORY_SUFFIX.length()) : row.category();
                    p.price = row.value(); p.on = row.enabled();
                    var limits = rules == null ? null : rules.purchaseLimits().get(row.id());
                    if (limits != null) { p.limitPlayer = limits.player(); p.limitRound = limits.round(); }
                    var settings = row.shopSettings();
                    if (settings != null) {
                        p.settings = true;
                        p.min = settings.minDistance(); p.max = settings.maxDistance();
                        p.seconds = settings.durationSeconds(); p.witches = settings.witches();
                        p.param = switch (row.id()) {
                            case "scatter", "scatter_short", "gather" -> "dist";
                            case "craft_lock", "furnace_lock" -> "dur";
                            case "witches" -> "wit";
                            default -> "";
                        };
                    }
                    d.products.add(p);
                }
                case PODIUM -> {
                    var r = new Reward();
                    r.id = row.id(); r.name = row.title(); r.value = row.value(); r.on = row.enabled();
                    d.rewards.add(r);
                }
                default -> { }
            }
        }
        d.activeTemplate = state.activeTemplate();
        for (var template : state.templates()) {
            var t = new Template();
            t.id = template.id(); t.title = template.title();
            for (var event : template.events()) {
                var e = new Ev();
                e.id = event.id(); e.title = event.title(); e.on = event.enabled(); e.chance = event.chance(); e.seconds = event.duration();
                for (var fx : event.effects()) {
                    var f = new Effect();
                    f.effect = fx.effect().name(); f.level = fx.level(); f.min = fx.minDistance(); f.max = fx.maxDistance();
                    f.seconds = fx.duration(); f.witches = fx.witches();
                    e.effects.add(f);
                }
                t.events.add(e);
            }
            d.templates.add(t);
        }
        return d;
    }

    AdminDraft copy() { return GSON.fromJson(GSON.toJson(this), AdminDraft.class); }

    String json() { return GSON.toJson(this); }

    boolean same(AdminDraft other) { return json().equals(other.json()); }

    private static String j(Object o) { return GSON.toJson(o); }

    Template template(String id) { return templates.stream().filter(t -> t.id.equals(id)).findFirst().orElse(null); }

    static AdminWire.Effect kindOf(Effect e) { return AdminWire.Effect.valueOf(e.effect); }

    // ---- what changed, per section: 0 general, 1 quests, 2 prices, 3 events, 4 rewards ----

    int changes(AdminDraft saved, int section) {
        int n = 0;
        switch (section) {
            case 0 -> {
                if (chaos != saved.chaos) n++;
                if (scan != saved.scan) n++;
                if (eventsOn != saved.eventsOn) n++;
                if (delay != saved.delay) n++;
                if (mode != saved.mode) n++;
            }
            case 1 -> {
                for (int i = 0; i < quests.size(); i++) if (i >= saved.quests.size() || !j(quests.get(i)).equals(j(saved.quests.get(i)))) n++;
            }
            case 2 -> {
                for (int i = 0; i < products.size(); i++) if (!products.get(i).category.equals(EFFECTS_CATEGORY) && (i >= saved.products.size() || !j(products.get(i)).equals(j(saved.products.get(i))))) n++;
            }
            case 3 -> {
                if (interval != saved.interval) n++;
                if (!activeTemplate.equals(saved.activeTemplate)) n++;
                for (var t : templates) {
                    var old = saved.template(t.id);
                    if (old == null) { n += 1 + t.events.size(); continue; }
                    if (!old.title.equals(t.title)) n++;
                    for (var e : t.events) {
                        var oe = old.events.stream().filter(x -> x.id.equals(e.id)).findFirst().orElse(null);
                        if (oe == null || !j(e).equals(j(oe))) n++;
                    }
                    for (var oe : old.events) if (t.events.stream().noneMatch(e -> e.id.equals(oe.id))) n++;
                    if (n == 0 && !orderOf(t).equals(orderOf(old))) n++;
                }
                for (var old : saved.templates) if (template(old.id) == null) n++;
            }
            case 5 -> {
                n += fx.size();
                for (int i = 0; i < products.size(); i++) if (products.get(i).category.equals(EFFECTS_CATEGORY) && (i >= saved.products.size() || !j(products.get(i)).equals(j(saved.products.get(i))))) n++;
            }
            default -> {
                for (int i = 0; i < rewards.size(); i++) if (i >= saved.rewards.size() || !j(rewards.get(i)).equals(j(saved.rewards.get(i)))) n++;
            }
        }
        return n;
    }

    /** Why the draft cannot be saved right now, or null. */
    String problem() {
        if (quests.stream().filter(q -> q.on).count() < 9) return "Включённых квестов меньше 9";
        for (var t : templates) {
            int sum = t.events.stream().filter(e -> e.on).mapToInt(e -> e.chance).sum();
            if (sum > 100) return "Шаблон «" + t.title + "»: сумма шансов " + sum + "% больше 100";
            for (var e : t.events) {
                if (e.title.isBlank()) return "У ивента нет названия";
                if (e.effects.isEmpty()) return "Ивент «" + e.title + "» без эффектов";
            }
        }
        return null;
    }

    // ---- saving ----

    /** One request. {@code make} gets the newest server state (to read ids of things created by earlier steps). */
    record Step(String what, Function<AdminWire.State, CustomPacketPayload> make) {}

    /**
     * Turns ids of new things into the ids the server gave them, matching by title. Calls {@code renamed(old, new)}
     * for every id that changed so that the panel can keep its selection.
     */
    void reconcile(AdminDraft saved, BiConsumer<String, String> renamed) {
        for (var t : templates) {
            if (isNew(t.id)) {
                var match = saved.templates.stream().filter(s -> s.title.equals(t.title) && template(s.id) == null).findFirst().orElse(null);
                if (match != null) {
                    renamed.accept(t.id, match.id);
                    if (activeTemplate.equals(t.id)) activeTemplate = match.id;
                    t.id = match.id;
                }
            }
            var old = saved.template(t.id);
            if (old == null) continue;
            for (var e : t.events) {
                if (!isNew(e.id)) continue;
                var match = old.events.stream().filter(s -> s.title.equals(e.title) && t.events.stream().noneMatch(x -> x.id.equals(s.id))).findFirst().orElse(null);
                if (match != null) {
                    renamed.accept(e.id, match.id);
                    e.id = match.id;
                }
            }
        }
    }

    /** The requests that bring the server from {@code saved} to this draft, in an order the server's rules accept. */
    List<Step> plan(AdminDraft saved) {
        var steps = new ArrayList<Step>();
        var general = AdminWire.Kind.GENERAL;
        if (chaos != saved.chaos) steps.add(edit("Переполох", general, "chaos", chaos, 0));
        if (scan != saved.scan) steps.add(edit("Разведка", general, "scan", scan, 0));
        if (saved.limitsKnown && delay != saved.delay) steps.add(edit("Задержка телепорта", general, "teleport_warning", true, delay));
        if (mode != saved.mode) steps.add(edit("Режим квестов", general, "quest_mode", true, mode == 3 ? 3 : mode));
        // quests being switched on go first so that the minimum of nine holds at every step
        for (int pass = 0; pass < 2; pass++) {
            for (var q : quests) {
                var old = saved.quests.stream().filter(x -> x.id.equals(q.id)).findFirst().orElse(null);
                if (old == null || (old.on == q.on && old.reward == q.reward)) continue;
                boolean raising = q.on;
                if ((pass == 0) == raising) steps.add(edit("Квест «" + q.name + "»", AdminWire.Kind.QUEST, q.id, q.on, q.reward));
            }
        }
        for (var p : products) {
            var old = saved.products.stream().filter(x -> x.id.equals(p.id)).findFirst().orElse(null);
            if (old == null || j(old).equals(j(p))) continue;
            steps.add(new Step("Цена «" + p.name + "»", state -> new AdminWire.ProductEdit(p.id, p.on, p.price,
                new AdminWire.PurchaseLimits(p.limitPlayer, p.limitRound), settings(p))));
        }
        for (var r : rewards) {
            var old = saved.rewards.stream().filter(x -> x.id.equals(r.id)).findFirst().orElse(null);
            if (old != null && (old.on != r.on || old.value != r.value)) steps.add(edit(r.name, AdminWire.Kind.PODIUM, r.id, r.on, r.value));
        }
        eventSteps(saved, steps);
        if (eventsOn != saved.eventsOn) steps.add(edit("Ивенты", general, "events", eventsOn, 0));
        if (interval != saved.interval) steps.add(edit("Интервал ивентов", general, "event_interval", true, interval));
        return steps;
    }

    private static Step edit(String what, AdminWire.Kind kind, String id, boolean enabled, int value) {
        return new Step(what, state -> new AdminWire.Edit(kind, id, enabled, value));
    }

    private static AdminWire.ShopSettings settings(Product p) {
        if (!p.settings || p.param.isEmpty()) return null;
        return new AdminWire.ShopSettings(p.min, p.max, p.seconds, p.witches);
    }

    static AdminWire.Event event(Ev e) {
        var effects = new ArrayList<AdminWire.EventEffect>();
        for (var f : e.effects) {
            effects.add(new AdminWire.EventEffect(kindOf(f), f.level, f.min, f.max, f.seconds, f.witches));
        }
        return new AdminWire.Event(isNew(e.id) ? "" : e.id, e.title.strip(), e.on, e.chance, e.seconds, effects);
    }

    private static List<String> orderOf(Template t) {
        var ids = new ArrayList<String>();
        for (var e : t.events) ids.add(e.id);
        return ids;
    }

    private void eventSteps(AdminDraft saved, List<Step> steps) {
        for (var t : templates) {
            var old = saved.template(t.id);
            if (old == null) {
                steps.add(new Step("Шаблон «" + t.title + "»", state -> new AdminWire.TemplateEdit(AdminWire.TemplateAction.CREATE, "", t.title.strip())));
                return; // everything else of this template waits for the id from the server
            }
            if (!old.title.equals(t.title)) steps.add(new Step("Название шаблона", state -> new AdminWire.TemplateEdit(AdminWire.TemplateAction.RENAME, t.id, t.title.strip())));
        }
        var lowering = new ArrayList<Step>();
        var raising = new ArrayList<Step>();
        var creates = new ArrayList<Step>();
        for (var t : templates) {
            var old = saved.template(t.id);
            for (var oe : old.events) {
                if (t.events.stream().noneMatch(e -> e.id.equals(oe.id))) {
                    steps.add(new Step("Удалить ивент «" + oe.title + "»", state -> new AdminWire.EventEdit(t.id, event(oe), true)));
                }
            }
            for (var e : t.events) {
                var oe = old.events.stream().filter(x -> x.id.equals(e.id)).findFirst().orElse(null);
                if (oe == null) {
                    creates.add(new Step("Новый ивент «" + e.title + "»", state -> new AdminWire.EventEdit(t.id, event(e), false)));
                } else if (!j(e).equals(j(oe))) {
                    var step = new Step("Ивент «" + e.title + "»", state -> new AdminWire.EventEdit(t.id, event(e), false));
                    int before = oe.on ? oe.chance : 0, now = e.on ? e.chance : 0;
                    (now <= before ? lowering : raising).add(step);
                }
            }
        }
        steps.addAll(lowering);
        steps.addAll(raising);
        steps.addAll(creates);
        if (!creates.isEmpty()) return;
        for (var t : templates) {
            var old = saved.template(t.id);
            if (old != null && !orderOf(t).equals(orderOf(old)) && t.events.size() == old.events.size()
                    && t.events.stream().noneMatch(e -> isNew(e.id))) {
                steps.add(new Step("Порядок ивентов", state -> new AdminWire.EventOrder(t.id, orderOf(t))));
            }
        }
        for (var old : saved.templates) {
            if (template(old.id) == null && !old.id.equals(activeTemplate)) {
                steps.add(new Step("Удалить шаблон «" + old.title + "»", state -> new AdminWire.TemplateEdit(AdminWire.TemplateAction.DELETE, old.id, "")));
            }
        }
        if (!activeTemplate.equals(saved.activeTemplate) && !isNew(activeTemplate)) {
            steps.add(new Step("Активный шаблон", state -> new AdminWire.TemplateEdit(AdminWire.TemplateAction.ACTIVATE, activeTemplate, "")));
        }
    }
}
