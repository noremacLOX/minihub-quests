package dev.minihub.questwire;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Coordinates bought in the shop ("Разведка"), shared by the buyer's Bingo team for the current match. */
public record ScanPoints(String round, List<Point> points) implements CustomPacketPayload {
    public static final int LIMIT = 16;
    public static final ScanPoints EMPTY = new ScanPoints("", List.of());
    public static final Type<ScanPoints> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "scan_points"));
    private static final StreamCodec<RegistryFriendlyByteBuf, ScanPoints> CODEC = StreamCodec.of(
        (buf, snapshot) -> {
            buf.writeUtf(snapshot.round, 64);
            buf.writeVarInt(snapshot.points.size());
            for (var point : snapshot.points) {
                buf.writeVarInt(point.id);
                buf.writeUtf(point.offer, 32);
                buf.writeUtf(point.target, 160);
                buf.writeUtf(point.title, 120);
                buf.writeIdentifier(point.dimension);
                buf.writeVarInt(point.x);
                buf.writeVarInt(point.y);
                buf.writeVarInt(point.z);
                buf.writeBoolean(point.hasY);
                buf.writeUtf(point.buyer, 16);
            }
        },
        buf -> {
            String round = buf.readUtf(64);
            int count = buf.readVarInt();
            if (count < 0 || count > LIMIT) throw new DecoderException("Invalid scan point count");
            var points = new ArrayList<Point>(count);
            for (int i = 0; i < count; i++) {
                points.add(new Point(buf.readVarInt(), buf.readUtf(32), buf.readUtf(160), buf.readUtf(120),
                    buf.readIdentifier(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                    buf.readUtf(16)));
            }
            return new ScanPoints(round, List.copyOf(points));
        });

    /** offer = "biome" or "structure"; target = biome id or structure key, as in JournalState.Target. */
    public record Point(int id, String offer, String target, String title, Identifier dimension,
            int x, int y, int z, boolean hasY, String buyer) {}

    /** Client asks to delete a point for the whole team. */
    public record Remove(int id) implements CustomPacketPayload {
        public static final Type<Remove> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "scan_point_remove"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Remove> CODEC =
            StreamCodec.of((buf, remove) -> buf.writeVarInt(remove.id), buf -> new Remove(buf.readVarInt()));
        @Override public Type<Remove> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Remove.TYPE, Remove.CODEC);
    }

    @Override public Type<ScanPoints> type() { return TYPE; }
}
