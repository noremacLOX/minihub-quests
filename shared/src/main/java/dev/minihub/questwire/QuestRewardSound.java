package dev.minihub.questwire;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public enum QuestRewardSound implements CustomPacketPayload {
    INSTANCE;

    public static final Type<QuestRewardSound> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "reward_sound_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, QuestRewardSound> CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<QuestRewardSound> type() {
        return TYPE;
    }
}
