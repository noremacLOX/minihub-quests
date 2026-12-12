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

/** Automatic player titles ("титулы") and nick colours: the settings page ("Персона") and the names shown above heads. */
public final class PersonaWire {
    public static final int MAX_TITLES = 64, MAX_COLORS = 16, MAX_TAGS = 256, MAX_TEXT = 64;
    /** Choose.title value that switches the account back to automatic (the first title he has). */
    public static final String AUTO = "auto";
    /** Choose.title or Choose.color: leave that stored choice as it is. */
    public static final String KEEP = "keep";

    private PersonaWire() {}

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payload(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("minihub_quests", path));
    }

    private static int count(RegistryFriendlyByteBuf buf, int limit, String what) {
        int count = buf.readVarInt();
        if (count < 0 || count > limit) throw new DecoderException("Invalid " + what + " count");
        return count;
    }

    /** Client asks for a fresh {@link State}. */
    public record Request() implements CustomPacketPayload {
        public static final Type<Request> TYPE = payload("persona_request");
        private static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, request) -> {}, buf -> new Request());
        @Override public Type<Request> type() { return TYPE; }
    }

    /** Client picks the worn title ("" = none, {@link #AUTO} = automatic, else a title id) and the nick colour ("" = default). */
    public record Choose(String title, String color) implements CustomPacketPayload {
        public static final Type<Choose> TYPE = payload("persona_choose");
        private static final StreamCodec<RegistryFriendlyByteBuf, Choose> CODEC = StreamCodec.of(
            (buf, choose) -> {
                buf.writeUtf(choose.title, MAX_TEXT);
                buf.writeUtf(choose.color, MAX_TEXT);
            },
            buf -> new Choose(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT)));
        @Override public Type<Choose> type() { return TYPE; }
    }

    /**
     * rule: short Russian description. holderName "" when nobody holds it. goal only for permanent titles (0 for top ones).
     * distance: the values are blocks of distance. mine: the player has the title (holds it / earned it).
     */
    public record TitleRow(String id, String name, String rule, boolean permanent, boolean mine, String holderName,
                           long holderValue, long myValue, long goal, boolean distance) {}

    /** unlock: short Russian text ("5 побед"). */
    public record ColorRow(String id, String name, int rgb, boolean unlocked, String unlock) {}

    /**
     * title: id of the title currently WORN, "" = none. auto: the account follows the automatic choice.
     * color: id of the chosen nick colour, "" = default.
     */
    public record State(List<TitleRow> titles, String title, boolean auto, List<ColorRow> colors, String color,
                        int minMatches, int myMatches) implements CustomPacketPayload {
        public static final Type<State> TYPE = payload("persona_state");
        private static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
            (buf, state) -> {
                buf.writeVarInt(state.titles.size());
                for (var row : state.titles) {
                    buf.writeUtf(row.id, MAX_TEXT);
                    buf.writeUtf(row.name, MAX_TEXT);
                    buf.writeUtf(row.rule, MAX_TEXT);
                    buf.writeBoolean(row.permanent);
                    buf.writeBoolean(row.mine);
                    buf.writeUtf(row.holderName, MAX_TEXT);
                    buf.writeVarLong(row.holderValue);
                    buf.writeVarLong(row.myValue);
                    buf.writeVarLong(row.goal);
                    buf.writeBoolean(row.distance);
                }
                buf.writeUtf(state.title, MAX_TEXT);
                buf.writeBoolean(state.auto);
                buf.writeVarInt(state.colors.size());
                for (var row : state.colors) {
                    buf.writeUtf(row.id, MAX_TEXT);
                    buf.writeUtf(row.name, MAX_TEXT);
                    buf.writeInt(row.rgb);
                    buf.writeBoolean(row.unlocked);
                    buf.writeUtf(row.unlock, MAX_TEXT);
                }
                buf.writeUtf(state.color, MAX_TEXT);
                buf.writeVarInt(state.minMatches);
                buf.writeVarInt(state.myMatches);
            },
            buf -> {
                int titleCount = count(buf, MAX_TITLES, "title");
                var titles = new ArrayList<TitleRow>(titleCount);
                for (int i = 0; i < titleCount; i++) {
                    titles.add(new TitleRow(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT), buf.readBoolean(),
                        buf.readBoolean(), buf.readUtf(MAX_TEXT), buf.readVarLong(), buf.readVarLong(), buf.readVarLong(),
                        buf.readBoolean()));
                }
                String title = buf.readUtf(MAX_TEXT);
                boolean auto = buf.readBoolean();
                int colorCount = count(buf, MAX_COLORS, "colour");
                var colors = new ArrayList<ColorRow>(colorCount);
                for (int i = 0; i < colorCount; i++) {
                    colors.add(new ColorRow(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT), buf.readInt(), buf.readBoolean(),
                        buf.readUtf(MAX_TEXT)));
                }
                return new State(List.copyOf(titles), title, auto, List.copyOf(colors), buf.readUtf(MAX_TEXT),
                    buf.readVarInt(), buf.readVarInt());
            });
        @Override public Type<State> type() { return TYPE; }
    }

    /** title: the Russian display name without brackets ("Крот"), "" = none. rgb: 0xRRGGBB, -1 = default colour. */
    public record Tag(UUID player, String title, int rgb) {}

    /** The full list of online players that have a title or a nick colour. */
    public record Tags(List<Tag> tags) implements CustomPacketPayload {
        public static final Type<Tags> TYPE = payload("persona_tags");
        private static final StreamCodec<RegistryFriendlyByteBuf, Tags> CODEC = StreamCodec.of(
            (buf, tags) -> {
                buf.writeVarInt(tags.tags.size());
                for (var tag : tags.tags) {
                    buf.writeUUID(tag.player);
                    buf.writeUtf(tag.title, MAX_TEXT);
                    buf.writeInt(tag.rgb);
                }
            },
            buf -> {
                int size = count(buf, MAX_TAGS, "tag");
                var tags = new ArrayList<Tag>(size);
                for (int i = 0; i < size; i++) tags.add(new Tag(buf.readUUID(), buf.readUtf(MAX_TEXT), buf.readInt()));
                return new Tags(List.copyOf(tags));
            });
        @Override public Type<Tags> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Choose.TYPE, Choose.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Tags.TYPE, Tags.CODEC);
    }
}
