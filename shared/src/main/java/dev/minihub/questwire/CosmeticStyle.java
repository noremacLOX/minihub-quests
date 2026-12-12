package dev.minihub.questwire;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record CosmeticStyle(int intensity, int radius, int height, int speed, int interval, int spread,
                            int noteCount, int noteColors) {
    public static final CosmeticStyle DEFAULT = new CosmeticStyle(100, 100, 0, 100, 8, 100);

    public CosmeticStyle {
        if (noteColors == 0) noteColors = NoteColor.ALL;
    }

    public CosmeticStyle(int intensity, int radius, int height, int speed, int interval, int spread) {
        this(intensity, radius, height, speed, interval, spread, 0, NoteColor.ALL);
    }

    public int notesPerBurst() {
        return noteCount == 0 ? Math.max(1, Math.round(5 * intensity / 100f)) : noteCount;
    }

    public CosmeticStyle withNotes(int count, int colors) {
        return new CosmeticStyle(intensity, radius, height, speed, interval, spread, count, colors);
    }

    public enum NoteColor {
        RED("Красный", 6), ORANGE("Оранжевый", 4), YELLOW("Жёлтый", 2), GREEN("Зелёный", 0),
        CYAN("Бирюзовый", 18), BLUE("Синий", 15), PURPLE("Фиолетовый", 12), PINK("Розовый", 9);

        public static final int ALL = (1 << values().length) - 1;
        public final String title;
        public final float hue;

        NoteColor(String title, int note) {
            this.title = title;
            this.hue = note / 24f;
        }

        public int bit() { return 1 << ordinal(); }

        public int rgb() {
            return 0xFF000000 | channel(hue) << 16 | channel(hue + 1f / 3) << 8 | channel(hue + 2f / 3);
        }

        private static int channel(float value) {
            return Math.round((float) Math.max(0, Math.sin(value * Math.TAU) * .65 + .35) * 255);
        }
    }

    public enum Parameter {
        INTENSITY("Интенсивность", 10, 200, "%"),
        RADIUS("Радиус", 0, 300, "%"),
        HEIGHT("Высота", -50, 200, " см"),
        SPEED("Скорость", 0, 200, "%"),
        INTERVAL("Интервал", 4, 40, " тик."),
        SPREAD("Разброс по высоте", 0, 200, "%"),
        NOTE_COUNT("Нот за появление", 1, 10, "");

        public final String title;
        public final int min;
        public final int max;
        public final String unit;

        Parameter(String title, int min, int max, String unit) {
            this.title = title;
            this.min = min;
            this.max = max;
            this.unit = unit;
        }
    }

    public int value(Parameter parameter) {
        return switch (parameter) {
            case INTENSITY -> intensity;
            case RADIUS -> radius;
            case HEIGHT -> height;
            case SPEED -> speed;
            case INTERVAL -> interval;
            case SPREAD -> spread;
            case NOTE_COUNT -> notesPerBurst();
        };
    }

    public CosmeticStyle with(Parameter parameter, int value) {
        return new CosmeticStyle(parameter == Parameter.INTENSITY ? value : intensity,
            parameter == Parameter.RADIUS ? value : radius, parameter == Parameter.HEIGHT ? value : height,
            parameter == Parameter.SPEED ? value : speed, parameter == Parameter.INTERVAL ? value : interval,
            parameter == Parameter.SPREAD ? value : spread,
            parameter == Parameter.NOTE_COUNT ? value : noteCount, noteColors);
    }

    public boolean valid() {
        for (var parameter : Parameter.values()) {
            int value = value(parameter);
            if (value < parameter.min || value > parameter.max) return false;
        }
        return noteCount >= 0 && (noteColors & ~NoteColor.ALL) == 0;
    }

    private static void write(RegistryFriendlyByteBuf buf, CosmeticStyle style) {
        buf.writeVarInt(style.intensity);
        buf.writeVarInt(style.radius);
        buf.writeVarInt(style.height);
        buf.writeVarInt(style.speed);
        buf.writeVarInt(style.interval);
        buf.writeVarInt(style.spread);
    }

    private static CosmeticStyle read(RegistryFriendlyByteBuf buf) {
        return new CosmeticStyle(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
            buf.readVarInt(), buf.readVarInt());
    }

    public record Request(long view, String id, boolean save, CosmeticStyle style) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "cosmetic_style_request"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
            (buf, request) -> {
                buf.writeVarLong(request.view);
                buf.writeUtf(request.id, 64);
                buf.writeBoolean(request.save);
                write(buf, request.style);
            },
            buf -> new Request(buf.readVarLong(), buf.readUtf(64), buf.readBoolean(), read(buf)));

        @Override public Type<Request> type() { return TYPE; }
    }

    public record State(long view, String id, CosmeticStyle style, String message) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "cosmetic_style_state"));
        private static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
            (buf, state) -> {
                buf.writeVarLong(state.view);
                buf.writeUtf(state.id, 64);
                write(buf, state.style);
                buf.writeUtf(state.message, 100);
            },
            buf -> new State(buf.readVarLong(), buf.readUtf(64), read(buf), buf.readUtf(100)));

        @Override public Type<State> type() { return TYPE; }
    }

    public record RequestV2(Request request) implements CustomPacketPayload {
        public static final Type<RequestV2> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "cosmetic_style_request_v2"));
        private static final StreamCodec<RegistryFriendlyByteBuf, RequestV2> CODEC = StreamCodec.of(
            (buf, packet) -> {
                Request.CODEC.encode(buf, packet.request);
                writeNotes(buf, packet.request.style);
            },
            buf -> {
                var request = Request.CODEC.decode(buf);
                return new RequestV2(new Request(request.view, request.id, request.save, readNotes(buf, request.style)));
            });

        @Override public Type<RequestV2> type() { return TYPE; }
    }

    public record StateV2(State state) implements CustomPacketPayload {
        public static final Type<StateV2> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "cosmetic_style_state_v2"));
        private static final StreamCodec<RegistryFriendlyByteBuf, StateV2> CODEC = StreamCodec.of(
            (buf, packet) -> {
                State.CODEC.encode(buf, packet.state);
                writeNotes(buf, packet.state.style);
            },
            buf -> {
                var state = State.CODEC.decode(buf);
                return new StateV2(new State(state.view, state.id, readNotes(buf, state.style), state.message));
            });

        @Override public Type<StateV2> type() { return TYPE; }
    }

    private static void writeNotes(RegistryFriendlyByteBuf buf, CosmeticStyle style) {
        buf.writeVarInt(style.noteCount);
        buf.writeVarInt(style.noteColors);
    }

    private static CosmeticStyle readNotes(RegistryFriendlyByteBuf buf, CosmeticStyle base) {
        return base.withNotes(buf.readVarInt(), buf.readVarInt());
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RequestV2.TYPE, RequestV2.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StateV2.TYPE, StateV2.CODEC);
    }
}
