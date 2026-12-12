package dev.minihub.quests;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.fish.Pufferfish;
import net.minecraft.world.entity.animal.golem.AbstractGolem;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.golem.SnowGolem;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.Strider;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.arrow.SpectralArrow;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class QuestEvents {
    private static final String EGG = "minihub_quest_egg";
    private static final String EGG_PICKUP = "minihub_quest_egg_pickup";
    private static final String HONEY = "minihub_quest_honey";
    private static final String SNOW = "minihub_quest_snow";
    private static final String NAMED = "minihub_quest_named";
    private static final String ARGUMENT = "Последний аргумент";
    private static final List<Direction> BANKS = List.of(Direction.NORTH, Direction.EAST);
    private static final Set<Item> FISH = Set.of(Items.COD, Items.SALMON, Items.TROPICAL_FISH, Items.PUFFERFISH);
    private static final ThreadLocal<BlockUse> BLOCK_USE = new ThreadLocal<>();
    private static final ThreadLocal<BreakUse> BLOCK_BREAK = new ThreadLocal<>();
    private static final ThreadLocal<ServerPlayer> FISH_POISON = new ThreadLocal<>();

    private QuestEvents() {}

    static void register() {
        ServerEntityEvents.ENTITY_LOAD.register(QuestWorld::loadEntity);
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            QuestWorld.SKELETON_TARGETS.remove(entity.getUUID());
            QuestWorld.FIREBALL_GHASTS.remove(entity.getUUID());
        });
        ServerLivingEntityEvents.AFTER_DEATH.register(QuestEvents::mobDied);
        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, damage, blocked) -> {
            if (victim instanceof ServerPlayer player && player.isAlive() && damage > 0 && !blocked
                    && player.getVehicle() instanceof Pig && isArrow(source.getDirectEntity())) {
                QuestsMod.award(player, Quest.PIG_ARROW);
            }
        });
    }

    record BlockUse(ServerPlayer player, BlockPos clicked, BlockPos placedPos, ItemStack item, BlockState before,
                    BlockState clickedBefore, boolean recordWasPresent) {}
    record BreakUse(ServerPlayer player, QuestWorld.Site site, UUID snowGolem) {}

    static BlockUse use() {
        return BLOCK_USE.get();
    }

    public static InteractionResult useOn(ServerPlayer player, Level level, ItemStack item, InteractionHand hand,
            BlockHitResult hit, Supplier<InteractionResult> action) {
        if (!QuestsMod.canProgress(player)) return action.get();
        BlockPos clicked = hit.getBlockPos();
        BlockPos placed = item.getItem() instanceof BlockItem ? new BlockPlaceContext(player, hand, item, hit).getClickedPos() : clicked;
        var use = new BlockUse(player, clicked, placed, item.copy(), level.getBlockState(placed), level.getBlockState(clicked),
            level.getBlockEntity(clicked) instanceof JukeboxBlockEntity jukebox && !jukebox.getTheItem().isEmpty());
        var previous = BLOCK_USE.get();
        BLOCK_USE.set(use);
        try {
            InteractionResult result = action.get();
            if (result.consumesAction()) usedBlock(use);
            return result;
        } finally {
            if (previous == null) BLOCK_USE.remove();
            else BLOCK_USE.set(previous);
        }
    }

    private static void usedBlock(BlockUse use) {
        ServerPlayer player = use.player();
        ServerLevel level = player.level();
        var site = new QuestWorld.Site(level, use.placedPos());
        changedBlock(player, site, use.before());
        var clickedSite = new QuestWorld.Site(level, use.clicked());
        if (!clickedSite.equals(site)) changedBlock(player, clickedSite, use.clickedBefore());
        BlockState changed = level.getBlockState(use.clicked());
        if (QuestsMod.extraActive(player, Quest.CAMPFIRE_FISH) && changed.getBlock() instanceof CampfireBlock
                && use.clickedBefore().getBlock() instanceof CampfireBlock
                && !use.clickedBefore().getValue(CampfireBlock.LIT) && changed.getValue(CampfireBlock.LIT)) {
            QuestWorld.CAMPFIRES.put(clickedSite, player.getUUID());
        }
        if (QuestsMod.extraActive(player, Quest.TWO_RECORDS) && !use.recordWasPresent()
                && level.getBlockEntity(use.clicked()) instanceof JukeboxBlockEntity jukebox
                && !jukebox.getTheItem().isEmpty() && jukebox.getTheItem().is(use.item().getItem())) {
            var activity = QuestsMod.session(player).activity;
            Set<Item> discs = activity.records.computeIfAbsent(clickedSite, ignored -> new HashSet<>());
            discs.add(jukebox.getTheItem().getItem());
            activity.setProgress(player, Quest.TWO_RECORDS, discs.size());
        }
    }

    private static void changedBlock(ServerPlayer player, QuestWorld.Site site, BlockState before) {
        ServerLevel level = site.level();
        BlockState after = level.getBlockState(site.pos());
        if (after != before) QuestWorld.SNOW.remove(site);
        if (after.getBlock() != before.getBlock()) {
            if (after.getBlock() instanceof CampfireBlock && after.getValue(CampfireBlock.LIT)) {
                if (QuestsMod.extraActive(player, Quest.CAMPFIRE_FISH)) QuestWorld.CAMPFIRES.put(site, player.getUUID());
            }
            if (after.is(Blocks.BELL) && QuestsMod.extraActive(player, Quest.HIGH_BELL)) {
                QuestWorld.BELLS.put(site, player.getUUID());
            }
            if (after.getBlock() instanceof FlowerPotBlock pot && pot.getPotted().defaultBlockState().is(BlockTags.FLOWERS)
                    && site.pos().getY() == -50) {
                QuestsMod.award(player, Quest.DEEP_POT);
            }
            if (QuestWorld.flowerAt(after) && QuestsMod.extraActive(player, Quest.DEATH_SIGN)) {
                QuestsMod.session(player).activity.memorial(player, site, true);
            }
            if (after.is(BlockTags.ALL_SIGNS) && QuestsMod.extraActive(player, Quest.DEATH_SIGN)) {
                QuestsMod.session(player).activity.memorial(player, site, false);
            }
            if (after.is(Blocks.POPPY) && QuestsMod.extraActive(player, Quest.GOLEM_POPPY)) {
                var neighboring = level.getEntitiesOfClass(IronGolem.class, new AABB(site.pos()).inflate(5),
                    golem -> golem.isAlive() && player.getUUID().equals(QuestWorld.GOLEMS.get(golem.getUUID()))
                        && golem.distanceToSqr(Vec3.atCenterOf(site.pos())) <= 25);
                if (!neighboring.isEmpty()) QuestsMod.award(player, Quest.GOLEM_POPPY);
            }
        }
    }

    public static boolean breakBlock(ServerPlayer player, BlockPos pos, BooleanSupplier action) {
        ServerLevel level = player.level();
        var site = new QuestWorld.Site(level, pos);
        BlockState state = level.getBlockState(pos);
        boolean allowed = QuestsMod.canProgress(player);
        var previous = BLOCK_BREAK.get();
        BLOCK_BREAK.set(new BreakUse(player, site, allowed ? QuestWorld.SNOW.get(site) : null));
        ItemStack before = allowed ? player.getMainHandItem().copy() : ItemStack.EMPTY;
        try {
            boolean result = action.getAsBoolean();
            if (result && !level.getBlockState(pos).equals(state)) {
                QuestWorld.removeBlock(site);
                if (state.is(Blocks.JUKEBOX) || state.getBlock() instanceof CampfireBlock) {
                    QuestsMod.forgetSite(site);
                }
                if (allowed) brokeBlock(player, state, before);
            }
            return result;
        } finally {
            if (previous == null) BLOCK_BREAK.remove();
            else BLOCK_BREAK.set(previous);
        }
    }

    private static void brokeBlock(ServerPlayer player, BlockState state, ItemStack tool) {
        ServerCatalog.record(player, ServerCatalog.Trigger.BREAK_BLOCK, BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        if (state.is(Blocks.COBBLESTONE) && tool.is(Items.DIAMOND_PICKAXE) && player.getMainHandItem().isEmpty()) {
            QuestsMod.award(player, Quest.PICK_BREAK);
        }
        if (state.is(BlockTags.DIRT) && tool.is(Items.WOODEN_SHOVEL)
                && ownedTrace(tool, NAMED, player) && tool.has(DataComponents.CUSTOM_NAME) && player.getMainHandItem().isEmpty()) {
            QuestsMod.award(player, Quest.NAMED_SHOVEL);
        }
        if ((state.is(Blocks.DIAMOND_ORE) || state.is(Blocks.DEEPSLATE_DIAMOND_ORE))
                && player.isOnFire() && tool.isCorrectToolForDrops(state)) {
            QuestsMod.award(player, Quest.BURNING_ORE);
        }
        if (state.is(Blocks.GLOWSTONE) && player.getVehicle() instanceof Strider) QuestsMod.award(player, Quest.STRIDER_GLOW);
    }

    public static List<ItemStack> snowDrops(BlockPos pos, List<ItemStack> drops) {
        BreakUse using = BLOCK_BREAK.get();
        if (using == null || using.snowGolem() == null || !using.site().pos().equals(pos)
                || !using.player().getUUID().equals(QuestWorld.GOLEMS.get(using.snowGolem()))
                || !QuestsMod.extraActive(using.player(), Quest.GOLEM_SNOW)) return drops;
        for (ItemStack drop : drops) {
            if (drop.is(Items.SNOWBALL)) putTrace(drop, SNOW, stamp(using.player()) + "/" + using.snowGolem());
        }
        return drops;
    }

    public static void snowPlaced(SnowGolem golem, ServerLevel level, BlockPos pos) {
        if (QuestsMod.selected(Quest.GOLEM_SNOW) && QuestWorld.GOLEMS.containsKey(golem.getUUID())) {
            QuestWorld.SNOW.put(new QuestWorld.Site(level, pos), golem.getUUID());
        }
    }

    public static ItemStack laidEgg(ItemStack egg) {
        if (QuestsMod.ROUNDS.playing() && QuestsMod.selected(Quest.EGG_GOLEM)) {
            putTrace(egg, EGG, QuestsMod.ROUNDS.current().id());
        }
        return egg;
    }

    public static boolean pickup(ServerPlayer player, ItemStack stack, BooleanSupplier pickup) {
        String egg = trace(stack, EGG);
        String oldOwner = trace(stack, EGG_PICKUP);
        String snow = trace(stack, SNOW);
        int before = stack.getCount();
        boolean eggTagged = QuestsMod.ROUNDS.current().id().equals(egg) && QuestsMod.extraActive(player, Quest.EGG_GOLEM);
        if (eggTagged) putTrace(stack, EGG_PICKUP, stamp(player));
        else if (!egg.isEmpty()) {
            putTrace(stack, EGG, "");
            putTrace(stack, EGG_PICKUP, "");
        }
        if (!snow.isEmpty()) putTrace(stack, SNOW, "");
        try {
            boolean picked = pickup.getAsBoolean();
            int moved = before - stack.getCount();
            String prefix = stamp(player) + "/";
            if (moved > 0 && snow.startsWith(prefix) && QuestsMod.extraActive(player, Quest.GOLEM_SNOW)) {
                for (var entry : QuestWorld.GOLEMS.entrySet()) {
                    if (entry.getValue().equals(player.getUUID()) && snow.equals(prefix + entry.getKey())) {
                        QuestsMod.session(player).activity.collectGolemSnow(player, entry.getKey(), moved);
                        break;
                    }
                }
            }
            return picked;
        } finally {
            if (!stack.isEmpty()) {
                if (!egg.isEmpty()) {
                    putTrace(stack, EGG, egg);
                    putTrace(stack, EGG_PICKUP, oldOwner);
                }
                if (!snow.isEmpty()) putTrace(stack, SNOW, snow);
            }
        }
    }

    public static void eggHit(Projectile projectile, ItemStack egg, Entity hit) {
        if (projectile.getOwner() instanceof ServerPlayer player && hit instanceof AbstractGolem
                && ownedTrace(egg, EGG_PICKUP, player)) QuestsMod.award(player, Quest.EGG_GOLEM);
    }

    public static void snowballHit(Projectile projectile, ItemStack snowball, Entity hit) {
        if (!(projectile.getOwner() instanceof ServerPlayer player)) return;
        if (hit instanceof Blaze && QuestsMod.extraActive(player, Quest.BLAZE_SNOW)) {
            QuestsMod.session(player).activity.addProgress(player, Quest.BLAZE_SNOW, 1);
        }
        if (hit instanceof Mob && ARGUMENT.equalsIgnoreCase(customName(snowball))) {
            QuestsMod.award(player, Quest.LAST_SNOWBALL);
        }
    }

    public static void anvilResult(ServerPlayer player, ItemStack source, ItemStack result) {
        if (!result.has(DataComponents.CUSTOM_NAME) || customName(result).equals(customName(source))) return;
        if (result.is(Items.WOODEN_SHOVEL) && QuestsMod.extraActive(player, Quest.NAMED_SHOVEL)) {
            putTrace(result, NAMED, stamp(player));
        }
    }

    public static void filled(ServerPlayer player, ItemStack empty, ItemStack filled) {
        if (empty.is(Items.BUCKET) && filled.is(Items.MILK_BUCKET) && QuestActivity.dyedLeather(player, DyeColor.WHITE)) {
            QuestsMod.award(player, Quest.WHITE_MILK);
        }
    }

    public static void bottledHoney(ItemStack filled) {
        BlockUse interact = BLOCK_USE.get();
        if (filled.is(Items.HONEY_BOTTLE) && interact != null && QuestsMod.extraActive(interact.player(), Quest.HIVE_HONEY)) {
            putTrace(filled, HONEY, stamp(interact.player()));
        }
    }

    public static void pigFed(ServerPlayer player, Pig pig) {
        if (!QuestsMod.extraActive(player, Quest.PIG_FEED)) return;
        var activity = QuestsMod.session(player).activity;
        activity.fedPigs.add(pig.getUUID());
        activity.setProgress(player, Quest.PIG_FEED, activity.fedPigs.size());
    }

    public static void cakeEaten(ServerPlayer player) {
        if (QuestsMod.extraActive(player, Quest.DAILY_FOOD)) QuestsMod.session(player).activity.eat(player, Items.CAKE);
    }

    public static ItemStack consume(ServerPlayer player, ItemStack input, Supplier<ItemStack> action) {
        ItemStack before = input.copy();
        float health = player.getHealth();
        MobEffectInstance poison = player.getEffect(MobEffects.POISON);
        boolean pufferPoison = poison != null && QuestsMod.session(player).pufferPoison == poison;
        ItemStack output = before.is(Items.PUFFERFISH) ? pufferPoison(player, action) : action.get();
        if (!QuestsMod.canProgress(player)) return output;
        ServerCatalog.record(player, ServerCatalog.Trigger.CONSUME_ITEM, BuiltInRegistries.ITEM.getKey(before.getItem()));
        if (before.has(DataComponents.FOOD)) QuestsMod.session(player).activity.eat(player, before.getItem());
        if (QuestsMod.pending(player, Quest.MILK_SPRINT)) {
            QuestsMod.session(player).activity.milkSprint(player, before);
        }
        if (before.is(Items.GOLDEN_APPLE) && health > 0 && health <= 2.0f) QuestsMod.award(player, Quest.LAST_HEART);
        if (before.is(Items.MILK_BUCKET) && pufferPoison && !player.hasEffect(MobEffects.POISON)) QuestsMod.award(player, Quest.PUFFER_CURE);
        if (before.is(Items.HONEY_BOTTLE) && ownedTrace(before, HONEY, player) && nearHive(player)) QuestsMod.award(player, Quest.HIVE_HONEY);
        return output;
    }

    public static <T> T pufferPoison(ServerPlayer player, Supplier<T> event) {
        var previous = FISH_POISON.get();
        FISH_POISON.set(player);
        try {
            return event.get();
        } finally {
            if (previous == null) FISH_POISON.remove();
            else FISH_POISON.set(previous);
        }
    }

    public static void poisonChanged(ServerPlayer player, MobEffectInstance effect, Entity source) {
        if (!effect.is(MobEffects.POISON) || !QuestsMod.extraActive(player, Quest.PUFFER_CURE)) return;
        QuestsMod.session(player).pufferPoison = source instanceof Pufferfish || FISH_POISON.get() == player ? effect : null;
    }

    private static boolean nearHive(ServerPlayer player) {
        BlockPos p = player.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(p.offset(-5, -3, -5), p.offset(5, 3, 5))) {
            if (pos.distSqr(p) <= 25 && player.level().getBlockState(pos).getBlock() instanceof BeehiveBlock) return true;
        }
        return false;
    }

    public static void fishing(ServerPlayer player, FishingHook hook, Collection<ItemStack> loot) {
        if (!QuestsMod.canProgress(player) || loot.stream().noneMatch(stack -> FISH.contains(stack.getItem()))) return;
        if (player.getY() < 0 && hook.getY() < 0) QuestsMod.award(player, Quest.DEEP_FISH);
        if (!QuestsMod.extraActive(player, Quest.CAMPFIRE_FISH) || !player.onGround() || player.isInWater()) return;
        for (var entry : QuestWorld.CAMPFIRES.entrySet()) {
            var site = entry.getKey();
            if (site.level() != player.level() || !entry.getValue().equals(player.getUUID())
                    || site.pos().distSqr(player.blockPosition()) > 6 * 6) continue;
            var state = site.level().getBlockState(site.pos());
            if (state.getBlock() instanceof CampfireBlock && state.getValue(CampfireBlock.LIT) && besideWater(site)) {
                QuestsMod.award(player, Quest.CAMPFIRE_FISH);
                return;
            }
        }
    }

    private static boolean besideWater(QuestWorld.Site site) {
        for (BlockPos pos : BlockPos.betweenClosed(site.pos().offset(-3, -2, -3), site.pos().offset(3, 0, 3))) {
            if (site.level().getFluidState(pos).is(FluidTags.WATER)) return true;
        }
        return false;
    }

    static void riverBed(ServerPlayer player, BlockPos pos) {
        var level = player.level();
        if (!QuestsMod.extraActive(player, Quest.RIVER_BED) || !level.getBiome(pos).is(BiomeTags.IS_RIVER)) return;
        for (Direction direction : BANKS) {
            if (hasWater(level, pos, direction) && hasWater(level, pos, direction.getOpposite())) {
                QuestsMod.award(player, Quest.RIVER_BED);
                return;
            }
        }
    }

    private static boolean hasWater(ServerLevel level, BlockPos pos, Direction side) {
        for (int offset = 1; offset <= 3; offset++) {
            for (int drop = 0; drop <= 2; drop++) {
                if (level.getFluidState(pos.relative(side, offset).below(drop)).is(FluidTags.WATER)) return true;
            }
        }
        return false;
    }

    public static void bell(ServerPlayer player, BlockPos pos) {
        if (pos.getY() >= 120 && player.getUUID().equals(QuestWorld.BELLS.get(new QuestWorld.Site(player.level(), pos)))) {
            QuestsMod.award(player, Quest.HIGH_BELL);
        }
    }

    public static void trade(Villager villager, ServerPlayer player, ItemStack result) {
        if (result.is(Items.ENCHANTED_BOOK)) QuestsMod.award(player, Quest.BOOK_TRADE);
        if (villager.getVehicle() instanceof AbstractBoat && pumpkin(player)) QuestsMod.award(player, Quest.PUMPKIN_TRADE);
    }

    public static void playerDied(ServerPlayer player, DamageSource source) {
        MatchRecorder.death(player, source);
        if (!QuestsMod.canProgress(player)) return;
        var session = QuestsMod.session(player);
        if (session.account != null) {
            var death = new QuestAccounts.DeathPoint(QuestsMod.ROUNDS.current().id(),
                player.level().dimension().identifier().toString(), player.blockPosition().asLong());
            QuestsMod.update(player, session.account.withDeath(death));
        }
        session.activity.clearMilkSprint();
        if (player.getMainHandItem().is(Items.DIAMOND) || player.getOffhandItem().is(Items.DIAMOND)) {
            QuestsMod.award(player, Quest.DIAMOND_DEATH);
        }
        if (source.getEntity() instanceof Creeper && source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)
                && pumpkin(player)) QuestsMod.award(player, Quest.PUMPKIN_CREEPER);
        if (source.is(DamageTypes.FALLING_ANVIL)) QuestsMod.award(player, Quest.ANVIL_DEATH);
        if (source.is(DamageTypes.STALAGMITE)) QuestsMod.award(player, Quest.STALAGMITE_DEATH);
        if (QuestsMod.extraActive(player, Quest.DEATH_SIGN)) {
            var activity = QuestsMod.session(player).activity;
            activity.deathPlace = new QuestWorld.Site(player.level(), player.blockPosition());
            activity.memorialFlower = null;
            activity.memorialSign = null;
        }
    }

    public static Component deathMessage(DamageSource source, LivingEntity victim) {
        if (source.is(DamageTypes.STALAGMITE) && victim instanceof ServerPlayer player && QuestsMod.canProgress(player)) {
            return Component.empty().append(player.getDisplayName()).append(" подтыкал в жопу");
        }
        return null;
    }

    private static void mobDied(LivingEntity mob, DamageSource source) {
        if (!(mob.level() instanceof ServerLevel level) || mob instanceof ServerPlayer) return;
        if (mob instanceof AbstractGolem) {
            UUID id = QuestWorld.GOLEMS.remove(mob.getUUID());
            ServerPlayer builder = id == null ? null : level.getServer().getPlayerList().getPlayer(id);
            if (mob instanceof SnowGolem && builder != null) QuestsMod.session(builder).activity.refreshSnowProgress(builder);
        }
        Entity direct = source.getDirectEntity();
        Entity owner = source.getEntity();
        if (owner instanceof ServerPlayer killer) {
            ServerCatalog.record(killer, ServerCatalog.Trigger.KILL_MOB, BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()));
        }
        if (mob instanceof Skeleton && owner instanceof Wolf wolf && wolf.isTame() && wolf.getOwner() instanceof ServerPlayer player) {
            QuestsMod.award(player, Quest.WOLF_SKELETON);
        }
        if (mob instanceof Zombie && isArrow(direct) && owner instanceof Skeleton) {
            UUID id = QuestWorld.SKELETON_TARGETS.remove(direct.getUUID());
            ServerPlayer target = id == null ? null : level.getServer().getPlayerList().getPlayer(id);
            if (target != null && target.level() == level) QuestsMod.award(target, Quest.CROSS_FIRE);
        }
        if (!(owner instanceof ServerPlayer player)) return;
        if (mob instanceof Zombie && direct == player && player.getMainHandItem().is(ItemTags.SHOVELS)) {
            QuestsMod.award(player, Quest.SHOVEL_ZOMBIE);
        }
        if (mob instanceof Skeleton && isArrow(direct) && player.getVehicle() instanceof AbstractBoat) {
            QuestsMod.award(player, Quest.BOAT_ARCHER);
        }
        if (mob instanceof Spider && BlockPos.betweenClosedStream(player.getBoundingBox().deflate(0.01))
                .anyMatch(pos -> level.getBlockState(pos).is(Blocks.COBWEB))) QuestsMod.award(player, Quest.WEB_SPIDER);
        if (mob instanceof Ghast && direct instanceof LargeFireball
                && mob.getUUID().equals(QuestWorld.FIREBALL_GHASTS.remove(direct.getUUID()))) {
            QuestsMod.award(player, Quest.GHAST_RETURN);
        }
    }

    public static void furnaceInput(ServerPlayer player, AbstractFurnaceBlockEntity furnace, ItemStack before, ItemStack after) {
        if (!(furnace.getLevel() instanceof ServerLevel level) || !furnace.getBlockState().is(Blocks.FURNACE)
                || after.isEmpty() || ItemStack.isSameItemSameComponents(before, after) && after.getCount() <= before.getCount()) return;
        if ((after.is(Items.LAVA_BUCKET) && QuestsMod.extraActive(player, Quest.DEEP_COOK))
                || (after.is(Items.JUKEBOX) && QuestsMod.extraActive(player, Quest.JUKEBOX_FUEL))) {
            QuestWorld.FUEL_INPUTS.put(new QuestWorld.Site(level, furnace.getBlockPos()),
                new QuestWorld.FurnaceFuel(after.getItem(), player.getUUID()));
        } else QuestWorld.FUEL_INPUTS.remove(new QuestWorld.Site(level, furnace.getBlockPos()));
    }

    public static boolean trackFurnaces() {
        return QuestsMod.ROUNDS.playing() && (QuestsMod.selected(Quest.DEEP_COOK) || QuestsMod.selected(Quest.JUKEBOX_FUEL));
    }

    public static boolean trackCampfires() {
        return QuestsMod.ROUNDS.playing() && (QuestsMod.selected(Quest.CAMPFIRE_MENU) || QuestsMod.selected(Quest.ECO_KITCHEN));
    }

    public static String roundId() {
        return QuestsMod.ROUNDS.current().id();
    }

    public static void grewTree(ServerPlayer player) {
        QuestsMod.award(player, Quest.HIGH_GARDENER);
    }

    public static void milkInterrupted(ServerPlayer player) {
        if (QuestsMod.extraActive(player, Quest.MILK_SPRINT)) QuestsMod.session(player).activity.clearMilkSprint();
    }

    public static void globalMessage(ServerPlayer player, String message, String round) {
        if (round.equals(roundId()) && player.isAlive() && QuestsMod.canProgress(player)
                && player.level().getServer().getPlayerList().getPlayer(player.getUUID()) == player) {
            QuestsMod.session(player).activity.globalMessage(player, message);
        }
    }

    public static void furnaceTick(AbstractFurnaceBlockEntity furnace, ServerLevel level, BlockPos pos, ItemStack ingredient,
            Item fuelBefore, int fireBefore, int fireAfter, int progressBefore, int progressAfter, boolean madeOutput) {
        var site = new QuestWorld.Site(level, pos);
        if (!furnace.getBlockState().is(Blocks.FURNACE)) return;
        if (fireAfter > Math.max(0, fireBefore - 1)) {
            var pending = QuestWorld.FUEL_INPUTS.get(site);
            if (pending != null && pending.item() == fuelBefore) {
                QuestWorld.BURNING.put(site, pending);
                if (furnace.getItem(1).getItem() != fuelBefore) QuestWorld.FUEL_INPUTS.remove(site);
            } else QuestWorld.BURNING.remove(site);
        }
        var fuel = QuestWorld.BURNING.get(site);
        if (progressBefore == 0 && (progressAfter > 0 || madeOutput) && fuel != null) {
            QuestWorld.BATCHES.put(site, new QuestWorld.FurnaceBatch(fuel, ingredient.getItem()));
        }
        var batch = QuestWorld.BATCHES.get(site);
        if (batch == null) return;
        if (!batch.fuel().equals(fuel) || batch.ingredient() != ingredient.getItem() || (progressAfter == 0 && !madeOutput)) {
            QuestWorld.BATCHES.remove(site);
            return;
        }
        if (!madeOutput) return;
        QuestWorld.BATCHES.remove(site);
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(fuel.player());
        if (player == null || player.level() != level) return;
        ItemStack output = furnace.getItem(2);
        if (pos.getY() < 0 && fuel.item() == Items.LAVA_BUCKET && output.has(DataComponents.FOOD)) {
            QuestsMod.award(player, Quest.DEEP_COOK);
        }
        if (fuel.item() == Items.JUKEBOX && ingredient.is(Items.GOLDEN_LEGGINGS) && output.is(Items.GOLD_NUGGET)) {
            QuestsMod.award(player, Quest.JUKEBOX_FUEL);
        }
    }

    public static void campfireCooked(CampfireBlockEntity fire, Item ingredient, UUID owner) {
        if (!(fire.getLevel() instanceof ServerLevel level) || owner == null) return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
        if (player == null || player.level() != level || !QuestsMod.canProgress(player)) return;
        var activity = QuestsMod.session(player).activity;
        if (QuestsMod.pending(player, Quest.CAMPFIRE_MENU)) {
            Set<Item> cooked = activity.cooked.computeIfAbsent(new QuestWorld.Site(level, fire.getBlockPos()), ignored -> new HashSet<>());
            cooked.add(ingredient);
            activity.setProgress(player, Quest.CAMPFIRE_MENU, cooked.size());
        }
        activity.campfireMeat(player, ingredient);
    }

    private static boolean pumpkin(ServerPlayer player) {
        return player.getItemBySlot(EquipmentSlot.HEAD).is(Items.CARVED_PUMPKIN);
    }

    private static boolean isArrow(Entity entity) {
        return entity instanceof Arrow || entity instanceof SpectralArrow;
    }

    private static String customName(ItemStack item) {
        var name = item.get(DataComponents.CUSTOM_NAME);
        return name == null ? "" : name.getString();
    }

    private static String stamp(ServerPlayer player) {
        return QuestsMod.ROUNDS.current().id() + "/" + player.getUUID();
    }

    private static boolean ownedTrace(ItemStack stack, String key, ServerPlayer player) {
        return stamp(player).equals(trace(stack, key));
    }

    private static String trace(ItemStack stack, String key) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getStringOr(key, "");
    }

    private static void putTrace(ItemStack stack, String key, String value) {
        CompoundTag data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (value.isEmpty()) data.remove(key);
        else data.putString(key, value);
        if (data.isEmpty()) stack.remove(DataComponents.CUSTOM_DATA);
        else stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
    }
}
