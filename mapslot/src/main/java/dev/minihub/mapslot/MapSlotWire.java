package dev.minihub.mapslot;

import java.util.Optional;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public final class MapSlotWire {
    public static final String MOD_ID = "minihub_mapslot";

    /** Client clicked the map slot in its inventory screen. */
    public record Click(int action) implements CustomPacketPayload {
        public static final int PUT_OR_TAKE = 0;
        public static final int QUICK_MOVE = 1;
        public static final Type<Click> TYPE = new Type<>(Identifier.fromNamespaceAndPath(MOD_ID, "click"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Click> CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, Click::action, Click::new);
        @Override public Type<Click> type() { return TYPE; }
    }

    /** Stored map plus the exact buried chest the server found near a treasure target. */
    public record State(ItemStack slot, Optional<BlockPos> chest) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(Identifier.fromNamespaceAndPath(MOD_ID, "state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.composite(
            ItemStack.OPTIONAL_STREAM_CODEC, State::slot,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), State::chest,
            State::new);
        @Override public Type<State> type() { return TYPE; }
    }

    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Click.TYPE, Click.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
    }

    private MapSlotWire() {}
}
