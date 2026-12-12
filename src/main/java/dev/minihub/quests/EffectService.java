package dev.minihub.quests;

import dev.minihub.questwire.AuraMath;
import dev.minihub.questwire.EffectDef;
import dev.minihub.questwire.EffectPng;
import dev.minihub.questwire.EffectWire;
import dev.minihub.questwire.JournalState;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;

/** Custom aura effects: sync to clients, lobby-only buying, try-on, player submissions, operator moderation. */
final class EffectService {
    static final EffectStore STORE = new EffectStore();
    static final int TRYON_TICKS = 200;
    static final int TRYON_COOLDOWN = 60;
    static final int SUBMIT_COOLDOWN_TICKS = 12000;
    static final int MAX_PENDING_PER_PLAYER = 3;
    static final int MAX_PENDING_TOTAL = 40;
    private static final int AURA_RADIUS = 48;

    private record TryOn(String id, long until, String dimension) {}

    private static final Map<UUID, TryOn> TRY = new HashMap<>();
    private static final Map<UUID, Long> NEXT_TRYON = new HashMap<>();
    private static final Map<UUID, Long> NEXT_SUBMIT = new HashMap<>();
    private static final Map<UUID, long[]> TEX_WINDOW = new HashMap<>();
    private static final Map<UUID, Map<Integer, String>> KNOWN = new HashMap<>();

    private EffectService() {}

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> STORE.load());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            KNOWN.remove(handler.player.getUUID());
            sendManifest(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            var id = handler.player.getUUID();
            TRY.remove(id);
            NEXT_TRYON.remove(id);
            TEX_WINDOW.remove(id);
            KNOWN.remove(id);
            for (var known : KNOWN.values()) known.remove(handler.player.getId());
        });
        ServerTickEvents.END_SERVER_TICK.register(EffectService::tick);
        ServerPlayNetworking.registerGlobalReceiver(EffectWire.TexRequest.TYPE, (p, c) -> texRequest(c.player(), p));
        ServerPlayNetworking.registerGlobalReceiver(EffectWire.TryOn.TYPE, (p, c) -> tryOn(c.player(), p.id()));
        ServerPlayNetworking.registerGlobalReceiver(EffectWire.Submit.TYPE, (p, c) -> submit(c.player(), p));
        ServerPlayNetworking.registerGlobalReceiver(EffectWire.AdminRequest.TYPE, (p, c) -> {
            if (isOp(c.player())) sendAdmin(c.player());
        });
        ServerPlayNetworking.registerGlobalReceiver(EffectWire.AdminEdit.TYPE, (p, c) -> adminEdit(c.player(), p));
    }

    static boolean isOp(ServerPlayer player) { return QuestsMod.canConfigure(player.createCommandSourceStack()); }

    private static void result(ServerPlayer player, String code, String message) {
        if (ServerPlayNetworking.canSend(player, EffectWire.Result.TYPE)) ServerPlayNetworking.send(player, new EffectWire.Result(code, message));
    }

    // ---- sync -------------------------------------------------------------------------------------------------

    static void sendManifest(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, EffectWire.Manifest.TYPE)) {
            ServerPlayNetworking.send(player, new EffectWire.Manifest(STORE.list()));
        }
    }

    static void broadcastManifest(MinecraftServer server) {
        for (var player : server.getPlayerList().getPlayers()) sendManifest(player);
    }

    private static void texRequest(ServerPlayer player, EffectWire.TexRequest request) {
        long now = player.level().getServer().getTickCount();
        var window = TEX_WINDOW.computeIfAbsent(player.getUUID(), k -> new long[]{now, 0});
        if (now - window[0] >= 20) { window[0] = now; window[1] = 0; }
        boolean op = isOp(player);
        for (String hash : request.hashes()) {
            if (window[1] >= 8) return;
            byte[] png = STORE.png(hash, op);
            if (png == null) continue;
            window[1]++;
            ServerPlayNetworking.send(player, new EffectWire.Tex(hash, png));
        }
    }

    /** Effect id currently shown around a wearer, or "". */
    static String worn(ServerPlayer player, long tick) {
        var session = QuestsMod.session(player);
        if (session.account == null || !player.isAlive() || player.isSpectator()
                || !Cosmetic.visibleFor(player)) return "";
        var trial = TRY.get(player.getUUID());
        if (trial != null) {
            if (tick < trial.until && trial.dimension.equals(player.level().dimension().identifier().toString())) {
                return STORE.get(trial.id) != null ? trial.id : "";
            }
        }
        String active = session.account.active();
        return STORE.get(active) != null && session.account.owned().contains(active) ? active : "";
    }

    private static void tick(MinecraftServer server) {
        long tick = server.getTickCount();
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        if (tick % 10 == 0) syncAuras(players, tick);
        if (tick % 20 == 0) for (var player : players) deliver(player, tick);
        if (tick % 4 == 0) for (var wearer : players) emit(wearer, tick);
    }

    private static void syncAuras(List<ServerPlayer> players, long tick) {
        for (var wearer : players) {
            String id = worn(wearer, tick);
            for (var viewer : players) {
                if (!ServerPlayNetworking.canSend(viewer, EffectWire.Aura.TYPE)) continue;
                var known = KNOWN.computeIfAbsent(viewer.getUUID(), k -> new HashMap<>());
                boolean near = viewer.level() == wearer.level() && viewer.distanceToSqr(wearer) <= AURA_RADIUS * AURA_RADIUS;
                String want = near ? id : "";
                if (!known.getOrDefault(wearer.getId(), "").equals(want)) {
                    ServerPlayNetworking.send(viewer, new EffectWire.Aura(wearer.getId(), want));
                    if (want.isEmpty()) known.remove(wearer.getId()); else known.put(wearer.getId(), want);
                }
            }
        }
    }

    /** Applies author grants and notices, ends expired try-ons. */
    private static void deliver(ServerPlayer player, long tick) {
        var trial = TRY.get(player.getUUID());
        if (trial != null && tick >= trial.until) {
            TRY.remove(player.getUUID());
            result(player, "tryon_end", "");
        }
        String uuid = player.getUUID().toString();
        var session = QuestsMod.session(player);
        if (session.account != null && STORE.hasGrants(uuid)) {
            var account = session.account;
            for (String id : STORE.takeGrants(uuid)) account = account.grantOwned(id);
            QuestsMod.update(player, account);
        }
        for (String note : STORE.takeNotices(uuid)) player.sendSystemMessage(Component.literal(note));
    }

    private static void emit(ServerPlayer wearer, long tick) {
        String id = worn(wearer, tick);
        if (id.isEmpty()) return;
        var def = STORE.get(id);
        if (def == null) return;
        if (def.kind() == EffectDef.Kind.VANILLA) {
            ParticleOptions particle = particle(def);
            if (particle != null) {
                var m = def.motion();
                int per = Math.min(m.count(), 4);
                var packets = new ArrayList<ClientboundLevelParticlesPacket>(per);
                for (int j = 0; j < per; j++) {
                    int idx = (int) ((tick / 4 * per + j) % m.count());
                    double[] o = AuraMath.offset(m, idx, tick, wearer.yBodyRot, wearer.getBbHeight());
                    packets.add(new ClientboundLevelParticlesPacket(particle, false, false, wearer.getX() + o[0],
                        wearer.getY() + o[1] + (m.preset() == EffectDef.Preset.TRAIL ? .1 : 0), wearer.getZ() + o[2], 0, 0, 0, 0, 1));
                }
                for (var viewer : wearer.level().players()) {
                    if (viewer == wearer || viewer.distanceToSqr(wearer) <= 32 * 32) for (var packet : packets) ((ServerPlayer) viewer).connection.send(packet);
                }
            }
        }
        if (def.sound() != EffectDef.Sound.NONE && (tick + wearer.getId()) % 60 == 0) {
            var event = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.withDefaultNamespace(def.sound().event));
            if (event != null) wearer.level().playSound(null, wearer.getX(), wearer.getY(), wearer.getZ(), event, SoundSource.PLAYERS, .4f, 1f);
        }
    }

    static ParticleOptions particle(EffectDef def) {
        if ("dust".equals(def.particle())) return new DustParticleOptions(def.rgb() >= 0 ? def.rgb() : 0xFFD866, Math.clamp(def.motion().size() / 100f, .3f, 2f));
        var type = BuiltInRegistries.PARTICLE_TYPE.getValue(Identifier.withDefaultNamespace(def.particle()));
        return type instanceof SimpleParticleType simple ? simple : null;
    }

    // ---- shop -------------------------------------------------------------------------------------------------

    static void tryOn(ServerPlayer player, String id) {
        var uuid = player.getUUID();
        long now = player.level().getServer().getTickCount();
        if (id.isEmpty()) {
            if (TRY.remove(uuid) != null) result(player, "tryon_end", "");
            return;
        }
        if (QuestShop.area(player) != QuestShop.Area.LOBBY) { result(player, "tryon_fail", "Примерять эффекты можно в лобби"); return; }
        if (now < NEXT_TRYON.getOrDefault(uuid, 0L)) { result(player, "tryon_fail", "Подожди секунду"); return; }
        var def = STORE.get(id);
        if (def == null || !def.sold()) { result(player, "tryon_fail", "Этот эффект сейчас не продаётся"); return; }
        NEXT_TRYON.put(uuid, now + TRYON_COOLDOWN);
        TRY.put(uuid, new TryOn(id, now + TRYON_TICKS, player.level().dimension().identifier().toString()));
        result(player, "tryon", id);
    }

    /** Buy / equip / unequip for a custom effect; mirrors QuestShop.cosmetic. */
    static String shop(ServerPlayer player, EffectDef def, dev.minihub.questwire.JournalAction.Kind action) {
        var account = QuestsMod.session(player).account;
        if (account == null) return "Кошелёк недоступен";
        boolean owned = account.owned().contains(def.id());
        boolean active = def.id().equals(account.active());
        return switch (action) {
            case BUY -> {
                if (QuestShop.area(player) != QuestShop.Area.LOBBY) yield "Эффекты можно покупать в лобби";
                if (!def.sold()) yield "Товар отключён оператором";
                if (owned) yield "Этот эффект уже куплен";
                if (account.coins() < def.price()) yield "Не хватает монет";
                if (!QuestsMod.update(player, account.select(def.id(), def.price()))) yield "Покупка не сохранилась";
                TRY.remove(player.getUUID());
                QuestShop.announcePurchase(player, def.name());
                yield "Куплено и включено";
            }
            case EQUIP -> owned && !active
                ? (QuestsMod.update(player, account.select(def.id(), 0)) ? "Эффект включён" : "Эффект не сохранился")
                : owned ? "" : "Сначала купи этот эффект";
            case UNEQUIP -> active
                ? (QuestsMod.update(player, account.select(def.id(), 0)) ? "Эффект снят" : "Эффект не сохранился") : "";
            case CLOSE -> "";
        };
    }

    // ---- submissions ------------------------------------------------------------------------------------------

    private static String prepare(EffectDef sent, byte[] png, EffectDef[] out, byte[][] outPng) {
        var def = sent.normalized();
        if (def.kind() == EffectDef.Kind.TEXTURE) {
            try {
                byte[] canonical = EffectPng.canonical(png);
                var strip = EffectPng.decode(canonical);
                outPng[0] = canonical;
                def = def.withHash(EffectPng.hash(canonical), strip.frames());
            } catch (IOException failure) {
                return failure.getMessage() == null ? "Не удалось прочитать рисунок" : failure.getMessage();
            }
        } else {
            outPng[0] = new byte[0];
            def = def.withHash("", 1);
        }
        def = def.withId("c_00000000", "");
        String problem = def.problem();
        if (problem != null) return problem;
        if (def.kind() == EffectDef.Kind.VANILLA && particle(def) == null) return "Эта частица недоступна";
        out[0] = def;
        return null;
    }

    private static void submit(ServerPlayer player, EffectWire.Submit packet) {
        long now = player.level().getServer().getTickCount();
        var uuid = player.getUUID();
        if (QuestShop.area(player) != QuestShop.Area.LOBBY) { result(player, "submit_fail", "Рисовать и отправлять эффекты можно в лобби"); return; }
        if (now < NEXT_SUBMIT.getOrDefault(uuid, 0L)) { result(player, "submit_fail", "Следующую заявку можно отправить через 10 минут"); return; }
        if (STORE.pendingBy(uuid.toString()) >= MAX_PENDING_PER_PLAYER) { result(player, "submit_fail", "У тебя уже 3 заявки на проверке"); return; }
        if (STORE.pending().size() >= MAX_PENDING_TOTAL) { result(player, "submit_fail", "Очередь заявок переполнена, попробуй позже"); return; }
        var def = new EffectDef[1];
        var png = new byte[1][];
        String problem = prepare(packet.def(), packet.png(), def, png);
        if (problem != null) { result(player, "submit_fail", problem); return; }
        if (!def[0].hash().isEmpty() && STORE.hasHash(def[0].hash())) { result(player, "submit_fail", "Такой рисунок уже есть"); return; }
        var submitted = def[0].withShop(0, false);
        if (STORE.addPending(submitted, png[0], uuid, player.getGameProfile().name()) == null) {
            result(player, "submit_fail", "Не удалось сохранить заявку");
            return;
        }
        NEXT_SUBMIT.put(uuid, now + SUBMIT_COOLDOWN_TICKS);
        result(player, "submit_ok", "Отправлено на проверку оператору");
        for (var op : player.level().getServer().getPlayerList().getPlayers()) {
            if (isOp(op)) op.sendSystemMessage(Component.literal("Новая заявка на эффект от " + player.getGameProfile().name() + ": " + submitted.name()));
        }
    }

    // ---- admin ------------------------------------------------------------------------------------------------

    static void sendAdmin(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, EffectWire.AdminState.TYPE)) return;
        var builtins = new ArrayList<EffectWire.Builtin>();
        for (var item : Cosmetic.values()) builtins.add(new EffectWire.Builtin(item.id, item.name, QuestAdmin.price(item), QuestAdmin.productEnabled(item.id)));
        var pending = new ArrayList<EffectWire.Pending>();
        long now = System.currentTimeMillis();
        for (var p : STORE.pending()) pending.add(new EffectWire.Pending(p.pid(), p.def(), p.authorName(), (int) Math.min(99999, (now - p.at()) / 60000)));
        ServerPlayNetworking.send(player, new EffectWire.AdminState(builtins, STORE.list(), pending));
    }

    private static void adminEdit(ServerPlayer player, EffectWire.AdminEdit edit) {
        if (!isOp(player)) return;
        var server = player.level().getServer();
        String message = switch (edit.action()) {
            case SAVE, IMPORT -> save(edit);
            case DELETE -> STORE.delete(edit.id()) ? "Эффект удалён" : "Эффект не найден";
            case COPY -> copy(edit.id());
            case SET_SOLD, SET_PRICE -> shopEdit(edit);
            case SAVE_BUILTIN -> Cosmetic.byId(edit.id()) == null ? "Эффект не найден"
                : QuestAdmin.setProduct(edit.id(), edit.flag(), Math.clamp(edit.number(), 0, JournalState.COIN_LIMIT)).isEmpty() ? "Сохранено" : "Не удалось сохранить";
            case APPROVE -> approve(server, edit.id());
            case REJECT -> reject(server, edit.id(), edit.text());
        };
        broadcastManifest(server);
        QuestAdmin.acknowledge(player); // the operator who edited has seen it: no "changed by another operator"
        result(player, "admin", message);
        for (var op : server.getPlayerList().getPlayers()) if (isOp(op)) sendAdmin(op);
    }

    private static String save(EffectWire.AdminEdit edit) {
        if (edit.def() == null) return "Нет данных эффекта";
        var old = edit.action() == EffectWire.Action.SAVE ? STORE.get(edit.def().id()) : null;
        if (old == null && STORE.size() >= EffectDef.MAX_CUSTOM) return "Лимит " + EffectDef.MAX_CUSTOM + " эффектов";
        var sent = edit.def().normalized();
        EffectDef def;
        byte[] png;
        if (old != null && edit.png().length == 0 && sent.kind() == EffectDef.Kind.TEXTURE) {
            def = sent.withId(old.id(), old.author()).withHash(old.hash(), old.frames());
            png = STORE.pngOf(old.id());
            String problem = def.problem();
            if (problem != null) return problem;
        } else {
            var out = new EffectDef[1];
            var outPng = new byte[1][];
            String problem = prepare(sent, edit.png(), out, outPng);
            if (problem != null) return problem;
            def = out[0].withShop(sent.price(), sent.sold());
            png = outPng[0];
        }
        String id = old != null ? old.id() : STORE.newId();
        def = def.withId(id, old != null ? old.author() : "").withRev(old != null ? old.rev() + 1 : 1);
        return STORE.put(def, png) ? "Сохранено" : "Не удалось сохранить";
    }

    private static String copy(String id) {
        if (STORE.size() >= EffectDef.MAX_CUSTOM) return "Лимит " + EffectDef.MAX_CUSTOM + " эффектов";
        var source = STORE.get(id);
        EffectDef def;
        byte[] png = new byte[0];
        if (source != null) {
            def = source;
            png = STORE.pngOf(id);
        } else {
            var builtin = Cosmetic.byId(id);
            if (builtin == null) return "Эффект не найден";
            String key = builtin.particle.getType() == null ? "" : String.valueOf(BuiltInRegistries.PARTICLE_TYPE.getKey(builtin.particle.getType()).getPath());
            if (!EffectDef.VANILLA_WHITELIST.contains(key)) key = "end_rod";
            def = new EffectDef("c_00000000", builtin.name, EffectDef.Kind.VANILLA, 1, 6, key, -1, EffectDef.Motion.DEFAULT,
                EffectDef.Sound.NONE, builtin.price, false, "", 1, "");
        }
        String name = def.name().length() > 17 ? def.name().substring(0, 17) : def.name();
        def = def.withId(STORE.newId(), "").withShop(def.price(), false).withRev(1);
        def = new EffectDef(def.id(), name + " (копия)", def.kind(), def.frames(), def.fps(), def.particle(), def.rgb(), def.motion(),
            def.sound(), def.price(), false, "", 1, def.hash());
        return STORE.put(def, png) ? "Копия создана" : "Не удалось сохранить";
    }

    private static String shopEdit(EffectWire.AdminEdit edit) {
        var def = STORE.get(edit.id());
        if (def == null) {
            var builtin = Cosmetic.byId(edit.id());
            if (builtin == null) return "Эффект не найден";
            boolean sold = edit.action() == EffectWire.Action.SET_SOLD ? edit.flag() : QuestAdmin.productEnabled(builtin.id);
            int price = edit.action() == EffectWire.Action.SET_PRICE ? Math.clamp(edit.number(), 0, JournalState.COIN_LIMIT) : QuestAdmin.price(builtin);
            return QuestAdmin.setProduct(builtin.id, sold, price).isEmpty() ? "Сохранено" : "Не удалось сохранить";
        }
        boolean sold = edit.action() == EffectWire.Action.SET_SOLD ? edit.flag() : def.sold();
        int price = edit.action() == EffectWire.Action.SET_PRICE ? Math.clamp(edit.number(), 0, EffectDef.MAX_PRICE) : def.price();
        return STORE.put(def.withShop(price, sold), null) ? "Сохранено" : "Не удалось сохранить";
    }

    private static String approve(MinecraftServer server, String pid) {
        var p = STORE.pending(pid);
        if (p == null) return "Заявка не найдена";
        if (STORE.size() >= EffectDef.MAX_CUSTOM) return "Лимит " + EffectDef.MAX_CUSTOM + " эффектов: удали один, чтобы одобрить";
        String id = STORE.newId();
        var def = p.def().withId(id, p.authorName()).withRev(1);
        if (!STORE.put(def, STORE.pendingPng(pid))) return "Не удалось сохранить";
        STORE.removePending(pid);
        var author = server.getPlayerList().getPlayer(UUID.fromString(p.authorUuid()));
        if (author != null) {
            var session = QuestsMod.session(author);
            if (session.account != null) QuestsMod.update(author, session.account.grantOwned(id));
            author.sendSystemMessage(Component.literal("Твой эффект «" + def.name() + "» одобрен и уже у тебя в коллекции."));
        } else {
            STORE.addGrant(p.authorUuid(), id);
            STORE.addNotice(p.authorUuid(), "Твой эффект «" + def.name() + "» одобрен и добавлен в коллекцию.");
        }
        return "Одобрено, автор получил эффект";
    }

    private static String reject(MinecraftServer server, String pid, String reason) {
        var p = STORE.pending(pid);
        if (p == null) return "Заявка не найдена";
        STORE.removePending(pid);
        String text = "Твой эффект «" + p.def().name() + "» отклонён" + (reason == null || reason.isBlank() ? "." : ": " + reason.trim());
        var author = server.getPlayerList().getPlayer(UUID.fromString(p.authorUuid()));
        if (author != null) author.sendSystemMessage(Component.literal(text)); else STORE.addNotice(p.authorUuid(), text);
        return "Заявка отклонена";
    }
}
