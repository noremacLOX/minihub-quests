package dev.minihub.quests;

import dev.minihub.questwire.CosmeticStyle;
import dev.minihub.questwire.CosmeticStyle.NoteColor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

enum Cosmetic {
    SPARK("spark", "Золотые искры", Items.GLOWSTONE_DUST, ParticleTypes.WAX_OFF, 30,
        "У твоих ног рассыпаются золотые искры."),
    HEART("heart", "Сердечки", Items.POPPY, ParticleTypes.HEART, 50,
        "От твоих ног поднимаются розовые сердечки."),
    MUSIC("music", "Музыкальные ноты", Items.NOTE_BLOCK, ParticleTypes.NOTE, 60,
        "Вокруг твоих ног появляются разноцветные ноты."),
    SNOW("snow", "Снежинки", Items.SNOWBALL, ParticleTypes.SNOWFLAKE, 75,
        "У твоих ног кружатся мелкие снежинки."),
    FLAME("flame", "Огонь душ", Items.SOUL_TORCH, ParticleTypes.SOUL_FIRE_FLAME, 105,
        "У твоих ног вспыхивают бирюзовые языки пламени."),
    STARS("stars", "Сияние аметиста", Items.AMETHYST_SHARD, ParticleTypes.END_ROD, 150,
        "У твоих ног мерцают светлые звёздочки."),
    SAKURA("sakura", "Цветение сакуры", Items.PINK_PETALS, ParticleTypes.CHERRY_LEAVES, 120,
        "Розовые лепестки кружат вокруг плеч и осыпаются вниз.", new Orbit(4, .75, 1.55, .35)),
    FIREFLIES("fireflies", "Танец светлячков", Items.FIREFLY_BUSH, ParticleTypes.FIREFLY, 135,
        "Золотистые светлячки кружат вокруг тебя на разной высоте.", new Orbit(3, .9, 1.0, .55)),
    AURORA("aurora", "Северное сияние", Items.PRISMARINE_CRYSTALS, new DustParticleOptions(0x53F0CF, .85f), 175,
        "Бирюзовые и сиреневые огни плывут волной вокруг тебя.", new Orbit(5, .8, 1.25, .45)),
    PINK_SKULLS("pink_skulls", "Розовые черепки", Items.SKELETON_SKULL, ParticleTypes.RAID_OMEN, 110,
        "Розовые пиксельные черепки кружатся у ног.", new Orbit(3, .55, .3, .17)),
    CAMPFIRE_SMOKE("campfire_smoke", "Дымок сзади", Items.CAMPFIRE, ParticleTypes.CAMPFIRE_COSY_SMOKE, 60,
        "Позади тебя на уровне пояса поднимается дым костра.");

    private static final ParticleOptions AURORA_VIOLET = new DustParticleOptions(0xB883FC, .85f);
    private static final Rooms DEFAULT_ROOMS = new Rooms(new Room("minihub:hub"), new Room("bingo:lobby"));
    private static Rooms rooms = DEFAULT_ROOMS;

    final String id;
    final String name;
    final Item icon;
    final ParticleOptions particle;
    final int price;
    final String description;
    private final Orbit orbit;

    static Cosmetic byId(String id) {
        for (Cosmetic cosmetic : values()) if (cosmetic.id.equals(id)) return cosmetic;
        return null;
    }

    Cosmetic(String id, String name, Item icon, ParticleOptions particle, int price, String description) {
        this(id, name, icon, particle, price, description, null);
    }

    Cosmetic(String id, String name, Item icon, ParticleOptions particle, int price, String description, Orbit orbit) {
        this.id = id;
        this.name = name;
        this.icon = icon;
        this.particle = particle;
        this.price = price;
        this.description = description;
        this.orbit = orbit;
    }

    static void loadRooms() {
        rooms = DEFAULT_ROOMS;
        try {
            Rooms configured = QuestAccounts.readJson(FabricLoader.getInstance().getConfigDir()
                .resolve("minihub/modes.json"), Rooms.class);
            if (configured != null) {
                rooms = new Rooms(roomOrDefault(configured.hub(), DEFAULT_ROOMS.hub()),
                    roomOrDefault(configured.bingoRoom(), DEFAULT_ROOMS.bingoRoom()));
            }
        } catch (IOException | RuntimeException failure) {
            QuestsMod.LOG.warn("Could not read MiniHub cosmetic dimensions; using defaults", failure);
        }
    }

    static boolean visibleIn(ResourceKey<Level> dimension) {
        return isLobby(dimension) || QuestsMod.isBingoGameWorld(dimension);
    }

    /** Auras show around this player: lobby or Bingo game world, or a lobby player of the own engine. */
    static boolean visibleFor(ServerPlayer player) {
        return visibleIn(player.level().dimension()) || dev.minihub.quests.engine.Engine.inLobby(player);
    }

    static boolean isLobby(ResourceKey<Level> dimension) {
        String id = dimension.identifier().toString();
        return rooms.hub().dimension().equals(id) || rooms.bingoRoom().dimension().equals(id);
    }

    void show(ServerPlayer wearer, CosmeticStyle style) {
        int phase = this == MUSIC ? wearer.getRandom().nextInt(24) : 0;
        var notes = this == MUSIC ? notePalette(style) : List.<NoteColor>of();
        for (var packet : burst(wearer, true, phase, style, notes)) wearer.connection.send(packet);
        var nearby = burst(wearer, false, phase, style, notes);
        for (var viewer : wearer.level().players()) {
            if (viewer != wearer && viewer.distanceToSqr(wearer) <= 32 * 32) {
                for (var packet : nearby) viewer.connection.send(packet);
            }
        }
    }

    private List<ClientboundLevelParticlesPacket> burst(ServerPlayer wearer, boolean personal, int phase,
            CosmeticStyle style, List<NoteColor> colors) {
        if (this == CAMPFIRE_SMOKE) return smokeParticles(wearer, personal, style);
        if (orbit != null) return orbitParticles(wearer, personal, style);
        int count = this == MUSIC ? style.notesPerBurst() : particleCount(5, style);
        double radius = .36 * style.radius() / 100;
        double height = wearer.getY() + .14 + style.height() / 100.0;
        if (this != MUSIC) {
            return List.of(new ClientboundLevelParticlesPacket(particle, personal, personal,
                wearer.getX(), height, wearer.getZ(), (float) radius, .04f * style.spread() / 100,
                (float) radius, .014f * style.speed() / 100, count));
        }
        var notes = new ArrayList<ClientboundLevelParticlesPacket>(count);
        double turn = phase / 24.0 * style.speed() / 100;
        for (int i = 0; i < count; i++) {
            double angle = (i / (double) count + turn) * Math.TAU;
            float hue = colors.get(i % colors.size()).hue;
            notes.add(new ClientboundLevelParticlesPacket(particle, personal, personal,
                wearer.getX() + Math.cos(angle) * radius, height + Math.sin(angle) * style.spread() / 1600.0,
                wearer.getZ() + Math.sin(angle) * radius, hue, 0, 0, 1, 0));
        }
        return notes;
    }

    private List<ClientboundLevelParticlesPacket> smokeParticles(ServerPlayer wearer, boolean personal, CosmeticStyle style) {
        double yaw = Math.toRadians(wearer.getYRot());
        double backX = Math.sin(yaw);
        double backZ = -Math.cos(yaw);
        double height = wearer.getY() + wearer.getBbHeight() * .52 + style.height() / 100.0;
        int count = particleCount(2, style);
        var smoke = new ArrayList<ClientboundLevelParticlesPacket>(count);
        for (int i = 0; i < count; i++) {
            double side = (i - (count - 1) / 2.0) * .10 * style.radius() / 100;
            double rise = i % 2 == 0 ? 0 : .055 * style.spread() / 100;
            smoke.add(new ClientboundLevelParticlesPacket(particle, personal, personal,
                wearer.getX() + backX * .36 - backZ * side, height + rise,
                wearer.getZ() + backZ * .36 + backX * side, 0, .018f * style.speed() / 100, 0, 1, 0));
        }
        return smoke;
    }

    private static List<NoteColor> notePalette(CosmeticStyle style) {
        var colors = new ArrayList<NoteColor>();
        for (var color : NoteColor.values()) {
            if ((style.noteColors() & color.bit()) != 0) colors.add(color);
        }
        Collections.shuffle(colors);
        return colors;
    }

    private List<ClientboundLevelParticlesPacket> orbitParticles(ServerPlayer wearer, boolean personal,
            CosmeticStyle style) {
        long tick = wearer.level().getGameTime();
        double turn = ((tick + wearer.getId()) * (double) style.speed() / 8800) % 1;
        double heightScale = Math.min(1.0, wearer.getEyeHeight() / 1.62);
        double radius = orbit.radius() * style.radius() / 100;
        int count = particleCount(orbit.points(), style);
        var packets = new ArrayList<ClientboundLevelParticlesPacket>(count);
        for (int index = 0; index < count; index++) {
            double angle = (turn + (double) index / count) * Math.TAU;
            double height = orbit.height() + Math.sin(angle * 2) * orbit.wave() * style.spread() / 100;
            ParticleOptions option = this == AURORA && index % 2 != 0 ? AURORA_VIOLET : particle;
            packets.add(new ClientboundLevelParticlesPacket(option, personal, personal,
                wearer.getX() + Math.cos(angle) * radius, wearer.getY() + height * heightScale + style.height() / 100.0,
                wearer.getZ() + Math.sin(angle) * radius, 0, 0, 0, 0, 1));
        }
        return packets;
    }

    private static int particleCount(int base, CosmeticStyle style) {
        return Math.max(1, Math.round(base * style.intensity() / 100f));
    }

    private static Room roomOrDefault(Room room, Room fallback) {
        return room == null || room.dimension() == null || room.dimension().isBlank() ? fallback : room;
    }

    private record Orbit(int points, double radius, double height, double wave) {}
    private record Room(String dimension) {}
    private record Rooms(Room hub, Room bingoRoom) {}
}
