package dev.minihub.questwire;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record SabotageStatus(int craftSeconds, int furnaceSeconds) implements CustomPacketPayload {
    public static final SabotageStatus HIDDEN = new SabotageStatus(0, 0);
    public static final Type<SabotageStatus> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "sabotage_status"));
    private static final StreamCodec<RegistryFriendlyByteBuf, SabotageStatus> CODEC = StreamCodec.of(
        (buf, status) -> {
            buf.writeVarInt(status.craftSeconds);
            buf.writeVarInt(status.furnaceSeconds);
        },
        buf -> new SabotageStatus(buf.readVarInt(), buf.readVarInt()));

    public static void register() { PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC); }

    @Override public Type<SabotageStatus> type() { return TYPE; }
}
