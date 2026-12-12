package dev.minihub.quests;

import dev.minihub.questwire.AdminWire;
import dev.minihub.questwire.JournalState;
import dev.minihub.questwire.ShopSection;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

final class QuestAdmin {
    record Settings(boolean chaos, boolean scan, AdminWire.Audience audience, Set<String> disabledQuests,
                    Map<String, Integer> rewards, Map<String, Integer> prices, Set<String> disabledProducts,
                    Map<Integer, Integer> podium, Integer mostCells, Integer participation, Map<String, AdminWire.ShopSettings> shopSettings,
                    Integer teleportSeconds, Map<String, Integer> purchaseLimits, Map<String, Integer> roundPurchaseLimits,
                    Set<String> disabledObjectives, Integer itogiKeep, Map<String, String> tierOverrides,
                    List<List<String>> recentObjectives, Integer repeatStrength) {
        Settings {
            podium = podium == null ? Map.of() : Map.copyOf(podium);
            disabledProducts = disabledProducts == null ? Set.of() : Set.copyOf(disabledProducts);
            shopSettings = shopSettings == null ? Map.of() : Map.copyOf(shopSettings);
            purchaseLimits = purchaseLimits == null ? Map.of() : Map.copyOf(purchaseLimits);
            roundPurchaseLimits = roundPurchaseLimits == null ? Map.of() : Map.copyOf(roundPurchaseLimits);
            disabledObjectives = disabledObjectives == null ? Set.of() : Set.copyOf(disabledObjectives);
            tierOverrides = tierOverrides == null ? Map.of() : Map.copyOf(tierOverrides);
            recentObjectives = recentObjectives == null ? List.of() : recentObjectives.stream().map(List::copyOf).toList();
        }
    }

    private static final Settings DEFAULT = new Settings(true, true, AdminWire.Audience.PRIVATE, Set.of(), Map.of(), Map.of(),
        Set.of(), Map.of(), null, null, Map.of(), null, Map.of(), Map.of(), Set.of(), null, Map.of(), List.of(), null);
    private static Settings settings = DEFAULT;
    private static final Map<UUID, Long> panelRevisions = new HashMap<>();
    private static long revision;
    private static long syncedRevision;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/admin.json");
    }

    static void load() {
        settings = DEFAULT;
        panelRevisions.clear();
        revision = syncedRevision = 0;
        try {
            var saved = QuestAccounts.readJson(file(), Settings.class);
            if (saved != null) {
                if (saved.audience == null || saved.disabledQuests == null || saved.rewards == null || saved.prices == null
                    || saved.rewards.values().stream().anyMatch(v -> !validValue(v))
                    || saved.prices.values().stream().anyMatch(v -> !validValue(v))
                    || saved.podium.values().stream().anyMatch(v -> !validValue(v))
                    || saved.mostCells != null && !validValue(saved.mostCells)
                    || saved.participation != null && !validValue(saved.participation)
                    || saved.shopSettings.entrySet().stream()
                        .anyMatch(entry -> !validShopSettings(ShopService.byId(entry.getKey()), entry.getValue()))
                    || java.util.Arrays.stream(Quest.values()).filter(q -> !saved.disabledQuests.contains(q.id)).count() < 9) {
                    throw new IllegalArgumentException("Invalid quest admin settings");
                }
                settings = saved;
            }
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.error("Could not load quest admin settings", failure);
        }
    }

    static void register() {
        AdminWire.register();
        BingoObjectivePool.register();
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.Edit.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            send(player, apply(payload));
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.ShopEdit.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            send(player, applyShop(payload));
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.ProductEdit.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            var edit = new AdminWire.Edit(AdminWire.Kind.PRODUCT, payload.id(), payload.enabled(), payload.price());
            send(player, apply(edit, payload.settings(), payload.limits()));
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.EventEdit.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            send(player, BingoMatchEvents.edit(payload));
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.TemplateEdit.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            send(player, BingoMatchEvents.editTemplate(payload));
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.EventOrder.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            send(player, BingoMatchEvents.reorder(payload));
        });
        ServerPlayNetworking.registerGlobalReceiver(AdminWire.EventTest.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) return;
            send(player, BingoMatchEvents.test(player, payload));
        });
    }

    static int open(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, AdminWire.State.TYPE)
                || !QuestsMod.canConfigure(player.createCommandSourceStack())) {
            player.sendSystemMessage(Component.literal("Для панели оператора нужен обновлённый HUD MiniHub."));
            return 0;
        }
        send(player, "");
        return 1;
    }

    static void changed() { revision++; }

    static void disconnect(ServerPlayer player) { panelRevisions.remove(player.getUUID()); }

    /** The operator who just made a change has already seen it, so do not tell them "updated by another operator". */
    static void acknowledge(ServerPlayer player) {
        if (panelRevisions.containsKey(player.getUUID())) panelRevisions.put(player.getUUID(), revision);
    }

    static void sync(MinecraftServer server) {
        if (syncedRevision == revision) return;
        for (var player : server.getPlayerList().getPlayers()) {
            var last = panelRevisions.get(player.getUUID());
            if (last == null || last == revision) continue;
            if (!QuestsMod.canConfigure(player.createCommandSourceStack())) disconnect(player);
            else send(player, AdminWire.PANEL_UPDATED);
        }
        syncedRevision = revision;
    }

    /** Used by the effects panel for built-in effects: same path as the product editor. Returns "" on success. */
    static String setProduct(String id, boolean enabled, int price) {
        return apply(new AdminWire.Edit(AdminWire.Kind.PRODUCT, id, enabled, price), null, null);
    }

    static boolean questEnabled(Quest quest) { return !settings.disabledQuests.contains(quest.id); }
    static int reward(Quest quest) { return settings.rewards.getOrDefault(quest.id, quest.reward); }
    static int price(Cosmetic item) { return settings.prices.getOrDefault(item.id, item.price); }
    static int price(ShopService item) { return settings.prices.getOrDefault(item.id, item.price); }
    static int price(ServerCatalog.Product item) { return settings.prices.getOrDefault(item.id(), item.price()); }
    static boolean productEnabled(String id) { return !settings.disabledProducts.contains(id); }
    static int teleportSeconds() {
        return settings.teleportSeconds == null ? 5 : Math.clamp(settings.teleportSeconds, 0, AdminWire.MAX_TELEPORT_SECONDS);
    }
    /** Ids of Bingo objectives the operator switched off (see BingoObjectivePool). */
    static Set<String> disabledObjectives() { return settings.disabledObjectives; }

    /** Tier moves of Bingo objectives: key "category|id", value the target tier letter. */
    static Map<String, String> tierOverrides() { return settings.tierOverrides; }

    static boolean setPoolSettings(Set<String> ids, Map<String, String> moves) {
        return save(new Settings(settings.chaos, settings.scan, settings.audience, settings.disabledQuests, settings.rewards,
            settings.prices, settings.disabledProducts, settings.podium, settings.mostCells, settings.participation,
            settings.shopSettings, settings.teleportSeconds, settings.purchaseLimits, settings.roundPurchaseLimits, ids,
            settings.itogiKeep, moves, settings.recentObjectives, settings.repeatStrength));
    }

    /** Objective ids of the last started matches, newest first (see BingoObjectivePool). */
    static List<List<String>> recentObjectives() { return settings.recentObjectives; }

    /** 0 = repeats as usual, 1 = rarer, 2 = much rarer. Default 2. */
    static int repeatStrength() {
        return settings.repeatStrength == null ? 2 : Math.clamp(settings.repeatStrength, 0, 2);
    }

    static boolean setVariety(List<List<String>> recent, int strength) {
        return save(new Settings(settings.chaos, settings.scan, settings.audience, settings.disabledQuests, settings.rewards,
            settings.prices, settings.disabledProducts, settings.podium, settings.mostCells, settings.participation,
            settings.shopSettings, settings.teleportSeconds, settings.purchaseLimits, settings.roundPurchaseLimits,
            settings.disabledObjectives, settings.itogiKeep, settings.tierOverrides, recent, strength));
    }

    static boolean setDisabledObjectives(Set<String> ids) {
        return save(new Settings(settings.chaos, settings.scan, settings.audience, settings.disabledQuests, settings.rewards,
            settings.prices, settings.disabledProducts, settings.podium, settings.mostCells, settings.participation,
            settings.shopSettings, settings.teleportSeconds, settings.purchaseLimits, settings.roundPurchaseLimits, ids, settings.itogiKeep, settings.tierOverrides, settings.recentObjectives, settings.repeatStrength));
    }

    static int purchaseLimit(String id) { return settings.purchaseLimits.getOrDefault(id, 0); }
    static int roundPurchaseLimit(String id) { return settings.roundPurchaseLimits.getOrDefault(id, 0); }

    static java.util.List<String> productIds() {
        var ids = new ArrayList<String>();
        for (var item : Cosmetic.values()) ids.add(item.id);
        for (var item : ShopService.values()) ids.add(item.id);
        for (var item : ServerCatalog.products()) ids.add(item.id());
        return ids;
    }

    static boolean setPurchaseLimit(String id, int limit, boolean wholeRound) {
        if (limit < 0 || !productIds().contains(id)) return false;
        var limits = new HashMap<>(wholeRound ? settings.roundPurchaseLimits : settings.purchaseLimits);
        setLimit(limits, id, limit);
        return saveShopRules(settings.teleportSeconds, wholeRound ? settings.purchaseLimits : limits,
            wholeRound ? limits : settings.roundPurchaseLimits);
    }

    static boolean setTeleportSeconds(int seconds) {
        return seconds >= 0 && seconds <= AdminWire.MAX_TELEPORT_SECONDS
            && saveShopRules(seconds, settings.purchaseLimits, settings.roundPurchaseLimits);
    }

    private static boolean saveShopRules(Integer seconds, Map<String, Integer> limits, Map<String, Integer> roundLimits) {
        return save(new Settings(settings.chaos, settings.scan, settings.audience, settings.disabledQuests, settings.rewards,
            settings.prices, settings.disabledProducts, settings.podium, settings.mostCells, settings.participation,
            settings.shopSettings, seconds, limits, roundLimits, settings.disabledObjectives, settings.itogiKeep, settings.tierOverrides, settings.recentObjectives, settings.repeatStrength));
    }

    private static void setLimit(Map<String, Integer> limits, String id, int limit) {
        if (limit == 0) limits.remove(id);
        else limits.put(id, limit);
    }
    static AdminWire.ShopSettings shopSettings(ShopService item) {
        var configured = settings.shopSettings.get(item.id);
        if (configured != null) return configured;
        var legacy = ShopTeleportRanges.override(item);
        if (legacy != null) return new AdminWire.ShopSettings(legacy.min(), legacy.max(), 0, 0);
        return item.defaultShopSettings();
    }

    static boolean hasCustomDistance(ShopService item) {
        return settings.shopSettings.containsKey(item.id) || ShopTeleportRanges.override(item) != null;
    }

    static boolean setShopDistance(ShopService item, long min, long max) {
        if (!ShopTeleportRanges.supported(item) || !AdminWire.Event.validDistance(min, max)) return false;
        var overrides = new HashMap<>(settings.shopSettings);
        overrides.put(item.id, new AdminWire.ShopSettings(min, max, 0, 0));
        return save(new Settings(settings.chaos, settings.scan, settings.audience, settings.disabledQuests,
            settings.rewards, settings.prices, settings.disabledProducts, settings.podium, settings.mostCells, settings.participation,
            overrides, settings.teleportSeconds, settings.purchaseLimits, settings.roundPurchaseLimits, settings.disabledObjectives, settings.itogiKeep, settings.tierOverrides, settings.recentObjectives, settings.repeatStrength));
    }

    static String shopDescription(ShopService item) {
        var values = shopSettings(item);
        if (values == null) return item.description;
        if (item.restriction()) {
            String action = item == ShopService.CRAFT_LOCK ? "Блокирует ручной крафт в матче Бинго."
                : "Останавливает печи, плавильни и коптильни. Топливо и прогресс сохраняются.";
            return action + " Длительность: " + values.durationSeconds() + " сек.";
        }
        if (item == ShopService.WITCHES) {
            return "За спиной каждого участника появятся ведьмы. Количество на игрока: " + values.witches()
                + ". Для всех нужны безопасные места.";
        }
        if (!hasCustomDistance(item)) return item.description;
        String distance = values.minDistance() == values.maxDistance() ? Long.toString(values.minDistance())
            : values.minDistance() + "–" + values.maxDistance();
        String destination = item == ShopService.GATHER ? "Все окажутся в одной безопасной точке Верхнего мира."
            : "Участники переместятся в безопасные точки своего измерения.";
        return destination + " Расстояние по горизонтали: " + distance + " блоков. Шанс найти пещеру 1%.";
    }

    static boolean serviceEnabled(ShopService item) {
        return switch (item.section) {
            case CHAOS -> settings.chaos;
            case SCAN -> settings.scan;
            default -> true;
        };
    }

    static int podiumReward(int place) {
        return settings.podium.getOrDefault(place, switch (place) { case 1 -> 150; case 2 -> 100; case 3 -> 50; default -> 0; });
    }

    static final int DEFAULT_ITOGI_KEEP = 50, MAX_ITOGI_KEEP = 500;

    static int itogiKeep() {
        return settings.itogiKeep == null ? DEFAULT_ITOGI_KEEP : Math.clamp(settings.itogiKeep, 1, MAX_ITOGI_KEEP);
    }

    static boolean setItogiKeep(int keep) {
        return keep >= 1 && keep <= MAX_ITOGI_KEEP && save(new Settings(settings.chaos, settings.scan, settings.audience,
            settings.disabledQuests, settings.rewards, settings.prices, settings.disabledProducts, settings.podium, settings.mostCells,
            settings.participation, settings.shopSettings, settings.teleportSeconds, settings.purchaseLimits,
            settings.roundPurchaseLimits, settings.disabledObjectives, keep, settings.tierOverrides, settings.recentObjectives, settings.repeatStrength));
    }

    static int participationReward() { return settings.participation == null ? 0 : settings.participation; }

    static int mostCellsReward() { return settings.mostCells == null ? 50 : settings.mostCells; }

    static void announce(ServerPlayer player, String questName) {
        if (settings.audience == AdminWire.Audience.PRIVATE) return;
        var message = Component.literal(player.getGameProfile().name() + " выполнил квест «" + questName + "».")
            .withStyle(ChatFormatting.GREEN);
        var team = settings.audience == AdminWire.Audience.TEAM ? QuestsMod.ROUNDS.team(player.getUUID()) : null;
        for (var recipient : player.level().getServer().getPlayerList().getPlayers()) {
            if (recipient != player && QuestsMod.canOpenQuests(recipient)
                    && (settings.audience == AdminWire.Audience.ALL || (team != null && team.members().contains(recipient.getUUID())))) {
                recipient.sendSystemMessage(message);
            }
        }
    }

    private static void send(ServerPlayer player, String message) {
        if (!ServerPlayNetworking.canSend(player, AdminWire.State.TYPE)) return;
        var rows = new ArrayList<AdminWire.Row>();
        rows.add(new AdminWire.Row(AdminWire.Kind.GENERAL, "chaos", "Переполох", settings.chaos, 0,
            "Разрешает «Рокировку» и «Врассыпную».", "minecraft:ender_pearl", ""));
        rows.add(new AdminWire.Row(AdminWire.Kind.GENERAL, "scan", "Разведка", settings.scan, 0,
            "Разрешает поиск биомов и построек.", "minecraft:compass", ""));
        rows.add(new AdminWire.Row(AdminWire.Kind.GENERAL, "audience", "Уведомления о выполнении квестов", true,
            settings.audience.ordinal(), "Кому показывать сообщение в чате", "", ""));
        rows.add(new AdminWire.Row(AdminWire.Kind.GENERAL, "events", "Ивенты", BingoMatchEvents.enabled(), 0,
            "Разрешает автоматические ивенты в матче Бинго.", "minecraft:clock", ""));
        rows.add(new AdminWire.Row(AdminWire.Kind.GENERAL, "event_interval", "Общий интервал", true, BingoMatchEvents.interval(),
            "", "", ""));
        var rounds = QuestsMod.ROUNDS;
        rows.add(new AdminWire.Row(AdminWire.Kind.GENERAL, "quest_mode", "Режим квестов", true,
            rounds.nextMode().ordinal(), rounds.current().mode().label, "", ""));
        for (int place = 1; place <= 3; place++) {
            int coins = podiumReward(place);
            rows.add(new AdminWire.Row(AdminWire.Kind.PODIUM, Integer.toString(place), place + "-е место", coins > 0, coins,
                "Монеты каждому участнику команды по итоговой таблице Бинго. 0 монет отключает награду.",
                "minecraft:gold_ingot", "Награды Бинго"));
        }
        int participation = participationReward();
        rows.add(new AdminWire.Row(AdminWire.Kind.PODIUM, QuestRounds.PARTICIPATION, "За участие", participation > 0, participation,
            "Личная награда каждому участнику завершённого матча Бинго. 0 монет отключает начисление.",
            "minecraft:emerald", "Награды Бинго"));
        int cellsReward = mostCellsReward();
        rows.add(new AdminWire.Row(AdminWire.Kind.PODIUM, QuestRounds.MOST_CELLS, "Больше всего клеток", cellsReward > 0, cellsReward,
            "Личная награда за максимум клеток основной карточки Бинго. При равенстве получают все лидеры. 0 монет отключает награду.",
            "minecraft:diamond", "Награды Бинго"));
        for (var quest : Quest.values()) {
            rows.add(new AdminWire.Row(AdminWire.Kind.QUEST, quest.id, quest.name, questEnabled(quest), reward(quest),
                quest.hint, BuiltInRegistries.ITEM.getKey(quest.icon).toString(), ""));
        }
        for (var item : Cosmetic.values()) {
            rows.add(new AdminWire.Row(AdminWire.Kind.PRODUCT, item.id, item.name, productEnabled(item.id), price(item),
                item.description, BuiltInRegistries.ITEM.getKey(item.icon).toString(), ShopSection.EFFECTS.title));
        }
        for (var item : ShopService.values()) {
            String category = item.section.title + (serviceEnabled(item) ? "" : AdminWire.DISABLED_CATEGORY_SUFFIX);
            rows.add(new AdminWire.Row(AdminWire.Kind.PRODUCT, item.id, item.title, productEnabled(item.id), price(item),
                shopDescription(item), BuiltInRegistries.ITEM.getKey(item.icon).toString(), category, shopSettings(item)));
        }
        for (var item : ServerCatalog.products()) {
            rows.add(new AdminWire.Row(AdminWire.Kind.PRODUCT, item.id(), item.title(), productEnabled(item.id()),
                price(item), item.description(), item.icon(), item.sectionTitle()));
        }
        var state = new AdminWire.State(rows, BingoMatchEvents.templates(), BingoMatchEvents.activeTemplate(), message);
        if (ServerPlayNetworking.canSend(player, AdminWire.RulesState.TYPE)) {
            var limits = new HashMap<String, AdminWire.PurchaseLimits>();
            for (var row : rows) {
                if (row.kind() != AdminWire.Kind.PRODUCT) continue;
                var entry = new AdminWire.PurchaseLimits(purchaseLimit(row.id()), roundPurchaseLimit(row.id()));
                if (!entry.equals(AdminWire.PurchaseLimits.UNLIMITED)) limits.put(row.id(), entry);
            }
            ServerPlayNetworking.send(player, new AdminWire.RulesState(state, teleportSeconds(), limits));
        } else ServerPlayNetworking.send(player, state);
        panelRevisions.put(player.getUUID(), revision);
    }

    private static boolean validValue(int value) { return value >= 0 && value <= JournalState.COIN_LIMIT; }

    static boolean validShopSettings(ShopService item, AdminWire.ShopSettings values) {
        if (item == null || values == null) return false;
        if (ShopTeleportRanges.supported(item)) {
            return AdminWire.Event.validDistance(values.minDistance(), values.maxDistance())
                && values.durationSeconds() == 0 && values.witches() == 0;
        }
        if (values.minDistance() != 0 || values.maxDistance() != 0) return false;
        if (item.restriction()) {
            return values.durationSeconds() >= 1 && values.durationSeconds() <= AdminWire.MAX_SHOP_DURATION
                && values.witches() == 0;
        }
        return item == ShopService.WITCHES && values.durationSeconds() == 0
            && values.witches() >= 1 && values.witches() <= AdminWire.MAX_WITCHES;
    }

    private static String applyShop(AdminWire.ShopEdit edit) {
        var item = ShopService.byId(edit.id());
        if (!validShopSettings(item, edit.settings())) return "Проверь параметры товара";
        return apply(new AdminWire.Edit(AdminWire.Kind.PRODUCT, edit.id(), edit.enabled(), edit.value()), edit.settings(), null);
    }

    private static String apply(AdminWire.Edit edit) { return apply(edit, null, null); }

    private static String apply(AdminWire.Edit edit, AdminWire.ShopSettings shopEdit, AdminWire.PurchaseLimits limitsEdit) {
        if (limitsEdit != null && (limitsEdit.player() < 0 || limitsEdit.round() < 0)) {
            return "Лимиты покупок должны быть неотрицательными";
        }
        if (shopEdit != null && !validShopSettings(ShopService.byId(edit.id()), shopEdit)) return "Проверь параметры товара";
        if (edit.kind() == AdminWire.Kind.GENERAL && edit.id().equals("teleport_warning")) {
            return setTeleportSeconds(edit.value()) ? "Задержка телепортации сохранена" : "Не удалось сохранить задержку";
        }
        if (edit.kind() == AdminWire.Kind.GENERAL && edit.id().equals("events")) return BingoMatchEvents.toggle(edit.enabled());
        if (edit.kind() == AdminWire.Kind.GENERAL && edit.id().equals("event_interval")) {
            return BingoMatchEvents.setInterval(edit.value());
        }
        if (edit.kind() == AdminWire.Kind.GENERAL && edit.id().equals("quest_mode")) {
            var modes = QuestRounds.Mode.values();
            if (edit.value() < 0 || edit.value() >= modes.length) return "Неизвестный режим";
            return QuestsMod.ROUNDS.selectMode(modes[edit.value()]) ? "Режим сохранён для следующего раунда"
                : "Не удалось сохранить режим";
        }
        var podium = new HashMap<>(settings.podium);
        Integer mostCells = settings.mostCells;
        Integer participation = settings.participation;
        var disabled = new HashSet<>(settings.disabledQuests);
        var disabledProducts = new HashSet<>(settings.disabledProducts);
        var rewards = new HashMap<>(settings.rewards);
        var prices = new HashMap<>(settings.prices);
        boolean chaos = settings.chaos;
        boolean scan = settings.scan;
        var audience = settings.audience;
        switch (edit.kind()) {
            case GENERAL -> {
                switch (edit.id()) {
                    case "chaos" -> chaos = edit.enabled();
                    case "scan" -> scan = edit.enabled();
                    case "audience" -> {
                        if (edit.value() < 0 || edit.value() >= AdminWire.Audience.values().length) return "Неизвестный режим";
                        audience = AdminWire.Audience.values()[edit.value()];
                    }
                    default -> { return "Неизвестная настройка"; }
                }
            }
            case QUEST -> {
                if (Quest.byId(edit.id()) == null || !validValue(edit.value())) return "Недопустимый квест или награда";
                if (edit.enabled()) disabled.remove(edit.id());
                else disabled.add(edit.id());
                if (java.util.Arrays.stream(Quest.values()).filter(q -> !disabled.contains(q.id)).count() < 9) {
                    return "Оставь включёнными минимум 9 квестов";
                }
                rewards.put(edit.id(), edit.value());
            }
            case PRODUCT -> {
                if ((Cosmetic.byId(edit.id()) == null && ShopService.byId(edit.id()) == null && ServerCatalog.product(edit.id()) == null) || !validValue(edit.value())) {
                    return "Недопустимый товар или цена";
                }
                prices.put(edit.id(), edit.value());
                if (edit.enabled()) disabledProducts.remove(edit.id());
                else disabledProducts.add(edit.id());
            }
            case PODIUM -> {
                if (!validValue(edit.value())) return "Недопустимая награда Бинго";
                int coins = edit.enabled() ? edit.value() : 0;
                if (QuestRounds.MOST_CELLS.equals(edit.id())) mostCells = coins;
                else if (QuestRounds.PARTICIPATION.equals(edit.id())) participation = coins;
                else if (Set.of("1", "2", "3").contains(edit.id())) podium.put(Integer.parseInt(edit.id()), coins);
                else return "Неизвестная награда Бинго";
            }
            case EVENT -> { return "Используй редактор ивентов"; }
        }
        var shop = new HashMap<>(settings.shopSettings);
        if (shopEdit != null && !shopEdit.equals(shopSettings(ShopService.byId(edit.id())))) shop.put(edit.id(), shopEdit);
        var limits = new HashMap<>(settings.purchaseLimits);
        var roundLimits = new HashMap<>(settings.roundPurchaseLimits);
        if (limitsEdit != null) {
            setLimit(limits, edit.id(), limitsEdit.player());
            setLimit(roundLimits, edit.id(), limitsEdit.round());
        }
        var next = new Settings(chaos, scan, audience, disabled, rewards, prices, disabledProducts, podium, mostCells, participation,
            shop, settings.teleportSeconds, limits, roundLimits, settings.disabledObjectives, settings.itogiKeep, settings.tierOverrides, settings.recentObjectives, settings.repeatStrength);
        if (!save(next)) return "Не удалось сохранить настройки";
        return edit.kind() == AdminWire.Kind.QUEST ? "Сохранено. Состав изменится со следующей карточки." : "Сохранено";
    }

    private static boolean save(Settings next) {
        try {
            QuestAccounts.writeJson(file(), next);
            if (!settings.equals(next)) changed();
            settings = next;
            return true;
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.error("Could not save quest admin settings", failure);
            return false;
        }
    }

    private QuestAdmin() {}
}
