package dev.minihub.questwire;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record JournalAction(long view, Kind kind, String offer, String target) implements CustomPacketPayload {
    public enum Kind { CLOSE, BUY, EQUIP, UNEQUIP }

    public static final Type<JournalAction> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "journal_action_v3"));
    public static final StreamCodec<RegistryFriendlyByteBuf, JournalAction> CODEC =
        StreamCodec.of(JournalAction::write, JournalAction::read);

    private static void write(RegistryFriendlyByteBuf buf, JournalAction action) {
        buf.writeVarLong(action.view);
        buf.writeVarInt(action.kind.ordinal());
        buf.writeUtf(action.offer, 64);
        buf.writeUtf(action.target, 160);
    }

    private static JournalAction read(RegistryFriendlyByteBuf buf) {
        long view = buf.readVarLong();
        int kind = buf.readVarInt();
        if (kind < 0 || kind >= Kind.values().length) throw new DecoderException("Invalid journal action");
        return new JournalAction(view, Kind.values()[kind], buf.readUtf(64), buf.readUtf(160));
    }

    @Override
    public Type<JournalAction> type() {
        return TYPE;
    }
}
