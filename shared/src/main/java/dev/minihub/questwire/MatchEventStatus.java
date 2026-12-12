package dev.minihub.questwire;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record MatchEventStatus(int nextSeconds, int remainingSeconds, String title, AdminWire.Effect effect)
        implements CustomPacketPayload {
    public static final MatchEventStatus HIDDEN = new MatchEventStatus(-1, 0, "", AdminWire.Effect.SPEED);
    public static final Type<MatchEventStatus> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "match_event_status_v2"));
    private static final StreamCodec<RegistryFriendlyByteBuf, MatchEventStatus> CODEC = StreamCodec.of(
        (buf, status) -> {
            buf.writeVarInt(status.nextSeconds);
            buf.writeVarInt(status.remainingSeconds);
            buf.writeUtf(status.title, AdminWire.Event.NAME_LIMIT);
            buf.writeEnum(status.effect);
        },
        buf -> new MatchEventStatus(buf.readVarInt(), buf.readVarInt(), buf.readUtf(AdminWire.Event.NAME_LIMIT),
            buf.readEnum(AdminWire.Effect.class)));

    public record Combo(int nextSeconds, int remainingSeconds, String title, List<AdminWire.Effect> effects)
            implements CustomPacketPayload {
        public static final Combo HIDDEN = new Combo(-1, 0, "", List.of());
        public static final Type<Combo> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "match_event_status_v3"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Combo> CODEC = StreamCodec.of(
            (buf, status) -> {
                buf.writeVarInt(status.nextSeconds);
                buf.writeVarInt(status.remainingSeconds);
                buf.writeUtf(status.title, AdminWire.Event.NAME_LIMIT);
                buf.writeVarInt(status.effects.size());
                status.effects.forEach(buf::writeEnum);
            },
            buf -> {
                int next = buf.readVarInt();
                int remaining = buf.readVarInt();
                String title = buf.readUtf(AdminWire.Event.NAME_LIMIT);
                int count = buf.readVarInt();
                if (count < 0 || count > AdminWire.Event.MAX_EFFECTS) throw new DecoderException("Invalid event HUD effect count");
                var effects = new ArrayList<AdminWire.Effect>(count);
                for (int i = 0; i < count; i++) effects.add(buf.readEnum(AdminWire.Effect.class));
                return new Combo(next, remaining, title, effects);
            });

        public Combo {
            effects = List.copyOf(effects);
        }

        public MatchEventStatus legacy() {
            return new MatchEventStatus(nextSeconds, remainingSeconds, title,
                effects.isEmpty() ? AdminWire.Effect.SPEED : effects.getFirst());
        }

        @Override public Type<Combo> type() { return TYPE; }
    }

    public Combo asCombo() {
        return new Combo(nextSeconds, remainingSeconds, title, remainingSeconds > 0 ? List.of(effect) : List.of());
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Combo.TYPE, Combo.CODEC);
    }

    @Override public Type<MatchEventStatus> type() { return TYPE; }
}
