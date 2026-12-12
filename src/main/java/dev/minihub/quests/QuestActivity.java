package dev.minihub.quests;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

final class QuestActivity {
    private static final double MAX_TICK_DISTANCE = 8;
    private static final List<EquipmentSlot> ARMOR = List.of(
        EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD);
    private static final List<Item> LEATHER = List.of(
        Items.LEATHER_BOOTS, Items.LEATHER_LEGGINGS, Items.LEATHER_CHESTPLATE, Items.LEATHER_HELMET);
    private static final List<Direction> SIDES = List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST);
    private static final List<Item> GOURMET_ITEMS = List.of(Items.STICK, Items.BONE, Items.TORCH, Items.LEVER);
    private static final List<Item> LIGHTNING_RODS = Items.LIGHTNING_ROD.asList();
    private static final Set<Item> CAMPFIRE_MEAT = Set.of(Items.BEEF, Items.PORKCHOP, Items.MUTTON, Items.CHICKEN, Items.RABBIT);
    private static final int MILK_LIMIT = 17 * 20;

    private final Map<Quest, Double> progress = new HashMap<>();
    final Set<UUID> fedPigs = new HashSet<>();
    final Set<Item> eatenToday = new HashSet<>();
    final Map<QuestWorld.Site, Set<Item>> cooked = new HashMap<>();
    final Map<QuestWorld.Site, Set<Item>> records = new HashMap<>();
    private final Map<UUID, Integer> golemSnow = new HashMap<>();
    private final Set<Item> roastedMeat = new HashSet<>();
    private int numeric42;
    private int written42;
    private int milkBuckets;
    private long milkStartTick;
    long foodDay = Long.MIN_VALUE;
    QuestWorld.Site deathPlace;
    QuestWorld.Site memorialFlower;
    QuestWorld.Site memorialSign;

    private ServerLevel lastLevel;
    private Vec3 lastPosition;
    private double dropTop = Double.NaN;
    private boolean solidLast;
    private AbstractBoat rainBoat;
    private Vec3 rainPosition;
    private AbstractMinecart chickenCart;
    private UUID chicken;
    private Vec3 cartPosition;
    private AbstractBoat sheepBoat;
    private Sheep sheepRider;
    private Vec3 sheepBoatPosition;

    int progress(Quest quest) {
        return Math.min(quest.distance, (int) Math.floor(progress.getOrDefault(quest, 0.0) + 1e-5));
    }

    void setProgress(ServerPlayer player, Quest quest, double count) {
        if (!QuestsMod.extraActive(player, quest)) return;
        progress.put(quest, Math.clamp(count, 0, quest.distance));
        if (count >= quest.distance - 1e-5 && quest.distance > 0) QuestsMod.award(player, quest);
    }

    void addProgress(ServerPlayer player, Quest quest, double amount) {
        if (amount > 0) setProgress(player, quest, progress.getOrDefault(quest, 0.0) + amount);
    }

    void campfireMeat(ServerPlayer player, Item item) {
        if (CAMPFIRE_MEAT.contains(item) && QuestsMod.pending(player, Quest.ECO_KITCHEN)) {
            roastedMeat.add(item);
            setProgress(player, Quest.ECO_KITCHEN, roastedMeat.size());
        }
    }

    void globalMessage(ServerPlayer player, String message) {
        if ("67".equals(message)) {
            addProgress(player, Quest.GLOBAL_67, 1);
            return;
        }
        if (!QuestsMod.pending(player, Quest.GLOBAL_42)) return;
        if ("42".equals(message)) numeric42 = Math.min(21, numeric42 + 1);
        else if ("сорок два".equalsIgnoreCase(message)) written42 = Math.min(21, written42 + 1);
        else return;
        setProgress(player, Quest.GLOBAL_42, numeric42 + written42);
    }

    void milkSprint(ServerPlayer player, ItemStack consumed) {
        if (!consumed.is(Items.MILK_BUCKET)) {
            clearMilkSprint();
            return;
        }
        long now = player.level().getServer().getTickCount();
        if (milkBuckets == 0 || now - milkStartTick > MILK_LIMIT) {
            milkBuckets = 0;
            milkStartTick = now - consumed.getUseDuration(player);
        }
        setProgress(player, Quest.MILK_SPRINT, ++milkBuckets);
    }

    void clearMilkSprint() {
        milkBuckets = 0;
        progress.remove(Quest.MILK_SPRINT);
    }

    void collectGolemSnow(ServerPlayer player, UUID golem, int count) {
        golemSnow.merge(golem, count, Integer::sum);
        refreshSnowProgress(player);
    }

    void refreshSnowProgress(ServerPlayer player) {
        golemSnow.keySet().removeIf(id -> !QuestWorld.GOLEMS.containsKey(id));
        setProgress(player, Quest.GOLEM_SNOW, golemSnow.values().stream().mapToInt(Integer::intValue).max().orElse(0));
    }

    void clearMovement() {
        lastLevel = null;
        lastPosition = null;
        dropTop = Double.NaN;
        solidLast = false;
        rainBoat = null;
        rainPosition = null;
        chickenCart = null;
        chicken = null;
        cartPosition = null;
        sheepBoat = null;
        sheepRider = null;
        sheepBoatPosition = null;
    }

    void tick(ServerPlayer player, int tick) {
        if (!QuestsMod.canProgress(player) || !player.isAlive()) {
            clearMovement();
            clearMilkSprint();
            return;
        }
        if (milkBuckets > 0 && tick - milkStartTick > MILK_LIMIT) clearMilkSprint();

        ServerLevel level = player.level();
        Vec3 position = player.position();
        if (lastLevel != level || lastPosition == null
                || lastPosition.distanceToSqr(position) > MAX_TICK_DISTANCE * MAX_TICK_DISTANCE) {
            clearMovement();
            lastLevel = level;
            lastPosition = position;
            solidLast = player.onGround() || player.isInWater();
        }
        double step = lastPosition.subtract(position).horizontalDistance();
        boolean walking = player.getVehicle() == null && player.onGround() && !player.isSwimming();
        if (walking && QuestsMod.pending(player, Quest.DYED_WALK) && distinctLeather(player)) {
            addProgress(player, Quest.DYED_WALK, step);
        }
        if (walking && QuestsMod.pending(player, Quest.POWDER_WALK)
                && player.getItemBySlot(EquipmentSlot.FEET).is(Items.LEATHER_BOOTS)
                && (level.getBlockState(player.blockPosition().below()).is(Blocks.POWDER_SNOW)
                    || player.mainSupportingBlockPos.filter(pos -> level.getBlockState(pos).is(Blocks.POWDER_SNOW)).isPresent())) {
            addProgress(player, Quest.POWDER_WALK, step);
        }
        if (position.y >= 200 && player.isInWater() && !player.isPassenger()
                && (player.isUnderWater() || player.isSwimming()) && QuestsMod.pending(player, Quest.HIGH_SWIM)) {
            QuestsMod.award(player, Quest.HIGH_SWIM);
        }
        if (QuestsMod.pending(player, Quest.CAVE_DROP)) checkFall(player, position);
        if (QuestsMod.pending(player, Quest.RAIN_BOAT)) checkRainBoat(player);
        if (QuestsMod.pending(player, Quest.CHICKEN_CART)) checkChickenCart(player);
        if (QuestsMod.pending(player, Quest.BLACK_SHEEP_BOAT)) checkSheepBoat(player);

        if (tick % 20 == 0) {
            var inventory = player.getInventory();
            if (QuestsMod.pending(player, Quest.GOURMET)) {
                long count = GOURMET_ITEMS.stream().filter(item -> inventory.countItem(item) > 0).count();
                if (LIGHTNING_RODS.stream().anyMatch(item -> inventory.countItem(item) > 0)) count++;
                setProgress(player, Quest.GOURMET, count);
            }
            if (QuestsMod.pending(player, Quest.CHICKEN_STACK)) {
                setProgress(player, Quest.CHICKEN_STACK, inventory.countItem(Items.CHICKEN));
            }
            if (QuestsMod.pending(player, Quest.POTATO_STACK)) {
                setProgress(player, Quest.POTATO_STACK, inventory.countItem(Items.POTATO));
            }
            if (QuestsMod.pending(player, Quest.PINK_PIGS)) {
                int pigs = dyedLeather(player, DyeColor.PINK) ? level.getEntitiesOfClass(Pig.class,
                    player.getBoundingBox().inflate(7), pig -> pig.isAlive() && pig.distanceToSqr(player) <= 49).size() : 0;
                setProgress(player, Quest.PINK_PIGS, pigs);
            }
            if (QuestsMod.pending(player, Quest.SHEEP_PEN)) setProgress(player, Quest.SHEEP_PEN, penColors(player));
            if (QuestsMod.pending(player, Quest.DAILY_FOOD) && foodDay != day(level)) {
                foodDay = day(level);
                eatenToday.clear();
                setProgress(player, Quest.DAILY_FOOD, 0);
            }
        }
        lastPosition = position;
    }

    private void checkRainBoat(ServerPlayer player) {
        if (!(player.getVehicle() instanceof AbstractBoat boat) || boat.getControllingPassenger() != player) {
            rainBoat = null;
            rainPosition = null;
            return;
        }
        Vec3 current = boat.position();
        if (rainBoat == boat && rainPosition != null && current.distanceToSqr(rainPosition) <= MAX_TICK_DISTANCE * MAX_TICK_DISTANCE
                && player.level().isRainingAt(boat.blockPosition().above()) && inWater(player.level(), current)
                && inWater(player.level(), rainPosition)) {
            addProgress(player, Quest.RAIN_BOAT, current.subtract(rainPosition).horizontalDistance());
        }
        rainBoat = boat;
        rainPosition = current;
    }

    private void checkChickenCart(ServerPlayer player) {
        if (chickenCart != null && (!chickenCart.isAlive() || chickenCart.level() != player.level()
                || chickenCart.distanceToSqr(player) > 32 * 32)) chickenCart = null;

        if (chickenCart == null) {
            for (AbstractMinecart cart : player.level().getEntitiesOfClass(AbstractMinecart.class,
                    player.getBoundingBox().inflate(12), candidate -> passenger(candidate) != null)) {
                if (QuestWorld.claimCart(player, cart)) {
                    chickenCart = cart;
                    break;
                }
            }
        }

        Chicken rider = chickenCart == null ? null : passenger(chickenCart);
        if (rider == null) {
            chickenCart = null;
            chicken = null;
            cartPosition = null;
            setProgress(player, Quest.CHICKEN_CART, 0);
            return;
        }
        Vec3 current = chickenCart.position();
        if (!rider.getUUID().equals(chicken) || cartPosition == null
                || current.distanceToSqr(cartPosition) > MAX_TICK_DISTANCE * MAX_TICK_DISTANCE) {
            setProgress(player, Quest.CHICKEN_CART, 0);
        } else {
            addProgress(player, Quest.CHICKEN_CART, current.distanceTo(cartPosition));
        }
        chicken = rider.getUUID();
        cartPosition = current;
    }

    private void checkSheepBoat(ServerPlayer player) {
        if (player.getVehicle() instanceof AbstractBoat boat && boat.getControllingPassenger() == player) {
            for (Entity passenger : boat.getPassengers()) {
                if (!(passenger instanceof Sheep sheep) || !sheep.isAlive() || sheep.getColor() != DyeColor.BLACK) continue;
                Vec3 current = boat.position();
                if (boat == sheepBoat && sheep == sheepRider && sheepBoatPosition != null
                        && current.distanceToSqr(sheepBoatPosition) <= MAX_TICK_DISTANCE * MAX_TICK_DISTANCE) {
                    addProgress(player, Quest.BLACK_SHEEP_BOAT, current.subtract(sheepBoatPosition).horizontalDistance());
                } else {
                    setProgress(player, Quest.BLACK_SHEEP_BOAT, 0);
                }
                sheepBoat = boat;
                sheepRider = sheep;
                sheepBoatPosition = current;
                return;
            }
        }
        sheepBoat = null;
        sheepRider = null;
        sheepBoatPosition = null;
        setProgress(player, Quest.BLACK_SHEEP_BOAT, 0);
    }

    private static Chicken passenger(AbstractMinecart cart) {
        for (Entity rider : cart.getPassengers()) {
            if (rider instanceof Chicken chicken && chicken.isAlive()) return chicken;
        }
        return null;
    }

    private void checkFall(ServerPlayer player, Vec3 position) {
        boolean solid = player.onGround() || player.isInWater();
        if (player.getVehicle() != null || player.isFallFlying() || player.onClimbable()) {
            dropTop = Double.NaN;
        } else if (solid) {
            if (!solidLast && !Double.isNaN(dropTop) && dropTop - position.y >= 15 - 1e-5) {
                var level = player.level();
                var pos = player.blockPosition();
                int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
                if (!level.canSeeSky(pos.above()) && surface - position.y >= 5) QuestsMod.award(player, Quest.CAVE_DROP);
            }
            dropTop = Double.NaN;
        } else if (solidLast || Double.isNaN(dropTop) || position.y > dropTop) {
            dropTop = Math.max(position.y, lastPosition.y);
        }
        solidLast = solid;
    }

    void eat(ServerPlayer player, Item food) {
        if (!QuestsMod.extraActive(player, Quest.DAILY_FOOD)) return;
        long current = day(player.level());
        if (foodDay != current) {
            foodDay = current;
            eatenToday.clear();
        }
        eatenToday.add(food);
        setProgress(player, Quest.DAILY_FOOD, eatenToday.size());
    }

    void memorial(ServerPlayer player, QuestWorld.Site site, boolean flower) {
        if (deathPlace == null || deathPlace.level() != site.level()
                || site.pos().distSqr(deathPlace.pos()) > 8 * 8) return;
        if (flower) memorialFlower = site;
        else memorialSign = site;
        if (memorialFlower != null && memorialSign != null
                && memorialFlower.pos().distSqr(memorialSign.pos()) <= 5 * 5
                && QuestWorld.flowerAt(site.level().getBlockState(memorialFlower.pos()))
                && site.level().getBlockState(memorialSign.pos()).is(BlockTags.ALL_SIGNS)) {
            QuestsMod.award(player, Quest.DEATH_SIGN);
        }
    }

    static boolean dyedLeather(ServerPlayer player, DyeColor dye) {
        int expected = dye.getTextureDiffuseColor() & 0xFFFFFF;
        for (int i = 0; i < ARMOR.size(); i++) {
            ItemStack stack = player.getItemBySlot(ARMOR.get(i));
            var color = stack.get(DataComponents.DYED_COLOR);
            if (!stack.is(LEATHER.get(i)) || color == null || (color.rgb() & 0xFFFFFF) != expected) return false;
        }
        return true;
    }

    static boolean distinctLeather(ServerPlayer player) {
        var colors = new HashSet<Integer>();
        for (int i = 0; i < ARMOR.size(); i++) {
            ItemStack stack = player.getItemBySlot(ARMOR.get(i));
            var color = stack.get(DataComponents.DYED_COLOR);
            if (!stack.is(LEATHER.get(i)) || color == null || !colors.add(color.rgb() & 0xFFFFFF)) return false;
        }
        return true;
    }

    static boolean inWater(ServerLevel level, Vec3 point) {
        return level.getFluidState(BlockPos.containing(point.x, point.y, point.z)).is(FluidTags.WATER)
            || level.getFluidState(BlockPos.containing(point.x, point.y - 0.42, point.z)).is(FluidTags.WATER);
    }

    static long day(ServerLevel level) {
        return Math.floorDiv(level.getOverworldClockTime(), 24000);
    }

    private static int penColors(ServerPlayer player) {
        ServerLevel level = player.level();
        var sheep = level.getEntitiesOfClass(Sheep.class, player.getBoundingBox().inflate(24), Sheep::isAlive);
        if (sheep.stream().map(Sheep::getColor).distinct().count() < 5) return 0;
        Set<BlockPos> visited = new HashSet<>();
        int best = 0;
        for (Sheep animal : sheep) {
            BlockPos origin = animal.blockPosition();
            if (visited.contains(origin)) continue;
            Set<BlockPos> cells = new HashSet<>();
            ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
            frontier.add(origin);
            cells.add(origin);
            boolean enclosed = true;
            boolean fence = false;
            while (!frontier.isEmpty() && enclosed) {
                BlockPos current = frontier.removeFirst();
                for (Direction direction : SIDES) {
                    BlockPos next = current.relative(direction);
                    if (cells.contains(next)) continue;
                    if (!level.hasChunkAt(next) || next.distSqr(origin) > 40 * 40 || cells.size() >= 1600) {
                        enclosed = false;
                        break;
                    }
                    var state = level.getBlockState(next);
                    if (state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)
                            || (state.getBlock() instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN))) {
                        fence = true;
                    } else if (state.getCollisionShape(level, next).isEmpty() && cells.add(next)) {
                        frontier.addLast(next);
                    }
                }
            }
            visited.addAll(cells);
            if (!enclosed || !fence) continue;
            int colors = (int) sheep.stream().filter(member -> cells.contains(member.blockPosition()))
                .map(Sheep::getColor).distinct().count();
            best = Math.max(best, colors);
            if (best >= 5) return best;
        }
        return best;
    }
}
