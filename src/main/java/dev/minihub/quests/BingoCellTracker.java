package dev.minihub.quests;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/**
 * Server-side checks for the custom Bingo cells (data/minihub/yet-another-minecraft-bingo/objectives/challenge) that
 * Bingo cannot measure alone. Each cell reads a dummy scoreboard objective {@code mh_<id>}, which this class fills.
 * Scores only go up during a match. They are zeroed when a new match starts. Cells that are plain stats are not here:
 * Bingo measures them itself relative to the match start.
 *
 * <p>The heavy scan runs once per second and only while a Bingo match is live ({@link QuestRounds#playing()}).
 */
final class BingoCellTracker {
    private BingoCellTracker() {}

    static final String FLOWERS = "mh_flowers_10";
    static final String GLASS = "mh_stained_glass_6";
    static final String WOOL = "mh_wool_5_colors";
    static final String MAP = "mh_explored_map";
    static final String CAKE = "mh_eat_whole_cake";
    static final String NETHER_BED = "mh_sleep_in_nether";
    static final String LOCKSMITH = "mh_locksmith";
    static final String ARMOR_STAND = "mh_dress_armor_stand";
    static final String KILL_TYPES = "mh_kill_5_mob_types";
    private static final List<String> OBJECTIVES = List.of(FLOWERS, GLASS, WOOL, MAP, CAKE, NETHER_BED, LOCKSMITH,
        ARMOR_STAND, KILL_TYPES);

    /** A map counts as explored when this share of its pixels is painted. */
    private static final double MAP_COVERAGE = 0.99;
    private static final int CAKE_BITES = 7;

    private static final TagKey<Item> FLOWER_TAG = TagKey.create(Registries.ITEM, Identifier.parse("minecraft:flowers"));
    private static final TagKey<Item> DOOR_TAG = TagKey.create(Registries.ITEM, Identifier.parse("minecraft:wooden_doors"));
    private static final TagKey<Item> TRAPDOOR_TAG = TagKey.create(Registries.ITEM, Identifier.parse("minecraft:wooden_trapdoors"));

    private record Baseline(Map<String, Integer> crafted, Map<String, Integer> killed) {}
    private record Saved(String game, Map<String, Baseline> players) {}
    private record Eat(UUID player, ResourceKey<Level> dimension, BlockPos pos, int before) {}
    private static final class Cake {
        UUID owner;
        int bites;
        Cake(UUID owner, int bites) { this.owner = owner; this.bites = bites; }
    }
    private record Stand(UUID player, ArmorStand stand, int before) {}
    private record CakeKey(ResourceKey<Level> dimension, BlockPos pos) {}

    private static String game = "";
    private static final Map<UUID, Baseline> baselines = new HashMap<>();
    private static final Map<CakeKey, Cake> cakes = new HashMap<>();
    private static final Map<String, Eat> eats = new LinkedHashMap<>();
    private static final Map<String, Stand> stands = new LinkedHashMap<>();
    private static List<Item> glassItems;
    private static List<Item> woolItems;
    private static boolean warned;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests/bingo-cells.json");
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            load();
            ensureObjectives(server);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            cakes.clear();
            eats.clear();
            stands.clear();
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || game.isEmpty() || !QuestsMod.canProgress(sp)) {
                return InteractionResult.PASS;
            }
            BlockPos pos = hit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof CakeBlock) {
                int bites = state.getValue(CakeBlock.BITES);
                eats.putIfAbsent(sp.getUUID() + "@" + level.dimension().identifier() + "@" + pos.asLong(),
                    new Eat(sp.getUUID(), level.dimension(), pos.immutable(), bites));
            } else if (state.getBlock() instanceof BedBlock && level.dimension().equals(Level.NETHER)) {
                // Set before the explosion: the player may not live to the next tick.
                raise(sp, NETHER_BED, 1);
            }
            return InteractionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || !(entity instanceof ArmorStand stand)
                    || game.isEmpty() || !QuestsMod.canProgress(sp)) {
                return InteractionResult.PASS;
            }
            stands.putIfAbsent(sp.getUUID() + "@" + stand.getUUID(), new Stand(sp.getUUID(), stand, armorPieces(stand)));
            return InteractionResult.PASS;
        });
        ServerTickEvents.END_SERVER_TICK.register(BingoCellTracker::tick);
    }

    // ---------------------------------------------------------------- lifecycle

    private static void tick(MinecraftServer server) {
        if (!QuestsMod.ROUNDS.playing()) return;
        String current = QuestsMod.ROUNDS.current().playedGame();
        if (current.isEmpty()) return;
        try {
            if (!current.equals(game)) startMatch(server, current);
            resolveStands(server);
            resolveEats(server);
            if (server.getTickCount() % 20 == 0) scan(server);
        } catch (RuntimeException failure) {
            if (!warned) QuestsMod.LOG.warn("Custom Bingo cell tracker failed", failure);
            warned = true;
        }
    }

    private static void ensureObjectives(MinecraftServer server) {
        var board = server.getScoreboard();
        for (String name : OBJECTIVES) {
            if (board.getObjective(name) != null) continue;
            board.addObjective(name, ObjectiveCriteria.DUMMY, Component.literal(name), ObjectiveCriteria.RenderType.INTEGER,
                false, null);
        }
    }

    private static void startMatch(MinecraftServer server, String id) {
        game = id;
        baselines.clear();
        cakes.clear();
        eats.clear();
        stands.clear();
        ensureObjectives(server);
        var board = server.getScoreboard();
        for (String name : OBJECTIVES) {
            Objective objective = board.getObjective(name);
            for (var entry : List.copyOf(board.listPlayerScores(objective))) {
                board.resetSinglePlayerScore(ScoreHolder.forNameOnly(entry.owner()), objective);
            }
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            for (String name : OBJECTIVES) board.getOrCreatePlayerScore(player, board.getObjective(name)).set(0);
            baselines.put(player.getUUID(), snapshot(player));
        }
        save();
        QuestsMod.LOG.info("Custom Bingo cells reset for game {}", id);
    }

    private static void scan(MinecraftServer server) {
        ensureObjectives(server);
        boolean added = false;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!QuestsMod.canProgress(player)) continue;
            scanInventory(player);
            Baseline base = baselines.get(player.getUUID());
            if (base == null) {
                baselines.put(player.getUUID(), snapshot(player));
                added = true;
                continue;
            }
            raise(player, LOCKSMITH, craftedKinds(player, base));
            raise(player, KILL_TYPES, killedKinds(player, base));
        }
        if (added) save();
    }

    // ---------------------------------------------------------------- inventory cells

    private static void scanInventory(ServerPlayer player) {
        Set<Item> flowers = new HashSet<>();
        Set<Item> glass = new HashSet<>();
        Set<Item> wool = new HashSet<>();
        boolean explored = false;
        var inventory = player.getInventory();
        var glassSet = Set.copyOf(glass());
        var woolSet = Set.copyOf(wool());
        for (int slot = 0; slot <= inventory.getContainerSize(); slot++) {
            ItemStack stack = slot == inventory.getContainerSize() ? player.getOffhandItem() : inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            Item item = stack.getItem();
            if (stack.is(FLOWER_TAG)) flowers.add(item);
            if (glassSet.contains(item)) glass.add(item);
            if (woolSet.contains(item)) wool.add(item);
            if (!explored && item == Items.FILLED_MAP) explored = fullyExplored(stack, player.level());
        }
        raise(player, FLOWERS, flowers.size());
        raise(player, GLASS, glass.size());
        raise(player, WOOL, wool.size());
        if (explored) raise(player, MAP, 1);
    }

    private static boolean fullyExplored(ItemStack stack, Level level) {
        var data = MapItem.getSavedData(stack, level);
        if (data == null || data.colors == null || data.colors.length == 0) return false;
        int painted = 0;
        for (byte color : data.colors) if (color != 0) painted++;
        return painted >= data.colors.length * MAP_COVERAGE;
    }

    private static List<Item> glass() {
        if (glassItems == null) glassItems = colored("_stained_glass", false);
        return glassItems;
    }

    private static List<Item> wool() {
        if (woolItems == null) woolItems = colored("_wool", true);
        return woolItems;
    }

    private static List<Item> colored(String suffix, boolean withoutWhite) {
        var result = new ArrayList<Item>();
        for (DyeColor color : DyeColor.values()) {
            if (withoutWhite && color == DyeColor.WHITE) continue;
            BuiltInRegistries.ITEM.get(Identifier.parse("minecraft:" + color.getName() + suffix)).ifPresent(h -> result.add(h.value()));
        }
        return result;
    }

    // ---------------------------------------------------------------- stat deltas

    private static Baseline snapshot(ServerPlayer player) {
        var crafted = new HashMap<String, Integer>();
        for (Item item : woodenDoorItems()) crafted.put(key(item), craftedCount(player, item));
        var killed = new HashMap<String, Integer>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            if (isPlayer(type)) continue;
            killed.put(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(), killedCount(player, type));
        }
        return new Baseline(crafted, killed);
    }

    private static int craftedKinds(ServerPlayer player, Baseline base) {
        int kinds = 0;
        for (Item item : woodenDoorItems()) {
            if (craftedCount(player, item) > base.crafted().getOrDefault(key(item), 0)) kinds++;
        }
        return kinds;
    }

    private static int killedKinds(ServerPlayer player, Baseline base) {
        int kinds = 0;
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            if (isPlayer(type)) continue;
            int now = killedCount(player, type);
            if (now > 0 && now > base.killed().getOrDefault(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(), 0)) kinds++;
        }
        return kinds;
    }

    private static boolean isPlayer(EntityType<?> type) {
        return "minecraft:player".equals(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
    }

    private static List<Item> woodenDoors;

    private static List<Item> woodenDoorItems() {
        if (woodenDoors == null) {
            var result = new ArrayList<Item>();
            for (Item item : BuiltInRegistries.ITEM) {
                var stack = new ItemStack(item);
                if (stack.is(DOOR_TAG) || stack.is(TRAPDOOR_TAG)) result.add(item);
            }
            woodenDoors = result;
        }
        return woodenDoors;
    }

    private static String key(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static int craftedCount(ServerPlayer player, Item item) {
        return player.getStats().getValue(Stats.ITEM_CRAFTED.get(item));
    }

    private static int killedCount(ServerPlayer player, EntityType<?> type) {
        return player.getStats().getValue(Stats.ENTITY_KILLED.get(type));
    }

    // ---------------------------------------------------------------- cake and armor stand

    private static void resolveEats(MinecraftServer server) {
        if (eats.isEmpty()) return;
        var pending = List.copyOf(eats.values());
        eats.clear();
        for (Eat eat : pending) {
            var level = server.getLevel(eat.dimension());
            ServerPlayer player = server.getPlayerList().getPlayer(eat.player());
            if (level == null || player == null) continue;
            BlockState now = level.getBlockState(eat.pos());
            boolean eaten = now.getBlock() instanceof CakeBlock
                ? now.getValue(CakeBlock.BITES) == eat.before() + 1
                : eat.before() == CAKE_BITES - 1 && now.isAir();
            if (!eaten) continue;
            var key = new CakeKey(eat.dimension(), eat.pos());
            Cake cake = cakes.get(key);
            if (cake == null || cake.bites != eat.before()) {
                // A fresh whole cake starts a new record, a cake someone else has begun is not tracked.
                cake = eat.before() == 0 ? new Cake(player.getUUID(), 0) : null;
                if (cake == null) {
                    cakes.put(key, new Cake(null, CAKE_BITES));
                    continue;
                }
                cakes.put(key, cake);
            }
            if (cake.owner == null || !cake.owner.equals(player.getUUID())) {
                cake.owner = null;
                cake.bites = eat.before() + 1;
                continue;
            }
            cake.bites++;
            if (cake.bites >= CAKE_BITES) {
                raise(player, CAKE, 1);
                cakes.remove(key);
            }
        }
    }

    private static int armorPieces(ArmorStand stand) {
        int count = 0;
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            if (slot.isArmor() && !stand.getItemBySlot(slot).isEmpty()) count++;
        }
        return count;
    }

    private static void resolveStands(MinecraftServer server) {
        if (stands.isEmpty()) return;
        var pending = List.copyOf(stands.values());
        stands.clear();
        for (Stand entry : pending) {
            if (entry.stand().isRemoved() || armorPieces(entry.stand()) <= entry.before()) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(entry.player());
            if (player != null) raise(player, ARMOR_STAND, 1);
        }
    }

    // ---------------------------------------------------------------- scores

    /** Raises the score, never lowers it. */
    private static void raise(ServerPlayer player, String objective, int value) {
        if (value <= 0) return;
        var board = player.level().getServer().getScoreboard();
        Objective target = board.getObjective(objective);
        if (target == null) return;
        var score = board.getOrCreatePlayerScore(player, target);
        if (value > score.get()) score.set(value);
    }

    // ---------------------------------------------------------------- persistence (baselines survive a restart)

    private static void load() {
        game = "";
        baselines.clear();
        try {
            Saved saved = QuestAccounts.readJson(file(), Saved.class);
            if (saved == null || saved.game() == null || saved.players() == null) return;
            game = saved.game();
            saved.players().forEach((id, base) -> baselines.put(UUID.fromString(id), base));
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.warn("Could not read custom Bingo cell baselines", failure);
        }
    }

    private static void save() {
        var players = new HashMap<String, Baseline>();
        baselines.forEach((id, base) -> players.put(id.toString(), base));
        try {
            QuestAccounts.writeJson(file(), new Saved(game, players));
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.warn("Could not save custom Bingo cell baselines", failure);
        }
    }
}
