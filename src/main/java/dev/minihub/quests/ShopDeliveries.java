package dev.minihub.quests;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.function.BooleanSupplier;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Prediction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class ShopDeliveries {
    private record Source(String title, String prefix) {}
    private record Loot(String title, ResourceKey<LootTable> key) {}
    private record Placement(BlockPos position, List<BlockPos> toClear, boolean needsFooting) {
        Placement(BlockPos position, List<BlockPos> toClear) { this(position, toClear, true); }
    }
    private static final int RADIUS = 2;
    private static final int CHEST_SEARCH_RADIUS = 20;
    private static final List<Source> SOURCES = List.of(
        new Source("заброшенный лагерь", "abandoned_camp_"),
        new Source("заброшенная шахта", "abandoned_mineshaft"),
        new Source("древний город", "ancient_city"),
        new Source("развалины бастиона", "bastion_"),
        new Source("зарытое сокровище", "buried_treasure"),
        new Source("пустынная пирамида", "desert_pyramid"),
        new Source("город Края", "end_city_treasure"),
        new Source("иглу", "igloo_chest"),
        new Source("храм в джунглях", "jungle_temple"),
        new Source("крепость Незера", "nether_bridge"),
        new Source("аванпост разбойников", "pillager_outpost"),
        new Source("разрушенный портал", "ruined_portal"),
        new Source("затонувший корабль", "shipwreck_"),
        new Source("сокровищница", "simple_dungeon"),
        new Source("подземная крепость", "stronghold_"),
        new Source("дворец испытаний", "trial_chambers/"),
        new Source("подводные руины", "underwater_ruin_"),
        new Source("лесной особняк", "woodland_mansion")
    );

    static String trader(ServerPlayer buyer) { return trader(buyer, true); }

    static String trader(ServerPlayer buyer, boolean paid) {
        String suffix = paid ? " Монеты сохранены." : "";
        var placement = placement(buyer);
        if (placement == null) return "Для торговца нет безопасного места поблизости." + suffix;
        var level = buyer.level();
        var position = placement.position();
        var trader = EntityTypes.WANDERING_TRADER.create(level, EntitySpawnReason.TRIGGERED);
        if (trader == null) return "Торговец не появился." + suffix;
        trader.snapTo(Vec3.atBottomCenterOf(position), buyer.getYRot() + 180, 0);
        var problem = deliver(buyer, ShopService.TRADER, paid, placement, () -> {
            if (!level.noCollision(trader)) return false;
            trader.finalizeSpawn(level, level.getCurrentDifficultyAt(position), EntitySpawnReason.TRIGGERED, null);
            trader.setDespawnDelay(48000);
            return level.addFreshEntity(trader);
        }, "Торговец не появился.");
        if (problem != null) return problem;
        if (paid) QuestShop.announcePurchase(buyer, ShopService.TRADER.title);
        return "Странствующий торговец появился рядом";
    }

    static String chest(ServerPlayer buyer) { return chest(buyer, true); }

    static String chest(ServerPlayer buyer, boolean paid) {
        String suffix = paid ? " Монеты сохранены." : "";
        var grounded = placement(buyer);
        var placement = grounded == null ? floatingChestPlacement(buyer) : grounded;
        var position = placement == null ? null : placement.position();
        var loot = roll(buyer, position == null ? buyer.blockPosition() : position);
        if (loot == null) return "Не удалось подобрать добычу." + suffix;
        var level = buyer.level();
        Direction facing = buyer.getDirection().getOpposite();
        var problem = deliver(buyer, ShopService.DUNGEON_CHEST, paid, placement, () -> {
            if (position == null) {
                givePortableLoot(buyer, loot.contents());
                return true;
            }
            var state = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing);
            if (!level.setBlock(position, state, Block.UPDATE_ALL)) return false;
            if (!(level.getBlockEntity(position) instanceof ChestBlockEntity chest)) {
                if (level.getBlockState(position).is(Blocks.CHEST)) level.removeBlock(position, false);
                return false;
            }
            for (int i = 0; i < loot.contents.getContainerSize(); i++) chest.setItem(i, loot.contents.getItem(i));
            chest.setChanged();
            return true;
        }, "Сундук не появился.");
        if (problem != null) return problem;
        var announcement = paid ? QuestShop.purchaseMessage(buyer, ShopService.DUNGEON_CHEST.title)
            : Component.empty().append(QuestShop.playerName(buyer)).append(" получил за ивент «")
                .append(Component.literal(ShopService.DUNGEON_CHEST.title).withStyle(ChatFormatting.RED)).append("»");
        announcement.append(" · добыча из «").append(Component.literal(loot.title).withStyle(ChatFormatting.GREEN)).append("».");
        var recipients = QuestShop.participants(buyer);
        QuestShop.announce(recipients.isEmpty() ? List.of(buyer) : recipients, announcement);
        if (position == null) return "Добыча из «" + loot.title + "» выдана в шалкеровом ящике.";
        buyer.sendSystemMessage(Component.literal("Координаты твоего сундука: ").append(Component.literal(
            "X " + position.getX() + ", Y " + position.getY() + ", Z " + position.getZ()).withStyle(ChatFormatting.GREEN)));
        return "Рядом появился сундук с добычей: «" + loot.title + "»";
    }

    private static void givePortableLoot(ServerPlayer buyer, SimpleContainer contents) {
        var items = new ArrayList<ItemStack>(contents.getContainerSize());
        for (int slot = 0; slot < contents.getContainerSize(); slot++) items.add(contents.getItem(slot));
        var bundle = new ItemStack(Items.SHULKER_BOX);
        bundle.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        bundle.set(DataComponents.CUSTOM_NAME, Component.literal("Сундук с добычей"));
        buyer.getInventory().placeItemBackInInventory(bundle, Prediction.SERVER_ONLY);
    }

    private static String deliver(ServerPlayer player, ShopService item, boolean paid, Placement placement,
            BooleanSupplier place, String failureMessage) {
        var wallet = paid ? QuestsMod.session(player).account : null;
        if (paid) {
            int price = QuestAdmin.price(item);
            if (wallet == null || wallet.coins() < price) return "Не хватает монет";
            if (!QuestsMod.update(player, wallet.spend(price, item.id))) return "Покупка не сохранилась";
            MatchRecorder.spent(player, price, item.id);
        }
        try {
            if ((placement == null || clearSpace(player.level(), placement)) && place.getAsBoolean()) return null;
        } catch (RuntimeException failure) {
            QuestsMod.LOG.error("Could not deliver {}", item.id, failure);
        }
        if (!paid) return failureMessage;
        if (QuestsMod.update(player, wallet)) return failureMessage + " Монеты возвращены.";
        return failureMessage + " Не удалось вернуть монеты.";
    }

    private record FilledLoot(String title, SimpleContainer contents) {}

    private static FilledLoot roll(ServerPlayer player, BlockPos position) {
        var random = player.getRandom();
        var registries = player.level().getServer().reloadableRegistries();
        var groups = new ArrayList<List<Loot>>();
        for (var source : SOURCES) {
            var tables = new ArrayList<Loot>();
            for (var key : BuiltInLootTables.all()) {
                var path = key.identifier().getPath();
                if (path.startsWith("chests/" + source.prefix) && !path.startsWith("chests/trial_chambers/reward")
                        && !path.endsWith("_dispenser") && registries.getLootTable(key) != LootTable.EMPTY) {
                    tables.add(new Loot(source.title, key));
                }
            }
            if (!tables.isEmpty()) groups.add(tables);
        }
        while (!groups.isEmpty()) {
            var group = groups.remove(random.nextInt(groups.size()));
            var pick = group.get(random.nextInt(group.size()));
            var params = new LootParams.Builder(player.level()).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(position))
                .create(LootContextParamSets.CHEST);
            var contents = new SimpleContainer(27);
            registries.getLootTable(pick.key).fill(contents, params, random.nextLong());
            if (!contents.isEmpty()) return new FilledLoot(pick.title, contents);
        }
        return null;
    }

    private static Placement placement(ServerPlayer player) {
        var level = player.level();
        var origin = player.blockPosition();
        var preferred = origin.relative(player.getDirection(), RADIUS);
        var columns = new ArrayList<BlockPos>();
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                int distance = x * x + z * z;
                if (distance > 0 && distance <= RADIUS * RADIUS) columns.add(origin.offset(x, 0, z));
            }
        }
        columns.sort(Comparator.comparingDouble(pos -> pos.distSqr(preferred)));
        boolean allowClearing = level.getGameRules().get(GameRules.BLOCK_DROPS);
        Placement fallback = null;
        for (int height : new int[]{0, 1, -1}) {
            for (var column : columns) {
                var pos = column.offset(0, height, 0);
                if (!QuestShop.safeFooting(level, pos) || occupied(level, pos)) continue;
                var toClear = new ArrayList<BlockPos>(2);
                for (var cell : List.of(pos.above(), pos)) {
                    if (!level.getBlockState(cell).isAir()) toClear.add(cell);
                }
                if (toClear.isEmpty()) return new Placement(pos, List.of());
                if (allowClearing && (fallback == null || toClear.size() < fallback.toClear().size())
                        && toClear.stream().allMatch(cell -> canClear(level, cell))) {
                    fallback = new Placement(pos, List.copyOf(toClear));
                }
            }
        }
        return fallback;
    }

    private static Placement floatingChestPlacement(ServerPlayer player) {
        var level = player.level();
        var origin = player.blockPosition();
        var front = origin.relative(player.getDirection());
        if (emptyChestSpace(level, front)) return new Placement(front, List.of(), false);
        int radius = CHEST_SEARCH_RADIUS;
        for (var pos : BlockPos.withinManhattan(origin, radius)) {
            if (pos.getX() == origin.getX() && pos.getZ() == origin.getZ()
                    || pos.distSqr(origin) > radius * radius || !emptyChestSpace(level, pos)) continue;
            return new Placement(pos.immutable(), List.of(), false);
        }
        return null;
    }

    private static boolean emptyChestSpace(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && !level.isOutsideBuildHeight(pos.above())
            && level.getWorldBorder().isWithinBounds(pos)
            && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
            && level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir() && !occupied(level, pos);
    }

    private static boolean occupied(ServerLevel level, BlockPos pos) {
        var space = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + 2, pos.getZ() + 1);
        return !level.getEntities((Entity) null, space, entity -> entity.isAlive() && !entity.isSpectator()
            && !(entity instanceof ItemEntity) && !(entity instanceof ExperienceOrb)).isEmpty();
    }

    private static boolean canClear(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        var block = state.getBlock();
        String id = BuiltInRegistries.BLOCK.getKey(block).getPath();
        return state.getFluidState().isEmpty() && state.getDestroySpeed(level, pos) >= 0
            && !(block instanceof AbstractFurnaceBlock) && !id.endsWith("_ore")
            && !state.is(Blocks.ANCIENT_DEBRIS) && !state.is(Blocks.NETHER_PORTAL);
    }

    private static boolean clearSpace(ServerLevel level, Placement placement) {
        // Check both cells before touching either block, then let vanilla drop inventory contents.
        var pos = placement.position();
        if (!placement.needsFooting()) return emptyChestSpace(level, pos);
        if (!QuestShop.safeFooting(level, pos) || occupied(level, pos)) return false;
        if (!placement.toClear().isEmpty() && (!level.getGameRules().get(GameRules.BLOCK_DROPS)
                || !placement.toClear().stream().allMatch(cell -> level.getBlockState(cell).isAir() || canClear(level, cell)))) {
            return false;
        }
        for (var cell : placement.toClear()) {
            if (!level.getBlockState(cell).isAir() && (!canClear(level, cell) || !level.destroyBlock(cell, true))) return false;
        }
        return QuestShop.safeFooting(level, pos) && level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir();
    }

    private ShopDeliveries() {}
}
