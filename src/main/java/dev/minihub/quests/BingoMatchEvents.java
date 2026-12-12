package dev.minihub.quests;

import dev.minihub.questwire.AdminWire;
import dev.minihub.questwire.CosmeticStyle;
import dev.minihub.questwire.MatchEventStatus;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;

final class BingoMatchEvents {
    private record Settings(boolean enabled, int interval, String activeTemplate, List<AdminWire.Template> templates) {}
    private record LegacySettings(List<AdminWire.Event> events) {}
    private record Applied(ServerPlayer player, MobEffectInstance effect, long until) {}
    private record EffectKey(UUID player, Holder<MobEffect> effect) {}
    private record ResolvedEffect(Holder<MobEffect> effect, int amplifier, long until) {
        boolean instant() { return effect.value().isInstantaneous(); }
    }
    private record Running(AdminWire.Event event, List<ResolvedEffect> timed, List<AdminWire.Effect> icons,
                           Map<AdminWire.Effect, Long> effectEnds, long until) {
        boolean active(AdminWire.Effect effect, long tick) {
            return icons.contains(effect) && tick < effectEnds.getOrDefault(effect, until);
        }
    }

    private static final String DEFAULT_ID = "00000000-0000-0000-0000-000000000001";
    private static final int LANDING_ATTEMPTS = 3;
    private static final long LANDING_ATTEMPT_TIMEOUT_MS = 15_000;
    private static final Settings DEFAULT = new Settings(true, AdminWire.DEFAULT_EVENT_INTERVAL, DEFAULT_ID,
        List.of(new AdminWire.Template(DEFAULT_ID, "Обычная игра", List.of())));
    private static final Map<EffectKey, Applied> applied = new HashMap<>();
    private static Settings settings = DEFAULT;
    private static Running running;
    private static ScatterSearch eventSearch;
    private static String roundTemplate;
    private static long nextCheck;
    private static MatchEventStatus.Combo status = MatchEventStatus.Combo.HIDDEN;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/events.json");
    }

    static void load() {
        reset();
        roundTemplate = null;
        settings = DEFAULT;
        try {
            var saved = QuestAccounts.readJson(file(), Settings.class);
            if (saved == null) return;
            var templates = saved.templates;
            String active = saved.activeTemplate;
            if (templates == null && active == null) {
                var legacy = QuestAccounts.readJson(file(), LegacySettings.class);
                templates = List.of(new AdminWire.Template(DEFAULT_ID, "Обычная игра", legacy.events));
                active = DEFAULT_ID;
            }
            if (templates == null || templates.isEmpty() || templates.size() > AdminWire.Template.LIMIT) {
                throw new IllegalArgumentException("Invalid event template count");
            }
            var previous = templates;
            templates = templates.stream().map(BingoMatchEvents::withoutCosmetics).toList();
            var ids = new HashSet<String>();
            for (var template : templates) {
                if (template == null || !validId(template.id()) || !ids.add(template.id())
                        || !AdminWire.Template.validTitle(template.title()) || !validEvents(template.events())) {
                    throw new IllegalArgumentException("Invalid event template");
                }
            }
            if (!ids.contains(active)) throw new IllegalArgumentException("Invalid active event template");
            int interval = saved.interval > 0 && saved.interval <= AdminWire.MAX_EVENT_INTERVAL
                ? saved.interval : AdminWire.DEFAULT_EVENT_INTERVAL;
            settings = new Settings(saved.enabled, interval, active, List.copyOf(templates));
            if (!templates.equals(previous)) save(settings);
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.error("Could not read Bingo event settings", failure);
        }
    }

    private static AdminWire.Template withoutCosmetics(AdminWire.Template template) {
        if (template == null || template.events() == null) return template;
        var events = new ArrayList<AdminWire.Event>(template.events().size());
        for (var event : template.events()) {
            if (event == null) {
                events.add(null);
                continue;
            }
            var remaining = event.effects().stream()
                .filter(entry -> entry.effect() == null || !entry.effect().cosmetic()).toList();
            if (remaining.size() == event.effects().size()) {
                events.add(event);
            } else if (!remaining.isEmpty()) {
                events.add(new AdminWire.Event(event.id(), event.title(), event.enabled(), event.chance(),
                    event.duration(), remaining));
            }
        }
        return new AdminWire.Template(template.id(), template.title(), events);
    }

    static boolean enabled() { return settings.enabled; }
    static int interval() { return settings.interval; }
    static String activeTemplate() { return settings.activeTemplate; }
    static List<AdminWire.Template> templates() { return settings.templates; }

    private static boolean validEvents(List<AdminWire.Event> events) {
        var ids = new HashSet<String>();
        return events != null && events.size() <= AdminWire.Event.LIMIT
            && events.stream().allMatch(event -> event != null && event.valid() && validId(event.id()) && ids.add(event.id()))
            && totalChance(events) <= 100;
    }

    static String editTemplate(AdminWire.TemplateEdit request) {
        var templates = new ArrayList<>(settings.templates);
        var current = findTemplate(request.id());
        String active = settings.activeTemplate;
        String title = request.title().strip();
        if (request.action() != AdminWire.TemplateAction.CREATE && current == null) return "Шаблон уже удалён";
        String message;
        switch (request.action()) {
            case CREATE, RENAME -> {
                if (!AdminWire.Template.validTitle(title)) return "Введи название шаблона.";
                if (templates.stream().anyMatch(template -> template != current && template.title().equalsIgnoreCase(title))) {
                    return "Шаблон с таким названием уже есть.";
                }
                if (request.action() == AdminWire.TemplateAction.CREATE) {
                    if (templates.size() >= AdminWire.Template.LIMIT) return "Достигнут лимит шаблонов";
                    templates.add(new AdminWire.Template(UUID.randomUUID().toString(), title, List.of()));
                    message = "Шаблон создан";
                } else {
                    templates.set(templates.indexOf(current), new AdminWire.Template(current.id(), title, current.events()));
                    message = "Название шаблона сохранено";
                }
            }
            case ACTIVATE -> {
                active = current.id();
                message = "Шаблон выбран для следующих раундов";
            }
            case DELETE -> {
                if (current.id().equals(active) || current.id().equals(roundTemplate)) {
                    return "Этот шаблон выбран для текущего или следующего раунда.";
                }
                if (dev.minihub.quests.engine.Engine.usesEventTemplate(current.id()))
                    return "Этот шаблон ивентов используется в сохранённом режиме Бинго.";
                templates.remove(current);
                message = "Шаблон удалён";
            }
            default -> throw new IllegalStateException("Unknown template action");
        }
        return save(new Settings(settings.enabled, settings.interval, active, List.copyOf(templates)))
            ? message : "Не удалось сохранить шаблон";
    }

    static String templateTitle(String id) {
        var template = findTemplate(id);
        return template == null ? "" : template.title();
    }

    private static AdminWire.Template findTemplate(String id) {
        return settings.templates.stream().filter(template -> template.id().equals(id)).findFirst().orElse(null);
    }

    private static List<AdminWire.Event> roundEvents() {
        var template = findTemplate(roundTemplate == null ? nextTemplate() : roundTemplate);
        return template == null ? List.of() : template.events();
    }

    static String toggle(boolean enabled) {
        if (!save(new Settings(enabled, settings.interval, settings.activeTemplate, settings.templates))) return "Не удалось сохранить настройки ивентов";
        if (!enabled) reset();
        return enabled ? "Ивенты включены" : "Ивенты отключены";
    }

    static String setInterval(int minutes) {
        if (minutes < 1 || minutes > AdminWire.MAX_EVENT_INTERVAL) return "Интервал должен быть от 1 до 1440 минут.";
        if (!save(new Settings(settings.enabled, minutes, settings.activeTemplate, settings.templates))) return "Не удалось сохранить интервал";
        nextCheck = 0;
        return "Общий интервал сохранён";
    }

    static String edit(AdminWire.EventEdit request) {
        var draft = request.event();
        var template = findTemplate(request.templateId());
        if (template == null) return "Шаблон уже удалён";
        var events = new ArrayList<>(template.events());
        int index = -1;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i).id().equals(draft.id())) {
                index = i;
                break;
            }
        }
        if (!draft.id().isEmpty() && index < 0) return "Ивент уже удалён";
        if (request.delete()) {
            if (index < 0) return "Сначала сохрани ивент";
            events.remove(index);
        } else {
            if (!draft.valid()) return "Проверь название, время, шанс и уровень эффекта";
            if (index < 0 && events.size() >= AdminWire.Event.LIMIT) return "Достигнут лимит ивентов";
            String id = index < 0 ? UUID.randomUUID().toString() : draft.id();
            var event = new AdminWire.Event(id, draft.title().strip(), draft.enabled(),
                draft.chance(), draft.duration(), draft.effects());
            if (index < 0) events.addFirst(event);
            else events.set(index, event);
        }
        if (totalChance(events) > 100) return "Сумма шансов включённых ивентов не может превышать 100%.";
        var templates = new ArrayList<>(settings.templates);
        templates.set(templates.indexOf(template), new AdminWire.Template(template.id(), template.title(), List.copyOf(events)));
        if (!save(new Settings(settings.enabled, settings.interval, settings.activeTemplate, List.copyOf(templates)))) {
            return "Не удалось сохранить ивент";
        }
        if (request.delete() || !draft.enabled()) {
            if (running != null && template.id().equals(roundTemplate) && running.event.id().equals(draft.id())) {
                finish();
                nextCheck = 0;
            }
        }
        return request.delete() ? "Ивент удалён" : "Ивент сохранён";
    }

    private static boolean validId(String id) {
        return id != null && id.length() == 36 && UUID.fromString(id).toString().equals(id);
    }

    private static int totalChance(List<AdminWire.Event> events) {
        return events.stream().filter(AdminWire.Event::enabled).mapToInt(AdminWire.Event::chance).sum();
    }

    private static boolean save(Settings updated) {
        try {
            QuestAccounts.writeJson(file(), updated);
            if (!settings.equals(updated)) QuestAdmin.changed();
            settings = updated;
            return true;
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.error("Could not save Bingo event settings", failure);
            return false;
        }
    }

    private static String nextTemplate() {
        String linked = dev.minihub.quests.engine.Engine.matchEventTemplate();
        return linked.isEmpty() ? settings.activeTemplate : linked;
    }

    static void tick(MinecraftServer server, boolean newRound, long tick) {
        if (newRound || !QuestsMod.ROUNDS.playing()) {
            roundTemplate = null;
            reset();
        }
        if (!QuestsMod.ROUNDS.playing()) return;
        if (roundTemplate == null) roundTemplate = nextTemplate();
        if (!settings.enabled || (running == null && totalChance(roundEvents()) == 0)) {
            if (running != null || nextCheck != 0) reset();
            return;
        }
        if (running != null && tick >= running.until) finish();
        long intervalTicks = settings.interval * 1200L;
        if (nextCheck == 0) nextCheck = (running == null ? tick : running.until) + intervalTicks;
        if (running == null && tick >= nextCheck) {
            nextCheck = tick + intervalTicks;
            var chosen = choose(ThreadLocalRandom.current().nextInt(100));
            if (chosen != null) {
                var players = participants(server);
                if (!players.isEmpty()) {
                    start(chosen, players, tick, intervalTicks);
                }
            }
        }
        status = running == null
            ? new MatchEventStatus.Combo(seconds(nextCheck - tick), 0, "", List.of())
            : new MatchEventStatus.Combo(seconds(nextCheck - tick), seconds(running.until - tick),
                running.event.title(), running.icons.stream().filter(effect -> running.active(effect, tick)).toList());
        if (running != null) {
            if (!running.active(AdminWire.Effect.WITCHES, tick)) WitchAmbush.finishEvent();
            applyRunning(participants(server), tick);
        }
    }

    static String startNow(MinecraftServer server) {
        if (!QuestsMod.ROUNDS.playing() || !settings.enabled) return "Ивенты сейчас выключены.";
        if (running != null) return "Другой ивент ещё идёт.";
        int total = totalChance(roundEvents());
        if (total <= 0) return "В шаблоне нет активных ивентов.";
        var players = participants(server);
        if (players.isEmpty()) return "Нет участников для ивента.";
        var chosen = choose(ThreadLocalRandom.current().nextInt(total));
        if (chosen == null) return "Ивент не найден.";
        start(chosen, players, Integer.toUnsignedLong(server.getTickCount()), settings.interval * 1200L);
        return null;
    }

    static AdminWire.Event choose(int roll) {
        for (var event : roundEvents()) {
            if (!event.enabled()) continue;
            if (roll < event.chance()) return event;
            roll -= event.chance();
        }
        return null;
    }

    private static List<ServerPlayer> participants(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
            .filter(player -> player.isAlive() && QuestsMod.canProgress(player)).toList();
    }

    private static void start(AdminWire.Event event, List<ServerPlayer> players, long tick, long intervalTicks) {
        var effects = event.effects();
        var ends = new java.util.EnumMap<AdminWire.Effect, Long>(AdminWire.Effect.class);
        for (var entry : effects) {
            if (entry.effect().hasDuration()) ends.put(entry.effect(), tick + entry.durationOr(event.duration()) * 20L);
        }
        long defaultEnd = tick + event.duration() * 20L;
        long eventEnd = ends.values().stream().mapToLong(Long::longValue).max().orElse(defaultEnd);
        long teleportCount = effects.stream().filter(entry -> switch (entry.effect()) {
            case SCATTER, SCATTER_FAR, SCATTER_SHORT, GATHER, SWAP_PAIR, SWAP_ALL -> true;
            default -> false;
        }).count();
        if (teleportCount > 0) {
            eventEnd = Math.max(eventEnd, tick + (1 + teleportCount * QuestAdmin.teleportSeconds()) * 20L);
        }
        var resolved = effects.stream().filter(entry -> entry.effect().potion())
            .map(entry -> new ResolvedEffect(effect(entry.effect()), entry.level() - 1,
                ends.getOrDefault(entry.effect(), defaultEnd))).toList();
        var timed = resolved.stream().filter(entry -> !entry.instant()).toList();
        boolean showTimer = !timed.isEmpty() || effects.stream().anyMatch(entry -> !entry.effect().potion());
        if (showTimer) {
            running = new Running(event, timed, effects.stream().map(AdminWire.EventEffect::effect).toList(), ends, eventEnd);
            nextCheck = running.until + intervalTicks;
        }
        for (var entry : resolved) {
            if (!entry.instant()) continue;
            for (var player : players) {
                if (player.isAlive()) entry.effect.value().applyInstantaneousEffect(
                    player.level(), null, null, player, entry.amplifier, 1.0);
            }
        }
        String description = effects.stream().map(entry -> entry.effect().title
            + (entry.effect().potion() ? " (ур. " + entry.level() + ")" : "")
            + (entry.effect() == AdminWire.Effect.WITCHES ? " (по " + entry.witches() + " на игрока)" : "")
            + (entry.effect().hasDuration() ? " · " + entry.durationOr(event.duration()) + " с" : ""))
            .collect(Collectors.joining(", "));
        announce(players, "Ивент «" + event.title() + "» начался! " + description);
        if (running != null) {
            var eligible = players.stream().filter(ServerPlayer::isAlive).toList();
            runActions(running, eligible);
            runTeleports(running, eligible, 0);
        }
    }

    private static void runActions(Running event, List<ServerPlayer> eligible) {
        for (var entry : event.event.effects()) {
            switch (entry.effect()) {
                case WITCHES -> {
                    if (!WitchAmbush.startEvent(eligible, entry.witches())) {
                        announce(eligible, "Ведьмы не появились: нужна подходящая сложность и безопасные места.");
                    }
                }
                case RANDOM_BIOME -> QuestShop.randomSurvey(ShopService.BIOME, eligible);
                case RANDOM_STRUCTURE -> QuestShop.randomSurvey(ShopService.STRUCTURE, eligible);
                case TRADER -> eligible.forEach(player -> player.sendSystemMessage(
                    Component.literal(ShopDeliveries.trader(player, false))));
                case DUNGEON_CHEST -> eligible.forEach(player -> player.sendSystemMessage(
                    Component.literal(ShopDeliveries.chest(player, false))));
                default -> { }
            }
        }
    }

    private static void runTeleports(Running event, List<ServerPlayer> eligible, int startIndex) {
        if (eligible.isEmpty()) return;
        var effects = event.event.effects();
        for (int i = startIndex; i < effects.size(); i++) {
            var entry = effects.get(i);
            int nextIndex = i + 1;
            switch (entry.effect()) {
                case SCATTER -> {
                    if (entry.maxDistance() > 128) {
                        searchLanding(event, eligible, ShopService.SCATTER, entry, nextIndex, 1);
                    } else {
                        warnEventTeleport(event, eligible, eligible, entry, nextIndex, () -> teleportNearby(eligible, entry));
                    }
                    return;
                }
                case SWAP_ALL -> {
                    if (eligible.size() < 2) {
                        announce(eligible, "Общая рокировка пропущена: нужны хотя бы два игрока.");
                        continue;
                    }
                    warnEventTeleport(event, eligible, eligible, entry, nextIndex,
                        () -> applyEventMoves(eligible, entry, QuestShop.swapAll(eligible)));
                    return;
                }
                case SWAP_PAIR -> {
                    var order = new ArrayList<>(eligible);
                    java.util.Collections.shuffle(order);
                    var moves = order.stream().map(player -> QuestShop.swap(player, eligible))
                        .filter(pair -> !pair.isEmpty()).findFirst().orElse(List.of());
                    if (moves.isEmpty()) {
                        announce(eligible, "Рокировка двоих пропущена: нет подходящей пары.");
                        continue;
                    }
                    var pair = moves.stream().map(QuestShop.Move::player).toList();
                    warnEventTeleport(event, eligible, pair, entry, nextIndex,
                        () -> applyEventMoves(pair, entry, QuestShop.swap(pair.getFirst(), pair)));
                    return;
                }
                case SCATTER_FAR, SCATTER_SHORT, GATHER -> {
                    var service = switch (entry.effect()) {
                        case SCATTER_FAR -> ShopService.SCATTER;
                        case SCATTER_SHORT -> ShopService.SCATTER_SHORT;
                        default -> ShopService.GATHER;
                    };
                    searchLanding(event, eligible, service, entry, nextIndex, 1);
                    return;
                }
                default -> { }
            }
        }
    }

    private static void warnEventTeleport(Running event, List<ServerPlayer> players, List<ServerPlayer> affected,
            AdminWire.EventEffect effect, int nextIndex, Runnable move) {
        var server = affected.getFirst().level().getServer();
        var round = QuestsMod.ROUNDS.current().id();
        int delay = QuestAdmin.teleportSeconds();
        var title = "Ивент «" + event.event.title() + "» · " + effect.effect().title;
        TeleportCountdown.start(affected, title, delay,
            () -> landingEventActive(server, event, round), () -> {
                var current = participants(server);
                if (current.containsAll(affected)) move.run();
                else announce(current, "«" + effect.effect().title + "» пропущен: изменился состав участников.");
                runTeleports(event, players.stream().filter(current::contains).toList(), nextIndex);
            }, () -> {
                if (QuestsMod.ROUNDS.playing() && round.equals(QuestsMod.ROUNDS.current().id())) {
                    announce(participants(server), "«" + effect.effect().title + "» пропущен: отсчёт телепортации отменён.");
                }
            });
    }

    private static void teleportNearby(List<ServerPlayer> players, AdminWire.EventEffect effect) {
        for (int attempt = 0; attempt < LANDING_ATTEMPTS; attempt++) {
            var moves = TeleportLanding.nearbyMoves(players, (int) effect.minDistance(), (int) effect.maxDistance());
            if (moves.isEmpty()) continue;
            applyEventMoves(players, effect, moves);
            return;
        }
        announceNoLanding(players, effect);
    }

    private static void searchLanding(Running event, List<ServerPlayer> players, ShopService service,
            AdminWire.EventEffect effect, int nextIndex, int attempt) {
        var anchor = players.getFirst();
        var server = anchor.level().getServer();
        var round = QuestsMod.ROUNDS.current().id();
        long remainingTicks = event.until - Integer.toUnsignedLong(server.getTickCount()) - QuestAdmin.teleportSeconds() * 20L;
        if (remainingTicks <= 1) {
            announce(players, "«" + effect.effect().title + "» пропущен: не осталось времени на поиск и отсчёт.");
            runTeleports(event, players, nextIndex);
            return;
        }
        long timeout = Math.clamp(remainingTicks * 50 / (LANDING_ATTEMPTS - attempt + 1),
            1, LANDING_ATTEMPT_TIMEOUT_MS);
        eventSearch = new ScatterSearch(anchor, players, service, effect.minDistance(), effect.maxDistance(),
            effect.effect() != AdminWire.Effect.SCATTER, true, (request, moves) -> {
            if (request != eventSearch || running != event) return;
            eventSearch = null;
            if (!landingEventActive(server, event, round)) return;
            var current = players.stream().filter(player -> player.isAlive() && QuestsMod.canProgress(player)
                && server.getPlayerList().getPlayer(player.getUUID()) == player).toList();
            if (current.size() != players.size()) {
                announce(current, "«" + effect.effect().title + "» пропущен: изменился состав участников.");
            } else if (moves.isEmpty()) {
                if (attempt < LANDING_ATTEMPTS) {
                    afterLandingSearch(server, event, round,
                        () -> searchLanding(event, current, service, effect, nextIndex, attempt + 1));
                    return;
                }
                announceNoLanding(current, effect);
            } else {
                afterLandingSearch(server, event, round,
                    () -> warnEventTeleport(event, current, current, effect, nextIndex,
                        () -> {
                            if (request.stillSafe(moves)) applyEventMoves(current, effect, moves);
                            else announce(current, "«" + effect.effect().title + "» пропущен: точки стали недоступны.");
                        }));
                return;
            }
            afterLandingSearch(server, event, round, () -> runTeleports(event, current, nextIndex));
        });
        eventSearch.start(timeout);
    }

    private static void afterLandingSearch(MinecraftServer server, Running event, String round, Runnable next) {
        // Let the completed search release its chunk tickets before starting another one.
        server.schedule(server.wrapRunnable(() -> {
            if (landingEventActive(server, event, round)) next.run();
        }));
    }

    private static boolean landingEventActive(MinecraftServer server, Running event, String round) {
        return running == event && Integer.toUnsignedLong(server.getTickCount()) < event.until
            && QuestsMod.ROUNDS.playing() && round.equals(QuestsMod.ROUNDS.current().id());
    }

    private static void announceNoLanding(List<ServerPlayer> players, AdminWire.EventEffect effect) {
        announce(players, "«" + effect.effect().title
            + "» пропущен: не удалось найти безопасное место для каждого игрока за три попытки.");
    }

    private static void applyEventMoves(List<ServerPlayer> players, AdminWire.EventEffect effect,
            List<QuestShop.Move> moves) {
        if (!QuestShop.applyMoves(moves)) {
            announce(players, "«" + effect.effect().title + "» пропущен: не удалось безопасно переместить всех игроков.");
            return;
        }
        for (var move : moves) MatchRecorder.teleported(move.player(), effect.effect().title);
    }

    private static void announce(List<ServerPlayer> players, String message) {
        var text = Component.literal(message);
        players.forEach(player -> player.sendSystemMessage(text));
    }

    static long restrictionTicks(ServerLevel level, AdminWire.Effect effect) {
        if (running == null || !QuestsMod.ROUNDS.playing() || !QuestsMod.isBingoGameWorld(level.dimension())
                || !running.effectEnds.containsKey(effect)) return 0;
        return Math.max(0, running.effectEnds.get(effect) - Integer.toUnsignedLong(level.getServer().getTickCount()));
    }

    private static void applyRunning(List<ServerPlayer> players, long tick) {
        applied.values().removeIf(entry -> {
            if (tick < entry.until && players.contains(entry.player) && entry.player.isAlive()) return false;
            remove(entry);
            return true;
        });
        for (var player : players) {
            if (!player.isAlive()) continue;
            for (var entry : running.timed) {
                var key = new EffectKey(player.getUUID(), entry.effect);
                if (tick >= entry.until || applied.containsKey(key) || player.hasEffect(entry.effect)) continue;
                var instance = new MobEffectInstance(entry.effect, (int) (entry.until - tick), entry.amplifier);
                if (player.addEffect(instance)) applied.put(key, new Applied(player, instance, entry.until));
            }
        }
    }

    static void push(ServerPlayer player, QuestsMod.Session session) {
        var next = QuestsMod.canProgress(player) ? status : MatchEventStatus.Combo.HIDDEN;
        if (next.equals(session.eventStatus)) return;
        var compatible = next;
        if (!ServerPlayNetworking.canSend(player, CosmeticStyle.State.TYPE) && next.remainingSeconds() > 0) {
            var known = next.effects().stream().filter(AdminWire.Effect::potion).toList();
            compatible = known.isEmpty() ? new MatchEventStatus.Combo(next.nextSeconds(), 0, "", List.of())
                : new MatchEventStatus.Combo(next.nextSeconds(), next.remainingSeconds(), next.title(), known);
        }
        if (ServerPlayNetworking.canSend(player, MatchEventStatus.Combo.TYPE)) {
            ServerPlayNetworking.send(player, compatible);
        } else if (ServerPlayNetworking.canSend(player, MatchEventStatus.TYPE)) {
            ServerPlayNetworking.send(player, compatible.legacy());
        }
        session.eventStatus = next;
    }

    private static int seconds(long ticks) {
        return (int) ((Math.max(0, ticks) + 19) / 20);
    }

    static void disconnect(ServerPlayer player) {
        stopTest(player);
        applied.values().removeIf(entry -> {
            if (entry.player != player) return false;
            remove(entry);
            return true;
        });
    }

    static void replaceWithPotion(ServerPlayer player, MobEffectInstance incoming) {
        var entry = applied.get(new EffectKey(player.getUUID(), incoming.getEffect()));
        if (entry != null && entry.player == player && incoming != entry.effect) {
            remove(entry);
        }
    }

    static void reset() {
        finish();
        nextCheck = 0;
        status = MatchEventStatus.Combo.HIDDEN;
    }

    private static void finish() {
        var search = eventSearch;
        eventSearch = null;
        if (search != null) search.cancel();
        WitchAmbush.finishEvent();
        applied.values().forEach(BingoMatchEvents::remove);
        applied.clear();
        running = null;
    }

    private static void remove(Applied entry) {
        var instance = entry.effect;
        if (entry.player.getEffect(instance.getEffect()) == instance) {
            entry.player.removeEffect(instance.getEffect());
        }
    }

    /** Reorders the events of a template; ids that are not listed keep their order after the listed ones. */
    static String reorder(AdminWire.EventOrder request) {
        var template = findTemplate(request.templateId());
        if (template == null) return "Шаблон уже удалён";
        var rest = new ArrayList<>(template.events());
        var ordered = new ArrayList<AdminWire.Event>();
        for (String id : request.ids()) {
            var found = rest.stream().filter(event -> event.id().equals(id)).findFirst().orElse(null);
            if (found != null) {
                ordered.add(found);
                rest.remove(found);
            }
        }
        ordered.addAll(rest);
        var templates = new ArrayList<>(settings.templates);
        templates.set(templates.indexOf(template), new AdminWire.Template(template.id(), template.title(), List.copyOf(ordered)));
        if (!save(new Settings(settings.enabled, settings.interval, settings.activeTemplate, List.copyOf(templates)))) {
            return "Не удалось сохранить порядок";
        }
        return "Порядок ивентов сохранён";
    }

    private static final Map<UUID, List<Holder<MobEffect>>> TESTS = new java.util.HashMap<>();

    /** Test of an event on the operator alone: only potion effects are applied, nothing else of the event runs. */
    static String test(ServerPlayer player, AdminWire.EventTest request) {
        stopTest(player);
        if (!request.start()) return "Проверка остановлена";
        var event = request.event();
        if (!event.valid()) return "Проверь название, время, шанс и уровень эффекта";
        var applied = new ArrayList<Holder<MobEffect>>();
        var skipped = new ArrayList<String>();
        for (var entry : event.effects()) {
            if (!entry.effect().potion()) {
                skipped.add(entry.effect().title);
                continue;
            }
            var holder = effect(entry.effect());
            if (holder.value().isInstantaneous()) {
                holder.value().applyInstantaneousEffect(player.level(), null, null, player, entry.level() - 1, 1.0);
            } else {
                player.addEffect(new MobEffectInstance(holder, entry.durationOr(event.duration()) * 20, entry.level() - 1));
                applied.add(holder);
            }
        }
        TESTS.put(player.getUUID(), applied);
        return "Проверка «" + event.title() + "» запущена на тебе" + (skipped.isEmpty() ? ""
            : ". Не выполняются в проверке: " + String.join(", ", skipped));
    }

    static void stopTest(ServerPlayer player) {
        var applied = TESTS.remove(player.getUUID());
        if (applied != null) for (var holder : applied) player.removeEffect(holder);
    }

    private static Holder<MobEffect> effect(AdminWire.Effect effect) {
        return BuiltInRegistries.MOB_EFFECT.getOrThrow(
            ResourceKey.create(Registries.MOB_EFFECT, Identifier.withDefaultNamespace(effect.path)));
    }

    private BingoMatchEvents() {}
}
