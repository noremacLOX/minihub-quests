package dev.minihub.questshud;

import com.mojang.blaze3d.platform.NativeImage;
import dev.minihub.questwire.EffectDef;
import dev.minihub.questwire.EffectPng;
import dev.minihub.questwire.EffectWire;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client side of custom effects: manifest, texture cache, results, and the hook into the aura renderer. */
final class EffectClient {
    private static final Logger LOG = LoggerFactory.getLogger("MiniHub Quests HUD/Effects");
    static final long TRYON_MS = 10_000;

    interface Listener {
        default void onResult(String code, String message) {}
        default void onAdmin(EffectWire.AdminState state) {}
    }

    private static volatile Map<String, EffectDef> defs = Map.of();
    private static final Map<String, Identifier> TEXTURES = new HashMap<>();
    private static final Set<String> DRAFTS = new HashSet<>();
    private static final Map<String, Long> REQUESTED = new HashMap<>();
    private static final Set<String> WANTED = new HashSet<>();
    static Listener listener;
    static EffectWire.AdminState admin;
    static String tryOnId = "";
    static long tryOnEnd;
    static long tick;

    private EffectClient() {}

    static Path cacheDir() { return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests-hud/effect-cache"); }
    static Path exportDir() { return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests-hud/effects-export"); }
    static Path importDir() { return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests-hud/effects-import"); }

    static EffectDef def(String id) { return defs.get(id); }
    static List<EffectDef> defs() { return List.copyOf(defs.values()); }

    static void register() {
        EffectWire.register();
        ClientPlayNetworking.registerGlobalReceiver(EffectWire.Manifest.TYPE, (p, c) -> c.client().execute(() -> {
            var map = new HashMap<String, EffectDef>();
            for (var d : p.effects()) map.put(d.id(), d);
            defs = map;
            AuraManager.refresh();
        }));
        ClientPlayNetworking.registerGlobalReceiver(EffectWire.Tex.TYPE, (p, c) -> c.client().execute(() -> onTex(p.hash(), p.png())));
        ClientPlayNetworking.registerGlobalReceiver(EffectWire.Aura.TYPE, (p, c) -> c.client().execute(() -> AuraManager.set(p.entityId(), p.effectId())));
        ClientPlayNetworking.registerGlobalReceiver(EffectWire.Result.TYPE, (p, c) -> c.client().execute(() -> {
            switch (p.code()) {
                case "tryon" -> { tryOnId = p.message(); tryOnEnd = System.currentTimeMillis() + TRYON_MS; }
                case "tryon_end" -> tryOnId = "";
                case "tryon_fail", "submit_fail", "submit_ok", "admin" -> { }
                default -> { }
            }
            if (!p.message().isEmpty() && !p.code().equals("tryon")) { if (c.client().player != null) c.client().player.sendOverlayMessage(Component.literal(p.message())); }
            if (listener != null) listener.onResult(p.code(), p.message());
        }));
        ClientPlayNetworking.registerGlobalReceiver(EffectWire.AdminState.TYPE, (p, c) -> c.client().execute(() -> {
            admin = p;
            if (listener != null) listener.onAdmin(p);
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(EffectClient::reset));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            tick++;
            if (tick % 10 == 0) flushRequests();
            AuraManager.tick(client);
            if (!tryOnId.isEmpty() && System.currentTimeMillis() > tryOnEnd) tryOnId = "";
        });
    }

    private static void reset() {
        defs = Map.of();
        admin = null;
        tryOnId = "";
        AuraManager.clear();
        for (var id : TEXTURES.values()) Minecraft.getInstance().getTextureManager().release(id);
        TEXTURES.clear();
        DRAFTS.clear();
        REQUESTED.clear();
        WANTED.clear();
    }

    /** Texture of a stored effect; null while it is still being downloaded. */
    static Identifier texture(String hash) {
        if (hash == null || hash.isEmpty()) return null;
        var ready = TEXTURES.get(hash);
        if (ready != null) return ready;
        try {
            var file = cacheDir().resolve(hash + ".png");
            if (Files.exists(file)) {
                byte[] bytes = Files.readAllBytes(file);
                if (EffectPng.hash(bytes).equals(hash)) return load(hash, bytes, false);
                Files.deleteIfExists(file);
            }
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Bad cached effect {}", hash, failure);
        }
        WANTED.add(hash);
        return null;
    }

    private static void flushRequests() {
        if (WANTED.isEmpty() || !ClientPlayNetworking.canSend(EffectWire.TexRequest.TYPE)) return;
        var batch = new ArrayList<String>();
        for (var it = WANTED.iterator(); it.hasNext() && batch.size() < 8; ) {
            String hash = it.next();
            if (TEXTURES.containsKey(hash)) { it.remove(); continue; }
            long last = REQUESTED.getOrDefault(hash, -1000L);
            if (tick - last < 60) continue;
            REQUESTED.put(hash, tick);
            batch.add(hash);
        }
        if (!batch.isEmpty()) ClientPlayNetworking.send(new EffectWire.TexRequest(batch));
    }

    private static void onTex(String hash, byte[] png) {
        try {
            byte[] canonical = EffectPng.canonical(png);
            if (!EffectPng.hash(canonical).equals(hash)) return;
            Files.createDirectories(cacheDir());
            Files.write(cacheDir().resolve(hash + ".png"), canonical);
            load(hash, canonical, false);
            WANTED.remove(hash);
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Rejected effect texture {}", hash, failure);
        }
    }

    private static Identifier load(String hash, byte[] canonical, boolean draft) throws IOException {
        var id = Identifier.fromNamespaceAndPath("minihub_quests", "effect/" + hash);
        if (TEXTURES.containsKey(hash)) return TEXTURES.get(hash);
        NativeImage image = NativeImage.read(canonical);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "effect " + hash, image));
        TEXTURES.put(hash, id);
        if (draft) DRAFTS.add(hash);
        return id;
    }

    /** Texture for an unsaved drawing in the editor; released with {@link #releaseDrafts()}. */
    static Identifier draft(byte[] canonical) {
        try {
            return load(EffectPng.hash(canonical), canonical, true);
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Draft texture failed", failure);
            return null;
        }
    }

    static void releaseDrafts() {
        for (String hash : DRAFTS) {
            var id = TEXTURES.remove(hash);
            if (id != null) Minecraft.getInstance().getTextureManager().release(id);
        }
        DRAFTS.clear();
    }

    static void send(EffectWire.AdminEdit edit) {
        if (ClientPlayNetworking.canSend(EffectWire.AdminEdit.TYPE)) ClientPlayNetworking.send(edit);
    }

    static EffectWire.AdminEdit edit(EffectWire.Action action, String id) {
        return new EffectWire.AdminEdit(action, id, null, new byte[0], "", 0, false);
    }
}
