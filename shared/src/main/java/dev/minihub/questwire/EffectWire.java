package dev.minihub.questwire;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Payloads of the custom effects feature. Every blob is at most 6 KiB, so no chunking is needed. */
public final class EffectWire {
    private EffectWire() {}

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("minihub_quests", path));
    }

    public static void writeDef(RegistryFriendlyByteBuf buf, EffectDef d) {
        buf.writeUtf(d.id(), 16);
        buf.writeUtf(d.name(), 96);
        buf.writeVarInt(d.kind().ordinal());
        buf.writeVarInt(d.frames());
        buf.writeVarInt(d.fps());
        buf.writeUtf(d.particle(), 40);
        buf.writeInt(d.rgb());
        var m = d.motion();
        buf.writeVarInt(m.preset().ordinal());
        buf.writeVarInt(m.count());
        buf.writeVarInt(m.speed());
        buf.writeVarInt(m.size());
        buf.writeVarInt(m.height() + 100);
        buf.writeVarInt(m.spread());
        buf.writeBoolean(m.glow());
        buf.writeBoolean(m.fade());
        buf.writeVarInt(d.sound().ordinal());
        buf.writeVarInt(d.price());
        buf.writeBoolean(d.sold());
        buf.writeUtf(d.author(), 64);
        buf.writeVarInt(d.rev());
        buf.writeUtf(d.hash(), 16);
    }

    public static EffectDef readDef(RegistryFriendlyByteBuf buf) {
        String id = buf.readUtf(16);
        String name = buf.readUtf(96);
        var kind = pick(EffectDef.Kind.values(), buf.readVarInt());
        int frames = buf.readVarInt();
        int fps = buf.readVarInt();
        String particle = buf.readUtf(40);
        int rgb = buf.readInt();
        var motion = new EffectDef.Motion(pick(EffectDef.Preset.values(), buf.readVarInt()), buf.readVarInt(), buf.readVarInt(),
            buf.readVarInt(), buf.readVarInt() - 100, buf.readVarInt(), buf.readBoolean(), buf.readBoolean());
        var sound = pick(EffectDef.Sound.values(), buf.readVarInt());
        return new EffectDef(id, name, kind, frames, fps, particle, rgb, motion, sound, buf.readVarInt(), buf.readBoolean(),
            buf.readUtf(64), buf.readVarInt(), buf.readUtf(16)).normalized();
    }

    private static <E> E pick(E[] values, int index) { return values[Math.clamp(index, 0, values.length - 1)]; }

    private static <T> void writeList(RegistryFriendlyByteBuf buf, List<T> list, java.util.function.BiConsumer<RegistryFriendlyByteBuf, T> w) {
        buf.writeVarInt(list.size());
        for (T item : list) w.accept(buf, item);
    }

    private static <T> List<T> readList(RegistryFriendlyByteBuf buf, int max, java.util.function.Function<RegistryFriendlyByteBuf, T> r) {
        int n = buf.readVarInt();
        if (n < 0 || n > max) throw new IllegalArgumentException("list too long");
        var list = new ArrayList<T>(n);
        for (int i = 0; i < n; i++) list.add(r.apply(buf));
        return list;
    }

    /** S2C: every approved custom effect (public data, at most 16). */
    public record Manifest(List<EffectDef> effects) implements CustomPacketPayload {
        public static final Type<Manifest> TYPE = payloadType("effect_manifest");
        static final StreamCodec<RegistryFriendlyByteBuf, Manifest> CODEC = StreamCodec.of(
            (buf, p) -> writeList(buf, p.effects, EffectWire::writeDef),
            buf -> new Manifest(readList(buf, EffectDef.MAX_CUSTOM, EffectWire::readDef)));
        @Override public Type<Manifest> type() { return TYPE; }
    }

    /** S2C: texture bytes for one hash. */
    public record Tex(String hash, byte[] png) implements CustomPacketPayload {
        public static final Type<Tex> TYPE = payloadType("effect_tex");
        static final StreamCodec<RegistryFriendlyByteBuf, Tex> CODEC = StreamCodec.of(
            (buf, p) -> { buf.writeUtf(p.hash, 16); buf.writeByteArray(p.png); },
            buf -> new Tex(buf.readUtf(16), buf.readByteArray(EffectPng.MAX_BYTES)));
        @Override public Type<Tex> type() { return TYPE; }
    }

    /** S2C: effect worn by an entity (empty id = none). */
    public record Aura(int entityId, String effectId) implements CustomPacketPayload {
        public static final Type<Aura> TYPE = payloadType("effect_aura");
        static final StreamCodec<RegistryFriendlyByteBuf, Aura> CODEC = StreamCodec.of(
            (buf, p) -> { buf.writeVarInt(p.entityId); buf.writeUtf(p.effectId, 16); },
            buf -> new Aura(buf.readVarInt(), buf.readUtf(16)));
        @Override public Type<Aura> type() { return TYPE; }
    }

    /** S2C: short result text for the editor, shop and admin list. */
    public record Result(String code, String message) implements CustomPacketPayload {
        public static final Type<Result> TYPE = payloadType("effect_result");
        static final StreamCodec<RegistryFriendlyByteBuf, Result> CODEC = StreamCodec.of(
            (buf, p) -> { buf.writeUtf(p.code, 24); buf.writeUtf(p.message, 200); },
            buf -> new Result(buf.readUtf(24), buf.readUtf(200)));
        @Override public Type<Result> type() { return TYPE; }
    }

    public record Builtin(String id, String name, int price, boolean sold) {}
    public record Pending(String pid, EffectDef def, String author, int ageMinutes) {}

    /** S2C, operator only: built-in rows, custom effects and the submissions queue. */
    public record AdminState(List<Builtin> builtins, List<EffectDef> customs, List<Pending> pending) implements CustomPacketPayload {
        public static final Type<AdminState> TYPE = payloadType("effect_admin_state");
        static final StreamCodec<RegistryFriendlyByteBuf, AdminState> CODEC = StreamCodec.of(
            (buf, p) -> {
                writeList(buf, p.builtins, (b, x) -> { b.writeUtf(x.id, 32); b.writeUtf(x.name, 96); b.writeVarInt(x.price); b.writeBoolean(x.sold); });
                writeList(buf, p.customs, EffectWire::writeDef);
                writeList(buf, p.pending, (b, x) -> { b.writeUtf(x.pid, 24); writeDef(b, x.def); b.writeUtf(x.author, 64); b.writeVarInt(x.ageMinutes); });
            },
            buf -> new AdminState(
                readList(buf, 64, b -> new Builtin(b.readUtf(32), b.readUtf(96), b.readVarInt(), b.readBoolean())),
                readList(buf, EffectDef.MAX_CUSTOM, EffectWire::readDef),
                readList(buf, 64, b -> new Pending(b.readUtf(24), readDef(b), b.readUtf(64), b.readVarInt()))));
        @Override public Type<AdminState> type() { return TYPE; }
    }

    /** C2S: ask for hashes not in the local cache (at most 8). */
    public record TexRequest(List<String> hashes) implements CustomPacketPayload {
        public static final Type<TexRequest> TYPE = payloadType("effect_tex_request");
        static final StreamCodec<RegistryFriendlyByteBuf, TexRequest> CODEC = StreamCodec.of(
            (buf, p) -> writeList(buf, p.hashes, (b, h) -> b.writeUtf(h, 16)),
            buf -> new TexRequest(readList(buf, 8, b -> b.readUtf(16))));
        @Override public Type<TexRequest> type() { return TYPE; }
    }

    /** C2S: try an effect on for a few seconds (lobby only); empty id stops it. */
    public record TryOn(String id) implements CustomPacketPayload {
        public static final Type<TryOn> TYPE = payloadType("effect_tryon");
        static final StreamCodec<RegistryFriendlyByteBuf, TryOn> CODEC = StreamCodec.of(
            (buf, p) -> buf.writeUtf(p.id, 32), buf -> new TryOn(buf.readUtf(32)));
        @Override public Type<TryOn> type() { return TYPE; }
    }

    /** C2S: player submission for review. */
    public record Submit(EffectDef def, byte[] png) implements CustomPacketPayload {
        public static final Type<Submit> TYPE = payloadType("effect_submit");
        static final StreamCodec<RegistryFriendlyByteBuf, Submit> CODEC = StreamCodec.of(
            (buf, p) -> { writeDef(buf, p.def); buf.writeByteArray(p.png); },
            buf -> new Submit(readDef(buf), buf.readByteArray(EffectPng.MAX_BYTES)));
        @Override public Type<Submit> type() { return TYPE; }
    }

    /** C2S, operator only: ask for the admin state. */
    public record AdminRequest() implements CustomPacketPayload {
        public static final Type<AdminRequest> TYPE = payloadType("effect_admin_request");
        static final StreamCodec<RegistryFriendlyByteBuf, AdminRequest> CODEC = StreamCodec.of((buf, p) -> { }, buf -> new AdminRequest());
        @Override public Type<AdminRequest> type() { return TYPE; }
    }

    public enum Action { SAVE, DELETE, COPY, SET_SOLD, SET_PRICE, APPROVE, REJECT, IMPORT, SAVE_BUILTIN }

    /** C2S, operator only. Fields unused by an action are empty. SAVE with an empty id creates a new effect. */
    public record AdminEdit(Action action, String id, EffectDef def, byte[] png, String text, int number, boolean flag)
            implements CustomPacketPayload {
        public static final Type<AdminEdit> TYPE = payloadType("effect_admin_edit");
        static final StreamCodec<RegistryFriendlyByteBuf, AdminEdit> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.action.ordinal());
                buf.writeUtf(p.id, 32);
                buf.writeBoolean(p.def != null);
                if (p.def != null) writeDef(buf, p.def);
                buf.writeByteArray(p.png);
                buf.writeUtf(p.text, 120);
                buf.writeVarInt(p.number);
                buf.writeBoolean(p.flag);
            },
            buf -> new AdminEdit(pick(Action.values(), buf.readVarInt()), buf.readUtf(32), buf.readBoolean() ? readDef(buf) : null,
                buf.readByteArray(EffectPng.MAX_BYTES), buf.readUtf(120), buf.readVarInt(), buf.readBoolean()));
        @Override public Type<AdminEdit> type() { return TYPE; }
    }

    public static void register() {
        var s2c = PayloadTypeRegistry.clientboundPlay();
        var c2s = PayloadTypeRegistry.serverboundPlay();
        s2c.register(Manifest.TYPE, Manifest.CODEC);
        s2c.register(Tex.TYPE, Tex.CODEC);
        s2c.register(Aura.TYPE, Aura.CODEC);
        s2c.register(Result.TYPE, Result.CODEC);
        s2c.register(AdminState.TYPE, AdminState.CODEC);
        c2s.register(TexRequest.TYPE, TexRequest.CODEC);
        c2s.register(TryOn.TYPE, TryOn.CODEC);
        c2s.register(Submit.TYPE, Submit.CODEC);
        c2s.register(AdminRequest.TYPE, AdminRequest.CODEC);
        c2s.register(AdminEdit.TYPE, AdminEdit.CODEC);
    }
}
