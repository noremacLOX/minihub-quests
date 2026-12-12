package dev.minihub.questwire;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class AdminWire {
    public static final String PANEL_UPDATED = "Настройки обновлены другим оператором";
    public static final String DISABLED_CATEGORY_SUFFIX = " · выкл.";
    public static final int DEFAULT_EVENT_INTERVAL = 10;
    public static final int MAX_EVENT_INTERVAL = 1440;
    public static final int MAX_WITCHES = 8;
    public static final int MAX_SHOP_DURATION = 3600;
    public static final int MAX_TELEPORT_SECONDS = 60;
    public enum Kind { GENERAL, QUEST, PRODUCT, EVENT, PODIUM }
    public enum Audience { PRIVATE, TEAM, ALL }
    public record Row(Kind kind, String id, String title, boolean enabled, int value,
                      String description, String icon, String category, ShopSettings shopSettings) {
        public Row(Kind kind, String id, String title, boolean enabled, int value,
                String description, String icon, String category) {
            this(kind, id, title, enabled, value, description, icon, category, null);
        }
    }

    public record ShopSettings(long minDistance, long maxDistance, int durationSeconds, int witches) {
        private static void write(RegistryFriendlyByteBuf buf, ShopSettings settings) {
            buf.writeVarLong(settings.minDistance);
            buf.writeVarLong(settings.maxDistance);
            buf.writeVarInt(settings.durationSeconds);
            buf.writeVarInt(settings.witches);
        }

        private static ShopSettings read(RegistryFriendlyByteBuf buf) {
            return new ShopSettings(buf.readVarLong(), buf.readVarLong(), buf.readVarInt(), buf.readVarInt());
        }
    }

    public record ShopEdit(String id, boolean enabled, int value, ShopSettings settings) implements CustomPacketPayload {
        public static final Type<ShopEdit> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "shop_edit"));
        private static final StreamCodec<RegistryFriendlyByteBuf, ShopEdit> CODEC = StreamCodec.of(
            (buf, edit) -> {
                buf.writeUtf(edit.id, 64);
                buf.writeBoolean(edit.enabled);
                buf.writeVarInt(edit.value);
                ShopSettings.write(buf, edit.settings);
            },
            buf -> new ShopEdit(buf.readUtf(64), buf.readBoolean(), buf.readVarInt(), ShopSettings.read(buf)));

        @Override public Type<ShopEdit> type() { return TYPE; }
    }

    public record State(List<Row> rows, List<Template> templates, String activeTemplate, String message) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "admin_state_v10"));
        private static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
            (buf, state) -> {
                buf.writeVarInt(state.rows().size());
                for (var row : state.rows()) {
                    buf.writeEnum(row.kind());
                    buf.writeUtf(row.id(), 64);
                    buf.writeUtf(row.title(), 96);
                    buf.writeBoolean(row.enabled());
                    buf.writeVarInt(row.value());
                    buf.writeUtf(row.description(), 512);
                    buf.writeUtf(row.icon(), 128);
                    buf.writeUtf(row.category(), 64);
                    buf.writeBoolean(row.shopSettings() != null);
                    if (row.shopSettings() != null) ShopSettings.write(buf, row.shopSettings());
                }
                buf.writeVarInt(state.templates().size());
                for (var template : state.templates()) Template.write(buf, template);
                buf.writeUtf(state.activeTemplate(), 36);
                buf.writeUtf(state.message(), 200);
            },
            buf -> {
                int count = buf.readVarInt();
                if (count < 0 || count > 128) throw new DecoderException("Invalid admin row count");
                var rows = new ArrayList<Row>(count);
                for (int index = 0; index < count; index++) {
                    rows.add(new Row(buf.readEnum(Kind.class), buf.readUtf(64), buf.readUtf(96),
                        buf.readBoolean(), buf.readVarInt(), buf.readUtf(512), buf.readUtf(128), buf.readUtf(64),
                        buf.readBoolean() ? ShopSettings.read(buf) : null));
                }
                int templateCount = buf.readVarInt();
                if (templateCount < 1 || templateCount > Template.LIMIT) throw new DecoderException("Invalid template count");
                var templates = new ArrayList<Template>(templateCount);
                for (int index = 0; index < templateCount; index++) templates.add(Template.read(buf));
                return new State(List.copyOf(rows), List.copyOf(templates), buf.readUtf(36), buf.readUtf(200));
            });

        @Override public Type<State> type() { return TYPE; }
    }

    public record PurchaseLimits(int player, int round) {
        public static final PurchaseLimits UNLIMITED = new PurchaseLimits(0, 0);

        private static void write(RegistryFriendlyByteBuf buf, PurchaseLimits limits) {
            buf.writeVarInt(limits.player);
            buf.writeVarInt(limits.round);
        }

        private static PurchaseLimits read(RegistryFriendlyByteBuf buf) {
            return new PurchaseLimits(buf.readVarInt(), buf.readVarInt());
        }
    }

    public record RulesState(State state, int teleportSeconds, Map<String, PurchaseLimits> purchaseLimits) implements CustomPacketPayload {
        public static final Type<RulesState> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "admin_rules_state"));
        private static final StreamCodec<RegistryFriendlyByteBuf, RulesState> CODEC = StreamCodec.of(
            (buf, data) -> {
                State.CODEC.encode(buf, data.state);
                buf.writeVarInt(data.teleportSeconds);
                buf.writeVarInt(data.purchaseLimits.size());
                data.purchaseLimits.forEach((id, limits) -> {
                    buf.writeUtf(id, 64);
                    PurchaseLimits.write(buf, limits);
                });
            },
            buf -> {
                var state = State.CODEC.decode(buf);
                int seconds = buf.readVarInt();
                int count = buf.readVarInt();
                if (seconds < 0 || seconds > MAX_TELEPORT_SECONDS || count < 0 || count > state.rows.size()) {
                    throw new DecoderException("Invalid shop rules");
                }
                var limits = new HashMap<String, PurchaseLimits>();
                for (int i = 0; i < count; i++) limits.put(buf.readUtf(64), PurchaseLimits.read(buf));
                return new RulesState(state, seconds, Map.copyOf(limits));
            });

        @Override public Type<RulesState> type() { return TYPE; }
    }

    public record ProductEdit(String id, boolean enabled, int price, PurchaseLimits limits, ShopSettings settings) implements CustomPacketPayload {
        public static final Type<ProductEdit> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "product_edit"));
        private static final StreamCodec<RegistryFriendlyByteBuf, ProductEdit> CODEC = StreamCodec.of(
            (buf, edit) -> {
                buf.writeUtf(edit.id, 64);
                buf.writeBoolean(edit.enabled);
                buf.writeVarInt(edit.price);
                PurchaseLimits.write(buf, edit.limits);
                buf.writeBoolean(edit.settings != null);
                if (edit.settings != null) ShopSettings.write(buf, edit.settings);
            },
            buf -> new ProductEdit(buf.readUtf(64), buf.readBoolean(), buf.readVarInt(), PurchaseLimits.read(buf),
                buf.readBoolean() ? ShopSettings.read(buf) : null));

        @Override public Type<ProductEdit> type() { return TYPE; }
    }

    public record Edit(Kind kind, String id, boolean enabled, int value) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "admin_edit_v7"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Edit> CODEC = StreamCodec.of(
            (buf, edit) -> {
                buf.writeEnum(edit.kind()); buf.writeUtf(edit.id(), 64);
                buf.writeBoolean(edit.enabled()); buf.writeVarInt(edit.value());
            },
            buf -> new Edit(buf.readEnum(Kind.class), buf.readUtf(64), buf.readBoolean(), buf.readVarInt()));

        @Override public Type<Edit> type() { return TYPE; }
    }

    public enum Effect {
        SPEED("Скорость"),
        JUMP_BOOST("Прыгучесть"),
        HASTE("Спешка"),
        SLOW_FALLING("Плавное падение"),
        NIGHT_VISION("Ночное зрение"),
        WATER_BREATHING("Подводное дыхание"),
        FIRE_RESISTANCE("Огнестойкость"),
        REGENERATION("Регенерация"),
        STRENGTH("Сила"),
        RESISTANCE("Сопротивление"),
        SLOWNESS("Замедление"),
        WEAKNESS("Слабость"),
        MINING_FATIGUE("Утомление"),
        INSTANT_HEALTH("Мгновенное исцеление"),
        INSTANT_DAMAGE("Мгновенный урон"),
        NAUSEA("Тошнота"),
        INVISIBILITY("Невидимость"),
        BLINDNESS("Слепота"),
        HUNGER("Голод"),
        POISON("Отравление"),
        WITHER("Иссушение"),
        HEALTH_BOOST("Прилив здоровья"),
        ABSORPTION("Поглощение"),
        SATURATION("Насыщение"),
        GLOWING("Свечение"),
        LEVITATION("Левитация"),
        LUCK("Удача"),
        UNLUCK("Невезение"),
        CONDUIT_POWER("Морская сила"),
        DOLPHINS_GRACE("Грация дельфина"),
        BAD_OMEN("Дурное знамение"),
        HERO_OF_THE_VILLAGE("Герой деревни"),
        DARKNESS("Тьма"),
        TRIAL_OMEN("Знамение испытания"),
        RAID_OMEN("Знамение рейда"),
        WIND_CHARGED("Заряженность ветром"),
        WEAVING("Плетение"),
        OOZING("Сочение"),
        INFESTED("Заражение"),
        BREATH_OF_THE_NAUTILUS("Дыхание наутилуса"),
        CRAFT_LOCK("Запрет крафта", "craft_lock", "crafting_table"),
        FURNACE_LOCK("Запрет плавки", "furnace_lock", "furnace"),
        SCATTER("Случайный телепорт", "nearby_scatter", "ender_pearl"),
        SWAP_ALL("Общая рокировка", "swap_all", "ender_eye"),
        SWAP_PAIR("Рокировка двоих", "rally", "ender_pearl"),
        SCATTER_FAR("Врассыпную", "scatter", "chorus_fruit"),
        SCATTER_SHORT("Малый разброс", "scatter_short", "popped_chorus_fruit"),
        GATHER("Дальний сбор", "gather", "lodestone"),
        WITCHES("Ведьма за спиной", "witches", "witch_spawn_egg"),
        RANDOM_BIOME("Случайный биом", "biome", "compass"),
        RANDOM_STRUCTURE("Случайная постройка", "structure", "filled_map"),
        TRADER("Странствующий торговец", "wandering_trader", "lead"),
        DUNGEON_CHEST("Сундук из данжа", "dungeon_chest", "chest"),
        SPARK("Золотые искры", "spark", "glowstone_dust"),
        HEART("Сердечки", "heart", "poppy"),
        MUSIC("Музыкальные ноты", "music", "note_block"),
        SNOW("Снежинки", "snow", "snowball"),
        FLAME("Огонь душ", "flame", "soul_torch"),
        STARS("Сияние аметиста", "stars", "amethyst_shard"),
        SAKURA("Цветение сакуры", "sakura", "pink_petals"),
        FIREFLIES("Танец светлячков", "fireflies", "firefly_bush"),
        AURORA("Северное сияние", "aurora", "prismarine_crystals"),
        PINK_SKULLS("Розовые черепки", "pink_skulls", "skeleton_skull");

        public final String title;
        public final String path;
        public final String art;
        public final String icon;

        public boolean potion() { return ordinal() < CRAFT_LOCK.ordinal(); }

        public boolean cosmetic() { return ordinal() >= SPARK.ordinal(); }

        public boolean hasDuration() {
            return this == CRAFT_LOCK || this == FURNACE_LOCK || this == WITCHES || potion()
                && this != INSTANT_HEALTH && this != INSTANT_DAMAGE && this != SATURATION;
        }

        public boolean distanceBased() {
            return this == SCATTER || this == SCATTER_SHORT || this == SCATTER_FAR || this == GATHER;
        }

        public long defaultMinDistance() {
            return switch (this) {
                case SCATTER -> 3;
                case SCATTER_SHORT -> 200;
                case SCATTER_FAR -> 2000;
                case GATHER -> 1000;
                default -> 0;
            };
        }

        public long defaultMaxDistance() {
            return switch (this) {
                case SCATTER -> 12;
                case SCATTER_SHORT -> 500;
                case SCATTER_FAR, GATHER -> 10_000;
                default -> 0;
            };
        }

        Effect(String title) { this(title, "", ""); }

        Effect(String title, String art, String icon) {
            this.title = title;
            this.path = name().toLowerCase(java.util.Locale.ROOT);
            this.art = art;
            this.icon = "minecraft:" + icon;
        }
    }

    public record EventEffect(Effect effect, int level, long minDistance, long maxDistance, int duration, int witches) {
        public EventEffect {
            if (effect != null && minDistance == 0 && maxDistance == 0) {
                minDistance = effect.defaultMinDistance();
                maxDistance = effect.defaultMaxDistance();
            }
            if (effect == Effect.WITCHES && witches == 0) witches = 1;
        }

        public EventEffect(Effect effect, int level) { this(effect, level, 0, 0, 0, 0); }

        public EventEffect withLevel(int value) { return new EventEffect(effect, value, minDistance, maxDistance, duration, witches); }
        public EventEffect withDistance(long min, long max) { return new EventEffect(effect, level, min, max, duration, witches); }
        public EventEffect withDuration(int seconds) { return new EventEffect(effect, level, minDistance, maxDistance, seconds, witches); }
        public EventEffect withWitches(int count) { return new EventEffect(effect, level, minDistance, maxDistance, duration, count); }

        public int durationOr(int fallback) { return duration == 0 ? fallback : duration; }
    }

    public record Event(String id, String title, boolean enabled, int chance,
                        int duration, Effect effect, int level, List<EventEffect> extraEffects,
                        long minDistance, long maxDistance, int effectDuration, int witches) {
        public static final int MAX_EFFECTS = 8;

        public Event {
            extraEffects = extraEffects == null ? List.of() : List.copyOf(extraEffects);
            if (effect != null && minDistance == 0 && maxDistance == 0) {
                minDistance = effect.defaultMinDistance();
                maxDistance = effect.defaultMaxDistance();
            }
        }

        public Event(String id, String title, boolean enabled, int chance, int duration, Effect effect, int level) {
            this(id, title, enabled, chance, duration, effect, level, List.of(), 0, 0, 0, 0);
        }

        public Event(String id, String title, boolean enabled, int chance, int duration, List<EventEffect> effects) {
            this(id, title, enabled, chance, duration, effects.getFirst().effect(), effects.getFirst().level(),
                effects.subList(1, effects.size()), effects.getFirst().minDistance(), effects.getFirst().maxDistance(),
                effects.getFirst().duration(), effects.getFirst().witches());
        }

        public static boolean validDistance(long min, long max) {
            return min >= 1 && min <= max;
        }

        public List<EventEffect> effects() {
            var effects = new ArrayList<EventEffect>(1 + extraEffects.size());
            effects.add(new EventEffect(effect, level, minDistance, maxDistance, effectDuration, witches));
            effects.addAll(extraEffects);
            return List.copyOf(effects);
        }
        public static final int LIMIT = 32;
        public static final int NAME_LIMIT = 48;
        public static final int MAX_DURATION = 3600;
        public static final int MAX_LEVEL = 100;

        public boolean valid() {
            return title != null && !title.isBlank() && title.length() <= NAME_LIMIT
                && title.codePoints().noneMatch(Character::isISOControl)
                && chance >= 0 && chance <= 100
                && duration >= 1 && duration <= MAX_DURATION && validEffects();
        }

        private boolean validEffects() {
            if (extraEffects.size() >= MAX_EFFECTS) return false;
            var seen = EnumSet.noneOf(Effect.class);
            return effects().stream().allMatch(entry -> entry.effect() != null && !entry.effect().cosmetic() && seen.add(entry.effect())
                && entry.level() >= 1 && entry.level() <= (entry.effect().potion() ? MAX_LEVEL : 1)
                && (!entry.effect().distanceBased() || validDistance(entry.minDistance(), entry.maxDistance()))
                && entry.duration() >= 0 && entry.duration() <= (entry.effect().hasDuration() ? MAX_DURATION : 0)
                && (entry.effect() == Effect.WITCHES ? entry.witches() >= 1 && entry.witches() <= MAX_WITCHES
                    : entry.witches() == 0));
        }

        private static void write(RegistryFriendlyByteBuf buf, Event event) {
            buf.writeUtf(event.id, 36);
            buf.writeUtf(event.title, NAME_LIMIT);
            buf.writeBoolean(event.enabled);
            buf.writeVarInt(event.chance);
            buf.writeVarInt(event.duration);
            buf.writeEnum(event.effect);
            buf.writeVarInt(event.level);
            buf.writeVarInt(event.extraEffects.size());
            for (var entry : event.extraEffects) {
                buf.writeEnum(entry.effect());
                buf.writeVarInt(entry.level());
                buf.writeVarLong(entry.minDistance());
                buf.writeVarLong(entry.maxDistance());
                buf.writeVarInt(entry.duration());
                buf.writeVarInt(entry.witches());
            }
            buf.writeVarLong(event.minDistance);
            buf.writeVarLong(event.maxDistance);
            buf.writeVarInt(event.effectDuration);
            buf.writeVarInt(event.witches);
        }

        private static Event read(RegistryFriendlyByteBuf buf) {
            String id = buf.readUtf(36);
            String title = buf.readUtf(NAME_LIMIT);
            boolean enabled = buf.readBoolean();
            int chance = buf.readVarInt();
            int duration = buf.readVarInt();
            var effect = buf.readEnum(Effect.class);
            int level = buf.readVarInt();
            int count = buf.readVarInt();
            if (count < 0 || count >= MAX_EFFECTS) throw new DecoderException("Invalid event effect count");
            var extras = new ArrayList<EventEffect>(count);
            for (int i = 0; i < count; i++) {
                extras.add(new EventEffect(buf.readEnum(Effect.class), buf.readVarInt(), buf.readVarLong(),
                    buf.readVarLong(), buf.readVarInt(), buf.readVarInt()));
            }
            return new Event(id, title, enabled, chance, duration, effect, level, extras,
                buf.readVarLong(), buf.readVarLong(), buf.readVarInt(), buf.readVarInt());
        }
    }

    public record Template(String id, String title, List<Event> events) {
        public static final int LIMIT = 12;
        public static final int NAME_LIMIT = 32;

        public static boolean validTitle(String title) {
            return title != null && !title.isBlank() && title.length() <= NAME_LIMIT
                && title.codePoints().noneMatch(Character::isISOControl);
        }

        private static void write(RegistryFriendlyByteBuf buf, Template template) {
            buf.writeUtf(template.id, 36);
            buf.writeUtf(template.title, NAME_LIMIT);
            buf.writeVarInt(template.events.size());
            for (var event : template.events) Event.write(buf, event);
        }

        private static Template read(RegistryFriendlyByteBuf buf) {
            String id = buf.readUtf(36);
            String title = buf.readUtf(NAME_LIMIT);
            int count = buf.readVarInt();
            if (count < 0 || count > Event.LIMIT) throw new DecoderException("Invalid event count");
            var events = new ArrayList<Event>(count);
            for (int index = 0; index < count; index++) events.add(Event.read(buf));
            return new Template(id, title, List.copyOf(events));
        }
    }

    /** New order of the events of a template: event ids, first to last. Events not listed keep their relative order at the end. */
    public record EventOrder(String templateId, List<String> ids) implements CustomPacketPayload {
        public static final Type<EventOrder> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "event_order"));
        private static final StreamCodec<RegistryFriendlyByteBuf, EventOrder> CODEC = StreamCodec.of(
            (buf, order) -> {
                buf.writeUtf(order.templateId, 36);
                buf.writeVarInt(order.ids.size());
                for (String id : order.ids) buf.writeUtf(id, 36);
            },
            buf -> {
                String template = buf.readUtf(36);
                int count = buf.readVarInt();
                if (count < 0 || count > Event.LIMIT) throw new DecoderException("Invalid event order");
                var ids = new ArrayList<String>(count);
                for (int i = 0; i < count; i++) ids.add(buf.readUtf(36));
                return new EventOrder(template, List.copyOf(ids));
            });

        @Override public Type<EventOrder> type() { return TYPE; }
    }

    /** Operator test of an event on the operator only: potion effects are applied, start=false removes them again. */
    public record EventTest(Event event, boolean start) implements CustomPacketPayload {
        public static final Type<EventTest> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "event_test"));
        private static final StreamCodec<RegistryFriendlyByteBuf, EventTest> CODEC = StreamCodec.of(
            (buf, test) -> {
                Event.write(buf, test.event);
                buf.writeBoolean(test.start);
            },
            buf -> new EventTest(Event.read(buf), buf.readBoolean()));

        @Override public Type<EventTest> type() { return TYPE; }
    }

    public enum TemplateAction { CREATE, RENAME, ACTIVATE, DELETE }

    public record TemplateEdit(TemplateAction action, String id, String title) implements CustomPacketPayload {
        public static final Type<TemplateEdit> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "event_template_edit"));
        private static final StreamCodec<RegistryFriendlyByteBuf, TemplateEdit> CODEC = StreamCodec.of(
            (buf, edit) -> {
                buf.writeEnum(edit.action);
                buf.writeUtf(edit.id, 36);
                buf.writeUtf(edit.title, Template.NAME_LIMIT);
            },
            buf -> new TemplateEdit(buf.readEnum(TemplateAction.class), buf.readUtf(36), buf.readUtf(Template.NAME_LIMIT)));

        @Override public Type<TemplateEdit> type() { return TYPE; }
    }

    public record EventEdit(String templateId, Event event, boolean delete) implements CustomPacketPayload {
        public static final Type<EventEdit> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "event_edit_v7"));
        private static final StreamCodec<RegistryFriendlyByteBuf, EventEdit> CODEC = StreamCodec.of(
            (buf, edit) -> {
                buf.writeUtf(edit.templateId, 36);
                Event.write(buf, edit.event);
                buf.writeBoolean(edit.delete);
            },
            buf -> new EventEdit(buf.readUtf(36), Event.read(buf), buf.readBoolean()));

        @Override public Type<EventEdit> type() { return TYPE; }
    }

    /** Tiers of a Bingo list, best to worst. Their order is fixed by the wire format. */
    public static final List<String> POOL_TIERS = List.of("S", "A", "B", "C", "D");
    public static final int POOL_ROW_LIMIT = 2000;
    public static final int POOL_CATEGORY_LIMIT = 16;

    /** One Bingo list (items, advancements, ...) with enabled and total counts per tier in POOL_TIERS order. */
    public record PoolCategory(String id, String label, List<Integer> enabled, List<Integer> total) {
        private static void write(RegistryFriendlyByteBuf buf, PoolCategory category) {
            buf.writeUtf(category.id, 64);
            buf.writeUtf(category.label, 64);
            for (int tier = 0; tier < POOL_TIERS.size(); tier++) {
                buf.writeVarInt(category.enabled.get(tier));
                buf.writeVarInt(category.total.get(tier));
            }
        }

        private static PoolCategory read(RegistryFriendlyByteBuf buf) {
            String id = buf.readUtf(64);
            String label = buf.readUtf(64);
            var enabled = new ArrayList<Integer>(POOL_TIERS.size());
            var total = new ArrayList<Integer>(POOL_TIERS.size());
            for (int tier = 0; tier < POOL_TIERS.size(); tier++) {
                enabled.add(buf.readVarInt());
                total.add(buf.readVarInt());
            }
            return new PoolCategory(id, label, List.copyOf(enabled), List.copyOf(total));
        }
    }

    /** One possible card objective. The name is a component so that the client translates it itself. */
    public record PoolEntry(String id, Component name, String icon, boolean enabled, String from, int recent) {
        /** An entry that has not been moved to another tier and was not in a recent match. */
        public PoolEntry(String id, Component name, String icon, boolean enabled) {
            this(id, name, icon, enabled, "", 0);
        }


        private static void write(RegistryFriendlyByteBuf buf, PoolEntry entry) {
            buf.writeUtf(entry.id, 128);
            ComponentSerialization.STREAM_CODEC.encode(buf, entry.name);
            buf.writeUtf(entry.icon, 128);
            buf.writeBoolean(entry.enabled);
            buf.writeUtf(entry.from, 1);
            buf.writeVarInt(entry.recent);
        }

        private static PoolEntry read(RegistryFriendlyByteBuf buf) {
            return new PoolEntry(buf.readUtf(128), ComponentSerialization.STREAM_CODEC.decode(buf), buf.readUtf(128),
                buf.readBoolean(), buf.readUtf(1), buf.readVarInt());
        }
    }

    /** Asks for one tier of one list. An empty category means "the first list that has objectives". */
    public record PoolRequest(String category, String tier) implements CustomPacketPayload {
        public static final Type<PoolRequest> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "bingo_pool_request"));
        private static final StreamCodec<RegistryFriendlyByteBuf, PoolRequest> CODEC = StreamCodec.of(
            (buf, request) -> {
                buf.writeUtf(request.category, 64);
                buf.writeUtf(request.tier, 1);
            },
            buf -> new PoolRequest(buf.readUtf(64), buf.readUtf(1)));

        @Override public Type<PoolRequest> type() { return TYPE; }
    }

    public static final String POOL_RESET_MOVE = "=";

    /**
     * Switches one objective or moves it to another tier. {@code tier} is the tier the row is shown in now. An empty id
     * with enabled=true switches every objective of the tier back on. {@code move} is empty (no move), a target tier
     * letter, or POOL_RESET_MOVE (put the objective back into its own tier; with an empty id: every moved objective of
     * the tier).
     */
    public record PoolEdit(String category, String tier, String id, boolean enabled, String move) implements CustomPacketPayload {
        public PoolEdit(String category, String tier, String id, boolean enabled) {
            this(category, tier, id, enabled, "");
        }

        public static final Type<PoolEdit> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "bingo_pool_edit"));
        private static final StreamCodec<RegistryFriendlyByteBuf, PoolEdit> CODEC = StreamCodec.of(
            (buf, edit) -> {
                buf.writeUtf(edit.category, 64);
                buf.writeUtf(edit.tier, 1);
                buf.writeUtf(edit.id, 128);
                buf.writeBoolean(edit.enabled);
                buf.writeUtf(edit.move, 1);
            },
            buf -> new PoolEdit(buf.readUtf(64), buf.readUtf(1), buf.readUtf(128), buf.readBoolean(), buf.readUtf(1)));

        @Override public Type<PoolEdit> type() { return TYPE; }
    }

    public static final String POOL_SETTING_REPEAT = "repeat";
    public static final String POOL_SETTING_RESET_HISTORY = "reset_history";
    /** Variety between matches: how strongly objectives of recent matches are avoided (0 usual, 1 rarer, 2 much rarer). */
    public static final int POOL_HISTORY = 3;

    /** A setting of the pool window: POOL_SETTING_REPEAT with value 0..2, or POOL_SETTING_RESET_HISTORY. */
    public record PoolSetting(String key, int value, String category, String tier) implements CustomPacketPayload {
        public static final Type<PoolSetting> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "bingo_pool_setting"));
        private static final StreamCodec<RegistryFriendlyByteBuf, PoolSetting> CODEC = StreamCodec.of(
            (buf, setting) -> {
                buf.writeUtf(setting.key, 32);
                buf.writeVarInt(setting.value);
                buf.writeUtf(setting.category, 64);
                buf.writeUtf(setting.tier, 1);
            },
            buf -> new PoolSetting(buf.readUtf(32), buf.readVarInt(), buf.readUtf(64), buf.readUtf(1)));

        @Override public Type<PoolSetting> type() { return TYPE; }
    }

    /** The answer to a request or an edit: all lists with their counters plus the rows of the requested tier. */
    public record PoolPage(String category, String tier, List<PoolCategory> categories, List<PoolEntry> entries,
                           boolean available, String message, int repeatStrength) implements CustomPacketPayload {
        public PoolPage(String category, String tier, List<PoolCategory> categories, List<PoolEntry> entries,
                        boolean available, String message) {
            this(category, tier, categories, entries, available, message, 2);
        }

        public static final Type<PoolPage> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "bingo_pool_page"));
        private static final StreamCodec<RegistryFriendlyByteBuf, PoolPage> CODEC = StreamCodec.of(
            (buf, page) -> {
                buf.writeUtf(page.category, 64);
                buf.writeUtf(page.tier, 1);
                buf.writeVarInt(page.categories.size());
                for (var category : page.categories) PoolCategory.write(buf, category);
                buf.writeVarInt(page.entries.size());
                for (var entry : page.entries) PoolEntry.write(buf, entry);
                buf.writeBoolean(page.available);
                buf.writeUtf(page.message, 200);
                buf.writeVarInt(page.repeatStrength);
            },
            buf -> {
                String category = buf.readUtf(64);
                String tier = buf.readUtf(1);
                int categoryCount = buf.readVarInt();
                if (categoryCount < 0 || categoryCount > POOL_CATEGORY_LIMIT) throw new DecoderException("Invalid list count");
                var categories = new ArrayList<PoolCategory>(categoryCount);
                for (int i = 0; i < categoryCount; i++) categories.add(PoolCategory.read(buf));
                int entryCount = buf.readVarInt();
                if (entryCount < 0 || entryCount > POOL_ROW_LIMIT) throw new DecoderException("Invalid objective count");
                var entries = new ArrayList<PoolEntry>(entryCount);
                for (int i = 0; i < entryCount; i++) entries.add(PoolEntry.read(buf));
                return new PoolPage(category, tier, List.copyOf(categories), List.copyOf(entries), buf.readBoolean(), buf.readUtf(200), buf.readVarInt());
            });

        @Override public Type<PoolPage> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(PoolPage.TYPE, PoolPage.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PoolRequest.TYPE, PoolRequest.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PoolEdit.TYPE, PoolEdit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PoolSetting.TYPE, PoolSetting.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RulesState.TYPE, RulesState.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Edit.TYPE, Edit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ShopEdit.TYPE, ShopEdit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ProductEdit.TYPE, ProductEdit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(EventEdit.TYPE, EventEdit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TemplateEdit.TYPE, TemplateEdit.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(EventOrder.TYPE, EventOrder.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(EventTest.TYPE, EventTest.CODEC);
    }

    private AdminWire() {}
}
