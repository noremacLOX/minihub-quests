package dev.minihub.questwire;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.netty.handler.codec.DecoderException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Network contract for post-match screens. Call {@link #register()} once on each side
 * (server: QuestsMod, client: QuestHud) before any receiver is registered.
 * Flow: client sends {@link Request}; server answers with one or more {@link Part} carrying gzip JSON
 * of {@link ItogiData.Index}, {@link ItogiData.Match} or {@link ItogiData.Profile}.
 * After a match the server sends {@link Open} to clients that have the HUD.
 */
public final class ItogiWire {
    private ItogiWire() {}

    public static final int PART_BYTES = 512 * 1024;
    public static final int MAX_PARTS = 64;
    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /** kind: INDEX (arg ignored), MATCH (arg = match id, "" = last), PROFILE (arg = player uuid string), CELLS (arg = player uuid string for that player's cells, "" = all-time cell stats of everyone). */
    public enum Kind { INDEX, MATCH, PROFILE, CELLS }

    public record Request(Kind kind, String arg) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "itogi_request"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
            (buf, r) -> { buf.writeEnum(r.kind); buf.writeUtf(r.arg, 64); },
            buf -> new Request(buf.readEnum(Kind.class), buf.readUtf(64)));
        @Override public Type<Request> type() { return TYPE; }
    }

    /** key: the request arg it answers (match id resolved to the real id, uuid string, or "" for INDEX). error: Russian text, "" if ok. */
    public record Part(Kind kind, String key, int index, int total, String error, byte[] data) implements CustomPacketPayload {
        public static final Type<Part> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "itogi_part"));
        static final StreamCodec<RegistryFriendlyByteBuf, Part> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeEnum(p.kind); buf.writeUtf(p.key, 64); buf.writeVarInt(p.index); buf.writeVarInt(p.total);
                buf.writeUtf(p.error, 256); buf.writeByteArray(p.data);
            },
            buf -> {
                var kind = buf.readEnum(Kind.class);
                var key = buf.readUtf(64);
                int index = buf.readVarInt(), total = buf.readVarInt();
                if (total < 1 || total > MAX_PARTS || index < 0 || index >= total) throw new DecoderException("Invalid itogi part");
                return new Part(kind, key, index, total, buf.readUtf(256), buf.readByteArray(PART_BYTES));
            });
        @Override public Type<Part> type() { return TYPE; }
    }

    /** tab: "map", "stats", "nominations", "race", "chaos", "history". */
    public record Open(String matchId, String tab) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minihub_quests", "itogi_open"));
        static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.of(
            (buf, o) -> { buf.writeUtf(o.matchId, 64); buf.writeUtf(o.tab, 16); },
            buf -> new Open(buf.readUtf(64), buf.readUtf(16)));
        @Override public Type<Open> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Part.TYPE, Part.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Open.TYPE, Open.CODEC);
    }

    /** Server side: object -> gzip JSON -> parts. */
    public static List<Part> encode(Kind kind, String key, Object value) {
        var bytes = new ByteArrayOutputStream();
        try (Writer writer = new OutputStreamWriter(new GZIPOutputStream(bytes), StandardCharsets.UTF_8)) {
            GSON.toJson(value, writer);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        byte[] all = bytes.toByteArray();
        int total = Math.max(1, (all.length + PART_BYTES - 1) / PART_BYTES);
        if (total > MAX_PARTS) return List.of(error(kind, key, "Данные матча слишком большие"));
        var parts = new ArrayList<Part>(total);
        for (int i = 0; i < total; i++) {
            parts.add(new Part(kind, key, i, total, "", Arrays.copyOfRange(all, i * PART_BYTES, Math.min(all.length, (i + 1) * PART_BYTES))));
        }
        return parts;
    }

    public static Part error(Kind kind, String key, String message) {
        return new Part(kind, key, 0, 1, message, new byte[0]);
    }

    /** Client side: joined parts -> object. */
    public static <T> T decode(byte[] gzipJson, Class<T> type) throws IOException {
        try (Reader reader = new InputStreamReader(new GZIPInputStream(new ByteArrayInputStream(gzipJson)), StandardCharsets.UTF_8)) {
            return GSON.fromJson(reader, type);
        }
    }

    /** Reads a gzip JSON file written by {@link #write}. Server archive helper. */
    public static <T> T read(java.nio.file.Path file, Class<T> type) throws IOException {
        return decode(java.nio.file.Files.readAllBytes(file), type);
    }

    /** Writes gzip JSON atomically (tmp + move). Server archive helper. */
    public static void write(java.nio.file.Path file, Object value) throws IOException {
        var tmp = file.resolveSibling(file.getFileName() + ".tmp");
        java.nio.file.Files.createDirectories(file.getParent());
        try (Writer writer = new OutputStreamWriter(new GZIPOutputStream(java.nio.file.Files.newOutputStream(tmp)), StandardCharsets.UTF_8)) {
            GSON.toJson(value, writer);
        }
        java.nio.file.Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }

}
