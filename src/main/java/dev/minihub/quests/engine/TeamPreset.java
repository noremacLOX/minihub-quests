package dev.minihub.quests.engine;

import java.util.Locale;
import net.minecraft.world.scores.TeamColor;

/** The eight teams of the own engine. They live as vanilla scoreboard teams "mhb_&lt;key&gt;" so name colours work without the HUD. */
public enum TeamPreset {
    RED("red", "Красные", "Красная", 0xE5484D, TeamColor.RED),
    BLUE("blue", "Синие", "Синяя", 0x3E7BFA, TeamColor.BLUE),
    GREEN("green", "Зелёные", "Зелёная", 0x3DBE5B, TeamColor.GREEN),
    YELLOW("yellow", "Жёлтые", "Жёлтая", 0xF2C94C, TeamColor.YELLOW),
    AQUA("aqua", "Голубые", "Голубая", 0x3CC8D8, TeamColor.AQUA),
    PINK("pink", "Розовые", "Розовая", 0xF06CB4, TeamColor.LIGHT_PURPLE),
    ORANGE("orange", "Оранжевые", "Оранжевая", 0xF28C38, TeamColor.GOLD),
    GRAY("gray", "Серые", "Серая", 0x9AA0A6, TeamColor.GRAY);

    public final String key;
    /** Plural, for chat and the HUD ("Красные закрыли ..."). */
    public final String title;
    /** Singular feminine, for the results archive ("Красная победила"). */
    public final String itogi;
    public final int rgb;
    final TeamColor color;

    TeamPreset(String key, String title, String itogi, int rgb, TeamColor color) {
        this.key = key;
        this.title = title;
        this.itogi = itogi;
        this.rgb = rgb;
        this.color = color;
    }

    String scoreboardName() { return "mhb_" + key; }

    public static TeamPreset byKey(String key) {
        if (key == null) return null;
        String wanted = key.toLowerCase(Locale.ROOT).replace("mhb_", "").replace("bingo_", "");
        for (TeamPreset preset : values()) {
            if (preset.key.equals(wanted) || preset.title.equalsIgnoreCase(key)) return preset;
        }
        return null;
    }
}
