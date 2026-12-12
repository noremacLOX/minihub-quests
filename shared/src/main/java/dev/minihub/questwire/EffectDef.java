package dev.minihub.questwire;

import java.util.List;
import java.util.regex.Pattern;

/** One custom aura effect. Pure data, validated on both sides; the server is authoritative. */
public record EffectDef(String id, String name, Kind kind, int frames, int fps, String particle, int rgb,
        Motion motion, Sound sound, int price, boolean sold, String author, int rev, String hash) {
    public static final int MAX_CUSTOM = 16;
    public static final int MAX_NAME = 24;
    public static final int MAX_PRICE = 100000;
    public static final String ID_PREFIX = "c_";
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N} .,!?'()+\\-]{1,24}");

    public enum Kind { TEXTURE, VANILLA }

    public enum Preset {
        FEET("У ног"), RING("Кольцо"), HALO("Нимб"), TRAIL("След"), BEHIND("Сзади"), SWARM("Рой");
        public final String label;
        Preset(String label) { this.label = label; }
    }

    public enum Sound {
        NONE("Без звука", ""), CHIME("Хрустальный звон", "block.amethyst_block.chime"),
        BELL("Колокольчик", "block.note_block.bell"), ORB("Искра опыта", "entity.experience_orb.pickup"),
        ENCHANT("Чары", "block.enchantment_table.use"), HARP("Арфа", "block.note_block.harp"),
        BUBBLE("Пузырьки", "block.bubble_column.upwards_ambient"), POP("Хлопок", "block.lava.pop"),
        WIND("Ветер", "entity.allay.ambient_without_item");
        public final String label;
        public final String event;
        Sound(String label, String event) { this.label = label; this.event = event; }
    }

    public record Motion(Preset preset, int count, int speed, int size, int height, int spread, boolean glow, boolean fade) {
        public static final Motion DEFAULT = new Motion(Preset.RING, 6, 100, 100, 0, 100, true, true);

        public Motion clamped() {
            return new Motion(preset == null ? Preset.RING : preset, Math.clamp(count, 1, 24), Math.clamp(speed, 10, 300),
                Math.clamp(size, 20, 300), Math.clamp(height, -50, 250), Math.clamp(spread, 0, 300), glow, fade);
        }

        public Motion with(Preset p) { return new Motion(p, count, speed, size, height, spread, glow, fade); }
    }

    /** Vanilla particles allowed for the quick effect (card 7); unknown or optioned types are filtered at use. */
    public static final List<String> VANILLA_WHITELIST = List.of("heart", "end_rod", "flame", "soul_fire_flame",
        "snowflake", "note", "cherry_leaves", "firefly", "happy_villager", "glow", "enchant", "crit", "composter",
        "cloud", "electric_spark", "wax_off", "witch", "portal", "totem_of_undying", "small_flame", "soul",
        "white_ash", "dust", "dolphin", "bubble", "sculk_soul", "spit", "poof", "angry_villager", "sneeze", "egg_crack");

    public static boolean customId(String id) { return id != null && id.startsWith(ID_PREFIX); }

    public static EffectDef blank(String id) {
        return new EffectDef(id, "Новый эффект", Kind.TEXTURE, 1, 6, "", -1, Motion.DEFAULT, Sound.NONE, 50, false, "", 1, "");
    }

    public EffectDef normalized() {
        return new EffectDef(id, name == null ? "" : name.trim(), kind == null ? Kind.TEXTURE : kind,
            Math.clamp(frames, 1, 4), Math.clamp(fps, 1, 12), particle == null ? "" : particle, rgb,
            (motion == null ? Motion.DEFAULT : motion).clamped(), sound == null ? Sound.NONE : sound,
            Math.clamp(price, 0, MAX_PRICE), sold, author == null ? "" : author, Math.max(rev, 1), hash == null ? "" : hash);
    }

    /** Returns a Russian error text, or null when the definition is acceptable. */
    public String problem() {
        if (id == null || !id.matches("c_[0-9a-f]{8}")) return "Неверный номер эффекта";
        if (name == null || !NAME.matcher(name.trim()).matches()) return "Название: 1-24 символа, буквы, цифры и . , ! ? ' ( ) + -";
        if (kind == Kind.VANILLA && !VANILLA_WHITELIST.contains(particle)) return "Эта частица недоступна";
        if (kind == Kind.TEXTURE && (hash == null || hash.length() != 16)) return "Нет рисунка";
        return null;
    }

    public EffectDef withHash(String newHash, int newFrames) {
        return new EffectDef(id, name, kind, newFrames, fps, particle, rgb, motion, sound, price, sold, author, rev, newHash);
    }

    public EffectDef withShop(int newPrice, boolean newSold) {
        return new EffectDef(id, name, kind, frames, fps, particle, rgb, motion, sound, newPrice, newSold, author, rev + 1, hash);
    }

    public EffectDef withId(String newId, String newAuthor) {
        return new EffectDef(newId, name, kind, frames, fps, particle, rgb, motion, sound, price, sold, newAuthor, rev, hash);
    }

    public EffectDef withRev(int newRev) {
        return new EffectDef(id, name, kind, frames, fps, particle, rgb, motion, sound, price, sold, author, newRev, hash);
    }
}
