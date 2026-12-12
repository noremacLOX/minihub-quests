package dev.minihub.quests;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.monster.Strider;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

final class QuestTracker {
    private static final double MAX_TICK_MOVEMENT = 6.0;
    private static final double EPSILON = 1e-5;
    private static final int NIGHT_START = 12000;
    private static final int DAY_LENGTH = 24000;
    private static final double BED_RADIUS_SQUARED = 64;
    private static final List<Vec3> BANK_DIRECTIONS = List.of(
        new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 0, -1),
        new Vec3(1, 0, 1).normalize(), new Vec3(1, 0, -1).normalize(),
        new Vec3(-1, 0, 1).normalize(), new Vec3(-1, 0, -1).normalize());

    private Trip trip;
    private Bounce bounce;
    private Bed bed;
    private boolean checkNewTie;
    private final List<Tie> ties = new ArrayList<>();

    void tick(ServerPlayer player) {
        if (!QuestsMod.canProgress(player)) {
            clearTrip();
            return;
        }
        if (checkNewTie) {
            checkNewTie = false;
            if (bed != null && bed.level == player.level()
                    && bed.night == Math.floorDiv(player.level().getOverworldClockTime(), DAY_LENGTH)
                    && ties.stream().anyMatch(tie -> tie.night == bed.night && nearby(bed, tie))) {
                QuestsMod.award(player, Quest.HORSE);
            }
        }
        if (bounce != null) {
            if (player.level() != bounce.level || player.level().getGameTime() > bounce.expires) {
                bounce = null;
            } else if (player.getY() >= bounce.y + 0.25 && !player.onGround() && !player.isInWater()) {
                QuestsMod.award(player, Quest.SLIME);
                bounce = null;
            }
        }
        Entity vehicle = player.getVehicle();
        if (!(vehicle instanceof Pig || vehicle instanceof Strider || vehicle instanceof AbstractBoat
                || vehicle instanceof AbstractMinecart)) {
            trip = null;
            return;
        }
        if (trip == null || trip.vehicle != vehicle || trip.level != player.level()
                || vehicle.position().distanceToSqr(trip.last) > MAX_TICK_MOVEMENT * MAX_TICK_MOVEMENT) {
            mount(player, vehicle);
        }
        Trip current = trip;
        Vec3 end = vehicle.position();
        double horizontal = end.subtract(current.last).horizontalDistance();

        if (vehicle instanceof Pig) {
            if (QuestsMod.pending(player, Quest.PIG)) {
                current.pigDistance += horizontal;
                checkDistance(player, Quest.PIG, current.pigDistance);
            }
        } else if (vehicle instanceof Strider strider) {
            if (QuestsMod.pending(player, Quest.STRIDER)) {
                if (strider.isInLava() || fluidNear(current.level, end, FluidTags.LAVA)) {
                    current.lavaDistance += horizontal;
                }
                checkDistance(player, Quest.STRIDER, current.lavaDistance);
            }
        } else if (vehicle instanceof AbstractBoat boat && boat.getControllingPassenger() == player) {
            if (QuestsMod.pending(player, Quest.ICE)) {
                current.iceDistance += iceDistance(current.level, current.last, end, horizontal);
                checkDistance(player, Quest.ICE, current.iceDistance);
            }
            if (QuestsMod.pending(player, Quest.RIVER)) crossRiver(player, current, boat, end);
        } else if (vehicle instanceof AbstractMinecart && QuestsMod.pending(player, Quest.RAIL)) {
            checkRail(player, current, end);
        }

        current.last = end;
    }

    void mount(ServerPlayer player, Entity vehicle) {
        trip = QuestsMod.canProgress(player) ? new Trip(player.level(), vehicle) : null;
        bounce = null;
    }

    void clearTrip() {
        trip = null;
        bounce = null;
    }

    void clearRound() {
        clearTrip();
        bed = null;
        ties.clear();
        checkNewTie = false;
    }

    void slimeLanding(ServerPlayer player) {
        bounce = new Bounce(player.level(), player.getY(), player.level().getGameTime() + 12);
    }

    void tiedHorse(ServerPlayer player, Horse horse, LeashFenceKnotEntity knot) {
        long clock = player.level().getOverworldClockTime();
        long night = Math.floorDiv(clock, DAY_LENGTH);
        ties.removeIf(tie -> tie.night != night || tie.horse.get() == null || tie.horse.get() == horse);
        Tie tie = new Tie(new WeakReference<>(horse), new WeakReference<>(knot), night);
        ties.add(tie);
        checkNewTie = true;
    }

    void slept(ServerPlayer player, BlockPos pos) {
        long clock = player.level().getOverworldClockTime();
        if (Math.floorMod(clock, DAY_LENGTH) < NIGHT_START) return;
        bed = new Bed(player.level(), pos.immutable(), Math.floorDiv(clock, DAY_LENGTH));
        if (ties.stream().anyMatch(tie -> tie.night == bed.night && nearby(bed, tie))) {
            QuestsMod.award(player, Quest.HORSE);
        }
    }

    private static boolean nearby(Bed bed, Tie tie) {
        Horse horse = tie.horse.get();
        LeashFenceKnotEntity knot = tie.knot.get();
        if (horse == null || knot == null || horse.level() != bed.level || !horse.isAlive()
                || !knot.isAlive() || horse.getLeashHolder() != knot) return false;
        Vec3 bedCenter = Vec3.atCenterOf(bed.pos);
        return bedCenter.distanceToSqr(horse.position()) <= BED_RADIUS_SQUARED
            && bedCenter.distanceToSqr(knot.position()) <= BED_RADIUS_SQUARED;
    }

    int progress(Quest quest) {
        if (trip != null && quest.distance > 0) {
            double distance = switch (quest.id) {
                case "pig_ride" -> trip.pigDistance;
                case "ice_boat" -> trip.iceDistance;
                case "strider_lava" -> trip.lavaDistance;
                default -> 0;
            };
            return Math.clamp((int) Math.floor(distance + EPSILON), 0, quest.distance);
        }
        return 0;
    }

    String status(Quest quest) {
        int progress = progress(quest);
        return progress > 0 ? progress + " / " + quest.distance + " блоков" : "В процессе";
    }

    private static void checkDistance(ServerPlayer player, Quest quest, double distance) {
        if (distance >= quest.distance - EPSILON) QuestsMod.award(player, quest);
    }

    private static double iceDistance(ServerLevel level, Vec3 start, Vec3 end, double horizontal) {
        if (horizontal <= EPSILON || Math.abs(start.y - end.y) > 0.5) return 0;
        int steps = (int) Math.ceil(horizontal / 0.35);
        int onIce = 0;
        for (int step = 0; step < steps; step++) {
            Vec3 sample = start.lerp(end, (step + 0.5) / steps);
            BlockPos below = BlockPos.containing(sample.x, sample.y - 0.08, sample.z);
            if (level.hasChunkAt(below) && level.getBlockState(below).is(BlockTags.ICE)) onIce++;
        }
        return horizontal * onIce / steps;
    }

    private static void checkRail(ServerPlayer player, Trip trip, Vec3 end) {
        var biome = trip.level.getBiome(BlockPos.containing(end)).unwrapKey();
        if (biome.isEmpty()) return;
        if (trip.railBiome != null && !trip.railBiome.equals(biome.get())
                && end.distanceToSqr(trip.last) > EPSILON * EPSILON) {
            QuestsMod.award(player, Quest.RAIL);
        }
        trip.railBiome = biome.get();
    }

    private static boolean fluidNear(ServerLevel level, Vec3 point,
            net.minecraft.tags.TagKey<net.minecraft.world.level.material.Fluid> tag) {
        return fluidAt(level, BlockPos.containing(point.x, point.y + 0.1, point.z)).is(tag)
            || fluidAt(level, BlockPos.containing(point.x, point.y - 0.45, point.z)).is(tag);
    }

    private static FluidState fluidAt(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState();
        return level.getFluidState(pos);
    }

    private static void crossRiver(ServerPlayer player, Trip trip, AbstractBoat boat, Vec3 end) {
        Villager passenger = null;
        for (Entity rider : boat.getPassengers()) {
            if (rider instanceof Villager villager) passenger = villager;
        }
        if (passenger != trip.villager) {
            trip.villager = passenger;
            trip.bank = null;
            trip.sawRiver = false;
        }
        if (passenger == null || !passenger.isAlive()) return;
        if (!fluidNear(trip.level, end, FluidTags.WATER)) {
            trip.bank = null;
            trip.sawRiver = false;
            return;
        }
        if (trip.level.getBiome(BlockPos.containing(end)).is(BiomeTags.IS_RIVER)) trip.sawRiver = true;
        Vec3 towardShore = shoreDirection(trip.level, end);
        if (towardShore == null) return;
        if (trip.bank == null) {
            trip.bank = new Bank(end, towardShore);
            return;
        }
        Vec3 crossing = end.subtract(trip.bank.pos);
        double perpendicular = -crossing.dot(trip.bank.outward);
        if (trip.sawRiver && perpendicular >= 1.0 && towardShore.dot(trip.bank.outward) < -0.25
                && crossing.dot(towardShore) >= 1.0) {
            QuestsMod.award(player, Quest.RIVER);
        } else if (towardShore.dot(trip.bank.outward) > 0.5 && crossing.horizontalDistanceSqr() > 16) {
            trip.bank = new Bank(end, towardShore);
            trip.sawRiver = trip.level.getBiome(BlockPos.containing(end)).is(BiomeTags.IS_RIVER);
        }
    }

    private static Vec3 shoreDirection(ServerLevel level, Vec3 point) {
        Vec3 sum = Vec3.ZERO;
        for (Vec3 direction : BANK_DIRECTIONS) {
            Vec3 sample = point.add(direction.scale(1.7));
            BlockPos pos = BlockPos.containing(sample.x, point.y - 0.35, sample.z);
            if (level.hasChunkAt(pos) && level.getFluidState(pos).isEmpty()
                    && (level.getBlockState(pos).isSolidRender() || level.getBlockState(pos.above()).isSolidRender())) {
                sum = sum.add(direction);
            }
        }
        return sum.horizontalDistanceSqr() >= 0.35 ? sum.normalize() : null;
    }

    private static final class Trip {
        final ServerLevel level;
        final Entity vehicle;
        Vec3 last;
        double pigDistance;
        double iceDistance;
        double lavaDistance;
        ResourceKey<Biome> railBiome;
        Villager villager;
        Bank bank;
        boolean sawRiver;

        Trip(ServerLevel level, Entity vehicle) {
            this.level = level;
            this.vehicle = vehicle;
            this.last = vehicle.position();
            if (vehicle instanceof AbstractMinecart) {
                this.railBiome = level.getBiome(BlockPos.containing(last)).unwrapKey().orElse(null);
            }
        }
    }

    private record Bank(Vec3 pos, Vec3 outward) {}
    private record Bounce(ServerLevel level, double y, long expires) {}
    private record Bed(ServerLevel level, BlockPos pos, long night) {}
    private record Tie(WeakReference<Horse> horse, WeakReference<LeashFenceKnotEntity> knot, long night) {}
}
