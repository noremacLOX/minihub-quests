package dev.minihub.questwire;

import io.netty.handler.codec.DecoderException;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record CatalogDisplay(long view, Map<String, OfferView> offers, Map<String, String> questArt)
        implements CustomPacketPayload {
    public static final CatalogDisplay EMPTY = new CatalogDisplay(-1, Map.of(), Map.of());
    public static final Type<CatalogDisplay> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "catalog_display_v1"));
    private static final StreamCodec<RegistryFriendlyByteBuf, CatalogDisplay> CODEC = StreamCodec.of(
        CatalogDisplay::write, CatalogDisplay::read);

    public record OfferView(String section, String sectionTitle, String texture, boolean target,
                            String targetPrompt, String emptyTargets, boolean confirm) {}

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    private static void write(RegistryFriendlyByteBuf buf, CatalogDisplay value) {
        buf.writeVarLong(value.view);
        buf.writeVarInt(value.offers.size());
        value.offers.forEach((id, offer) -> {
            buf.writeUtf(id, 64);
            buf.writeUtf(offer.section, 64);
            buf.writeUtf(offer.sectionTitle, 48);
            buf.writeUtf(offer.texture, 128);
            buf.writeBoolean(offer.target);
            buf.writeUtf(offer.targetPrompt, 100);
            buf.writeUtf(offer.emptyTargets, 100);
            buf.writeBoolean(offer.confirm);
        });
        buf.writeVarInt(value.questArt.size());
        value.questArt.forEach((id, art) -> {
            buf.writeUtf(id, 64);
            buf.writeUtf(art, 128);
        });
    }

    private static CatalogDisplay read(RegistryFriendlyByteBuf buf) {
        long view = buf.readVarLong();
        var offers = new LinkedHashMap<String, OfferView>();
        for (int i = 0, count = size(buf); i < count; i++) {
            offers.put(buf.readUtf(64), new OfferView(buf.readUtf(64), buf.readUtf(48), buf.readUtf(128),
                buf.readBoolean(), buf.readUtf(100), buf.readUtf(100), buf.readBoolean()));
        }
        var quests = new LinkedHashMap<String, String>();
        for (int i = 0, count = size(buf); i < count; i++) quests.put(buf.readUtf(64), buf.readUtf(128));
        return new CatalogDisplay(view, Map.copyOf(offers), Map.copyOf(quests));
    }

    private static int size(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 128) throw new DecoderException("Invalid catalog display length");
        return size;
    }

    @Override public Type<CatalogDisplay> type() { return TYPE; }
}
