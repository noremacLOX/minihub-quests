package dev.minihub.quests;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.minihub.questwire.EffectDef;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;

/** Disk store of custom effects: config/minihub-quests/effects/. Plain JSON and PNG files, atomic writes. */
final class EffectStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final SecureRandom RANDOM = new SecureRandom();

    record Pending(String pid, EffectDef def, String authorUuid, String authorName, long at) {}

    /** index.json: order, offline author grants and notices for authors whose submission was rejected. */
    static final class Index {
        int version = 1;
        List<String> order = new ArrayList<>();
        Map<String, List<String>> grants = new HashMap<>();
        Map<String, List<String>> notices = new HashMap<>();
    }

    private final Path dir;
    private Index index = new Index();
    private final Map<String, EffectDef> customs = new LinkedHashMap<>();
    private final Map<String, byte[]> pngs = new HashMap<>();
    private final Map<String, Pending> pending = new LinkedHashMap<>();
    private final Map<String, byte[]> pendingPngs = new HashMap<>();

    EffectStore() { this(FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/effects")); }

    EffectStore(Path dir) { this.dir = dir; }

    synchronized void load() {
        customs.clear();
        pngs.clear();
        pending.clear();
        pendingPngs.clear();
        index = new Index();
        try {
            Files.createDirectories(dir.resolve("pending"));
            var file = dir.resolve("index.json");
            if (Files.exists(file)) {
                var read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Index.class);
                if (read != null) index = read;
                if (index.order == null) index.order = new ArrayList<>();
                if (index.grants == null) index.grants = new HashMap<>();
                if (index.notices == null) index.notices = new HashMap<>();
            }
            for (String id : List.copyOf(index.order)) {
                try {
                    var def = GSON.fromJson(Files.readString(dir.resolve(id + ".json"), StandardCharsets.UTF_8), EffectDef.class);
                    if (def == null || !id.equals(def.id())) throw new IOException("id mismatch");
                    def = def.normalized();
                    if (def.kind() == EffectDef.Kind.TEXTURE) pngs.put(id, Files.readAllBytes(dir.resolve(id + ".png")));
                    customs.put(id, def);
                } catch (IOException | RuntimeException failure) {
                    QuestsMod.LOG.warn("Skipping broken effect {}", id, failure);
                }
            }
            try (var stream = Files.list(dir.resolve("pending"))) {
                for (Path json : stream.filter(p -> p.toString().endsWith(".json")).toList()) {
                    try {
                        var p = GSON.fromJson(Files.readString(json, StandardCharsets.UTF_8), Pending.class);
                        String pid = p.pid();
                        var def = p.def().normalized();
                        pending.put(pid, new Pending(pid, def, p.authorUuid(), p.authorName(), p.at()));
                        if (def.kind() == EffectDef.Kind.TEXTURE) pendingPngs.put(pid, Files.readAllBytes(dir.resolve("pending/" + pid + ".png")));
                    } catch (IOException | RuntimeException failure) {
                        QuestsMod.LOG.warn("Skipping broken submission {}", json.getFileName(), failure);
                    }
                }
            }
        } catch (IOException failure) {
            QuestsMod.LOG.warn("Could not read effects", failure);
        }
    }

    private void write(Path file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(tmp, bytes);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private void saveIndex() throws IOException { write(dir.resolve("index.json"), GSON.toJson(index).getBytes(StandardCharsets.UTF_8)); }

    synchronized List<EffectDef> list() { return List.copyOf(customs.values()); }
    synchronized EffectDef get(String id) { return customs.get(id); }
    synchronized int size() { return customs.size(); }

    /** PNG for a hash from approved effects, or (when includePending) from submissions. */
    synchronized byte[] png(String hash, boolean includePending) {
        for (var entry : customs.entrySet()) if (hash.equals(entry.getValue().hash())) return pngs.get(entry.getKey());
        if (includePending) for (var entry : pending.entrySet()) if (hash.equals(entry.getValue().def().hash())) return pendingPngs.get(entry.getKey());
        return null;
    }

    synchronized byte[] pngOf(String id) { return pngs.get(id); }

    synchronized String newId() {
        while (true) {
            String id = EffectDef.ID_PREFIX + String.format("%08x", RANDOM.nextInt());
            if (!customs.containsKey(id)) return id;
        }
    }

    synchronized boolean put(EffectDef def, byte[] png) {
        try {
            boolean created = !customs.containsKey(def.id());
            if (png != null && png.length > 0) write(dir.resolve(def.id() + ".png"), png);
            write(dir.resolve(def.id() + ".json"), GSON.toJson(def).getBytes(StandardCharsets.UTF_8));
            if (created) index.order.add(def.id());
            saveIndex();
            customs.put(def.id(), def);
            if (png != null && png.length > 0) pngs.put(def.id(), png);
            return true;
        } catch (IOException failure) {
            QuestsMod.LOG.warn("Could not save effect {}", def.id(), failure);
            return false;
        }
    }

    synchronized boolean delete(String id) {
        if (!customs.containsKey(id)) return false;
        try {
            index.order.remove(id);
            saveIndex();
            Files.deleteIfExists(dir.resolve(id + ".json"));
            Files.deleteIfExists(dir.resolve(id + ".png"));
        } catch (IOException failure) {
            QuestsMod.LOG.warn("Could not delete effect {}", id, failure);
        }
        customs.remove(id);
        pngs.remove(id);
        return true;
    }

    synchronized List<Pending> pending() { return List.copyOf(pending.values()); }
    synchronized Pending pending(String pid) { return pending.get(pid); }
    synchronized byte[] pendingPng(String pid) { return pendingPngs.get(pid); }

    synchronized long pendingBy(String uuid) { return pending.values().stream().filter(p -> p.authorUuid().equals(uuid)).count(); }

    synchronized boolean hasHash(String hash) {
        return customs.values().stream().anyMatch(d -> hash.equals(d.hash())) || pending.values().stream().anyMatch(p -> hash.equals(p.def().hash()));
    }

    synchronized String addPending(EffectDef def, byte[] png, UUID author, String name) {
        String pid = "p" + Long.toHexString(RANDOM.nextLong() & 0xFFFFFFFFFFFFL);
        var item = new Pending(pid, def, author.toString(), name, System.currentTimeMillis());
        try {
            if (png != null && png.length > 0) write(dir.resolve("pending/" + pid + ".png"), png);
            write(dir.resolve("pending/" + pid + ".json"), GSON.toJson(item).getBytes(StandardCharsets.UTF_8));
        } catch (IOException failure) {
            QuestsMod.LOG.warn("Could not store submission", failure);
            return null;
        }
        pending.put(pid, item);
        if (png != null) pendingPngs.put(pid, png);
        return pid;
    }

    synchronized void removePending(String pid) {
        pending.remove(pid);
        pendingPngs.remove(pid);
        try {
            Files.deleteIfExists(dir.resolve("pending/" + pid + ".json"));
            Files.deleteIfExists(dir.resolve("pending/" + pid + ".png"));
        } catch (IOException failure) {
            QuestsMod.LOG.warn("Could not remove submission {}", pid, failure);
        }
    }

    synchronized void addGrant(String uuid, String effectId) { add(index.grants, uuid, effectId); }
    synchronized void addNotice(String uuid, String text) { add(index.notices, uuid, text); }

    private void add(Map<String, List<String>> map, String uuid, String value) {
        map.computeIfAbsent(uuid, k -> new ArrayList<>()).add(value);
        try { saveIndex(); } catch (IOException failure) { QuestsMod.LOG.warn("Could not save effects index", failure); }
    }

    synchronized List<String> takeGrants(String uuid) { return take(index.grants, uuid); }
    synchronized List<String> takeNotices(String uuid) { return take(index.notices, uuid); }
    synchronized boolean hasGrants(String uuid) { return index.grants.containsKey(uuid); }

    private List<String> take(Map<String, List<String>> map, String uuid) {
        var list = map.remove(uuid);
        if (list == null) return List.of();
        try { saveIndex(); } catch (IOException failure) { QuestsMod.LOG.warn("Could not save effects index", failure); }
        return list;
    }
}
