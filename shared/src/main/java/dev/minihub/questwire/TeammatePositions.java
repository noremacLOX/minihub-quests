package dev.minihub.questwire;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

public record TeammatePositions(Identifier dimension, List<Marker> markers) implements CustomPacketPayload {
    public static final int LIMIT = 16;
    public static final TeammatePositions EMPTY = new TeammatePositions(Identifier.withDefaultNamespace("overworld"), List.of());
    public static final Type<TeammatePositions> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "teammate_positions"));
    private static final StreamCodec<RegistryFriendlyByteBuf, TeammatePositions> CODEC = StreamCodec.of(
        (buf, snapshot) -> {
            buf.writeIdentifier(snapshot.dimension);
            buf.writeVarInt(snapshot.markers.size());
            for (var marker : snapshot.markers) {
                buf.writeUUID(marker.id);
                buf.writeUtf(marker.name, 16);
                buf.writeDouble(marker.position.x);
                buf.writeDouble(marker.position.y);
                buf.writeDouble(marker.position.z);
            }
        },
        buf -> {
            var dimension = buf.readIdentifier();
            int count = buf.readVarInt();
            if (count < 0 || count > LIMIT) throw new DecoderException("Invalid teammate count");
            var markers = new ArrayList<Marker>(count);
            for (int i = 0; i < count; i++) {
                markers.add(new Marker(buf.readUUID(), buf.readUtf(16), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())));
            }
            return new TeammatePositions(dimension, List.copyOf(markers));
        });

    public record Marker(UUID id, String name, Vec3 position) {}

    public static void register() { PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC); }
    @Override public Type<TeammatePositions> type() { return TYPE; }
}
