package dev.minihub.questshud;

enum MenuTheme {
    /** Night and gold (the redesign prototype): dark violet panels, gold accents, black 2 px outlines. Drawn procedurally, no frame texture. */
    NIGHT("Ночь и золото", "Ночь", 0x1E1B40, 0x2A2758, 0x12102A, 0x45408A, 0xFFC93C, 0x2A2758,
        0xF4F1FF, 0xA9A4D6, 0xFFC93C, 0xFFC93C, 0xFF5D73, 0x201500),
    LIGHT("Светлая", "Светлая", 0xF1E2C2, 0xF6E7C9, 0x49382C, 0xB4A17C, 0x526737, 0xE3E4BB,
        0x31261B, 0x66523B, 0x455C2B, 0xFFF1D4, 0x8B442E),
    DARK("Тёмная", "Тёмная", 0x292B31, 0x363940, 0x22242A, 0x606571, 0x4C644C, 0x3D4A43,
        0xF1F2F5, 0xBBBFCA, 0xBFDEA7, 0xF9FCFF, 0xFFAE9E),
    GRAY("Серая", "Серая", 0xDDE2E7, 0xE7EBEF, 0x505A65, 0x8896A3, 0x434F62, 0xC8D6E3,
        0x202A35, 0x4B5968, 0x354F66, 0xF8FCFF, 0x932D42),
    INDIGO("Сине-фиолетовая", "Индиго", 0x292D49, 0x363C5E, 0x202440, 0x6A739B, 0x514A8A, 0x434774,
        0xF3F1FF, 0xC0C8E8, 0xBFCCFF, 0xF7F7FF, 0xFFAECA),
    VIOLET("Фиолетовая", "Лиловая", 0x35283F, 0x43334F, 0x292031, 0x775F87, 0x68487E, 0x523B62,
        0xFCF1FF, 0xD6BFDF, 0xE9B9FB, 0xFFF2FF, 0xFFB1BC);

    enum Tone {
        PAPER(225), CARD(223), HEADER(61), LINE(169), ACTION(89), SELECTED(219),
        TEXT(255), MUTED(255), EMPHASIS(255), TITLE(255), WARNING(255),
        /** Text on an ACTION fill: the old light title colour everywhere, dark ink on the gold of NIGHT. */
        ON_ACTION(255);

        final int reference;

        Tone(int reference) { this.reference = reference; }
    }

    final String label;
    final String swatch;
    private final int[] palette;

    MenuTheme(String label, String swatch, int... palette) {
        this.label = label;
        this.swatch = swatch;
        this.palette = palette;
    }

    /** True for the procedurally drawn night and gold theme. */
    boolean night() { return this == NIGHT; }

    /** Row of this theme in operator-frame-themes.png (0..3), or -1 when it has no strip (LIGHT uses operator-frame.png, NIGHT is drawn). */
    int frameRow() {
        return switch (this) {
            case DARK -> 0;
            case GRAY -> 1;
            case INDIGO -> 2;
            case VIOLET -> 3;
            default -> -1;
        };
    }

    int shade(int original, Tone tone) {
        if (this == LIGHT) return original;
        // night: the exact prototype palette, no luminance shift (the shift made it read bright blue in game)
        if (this == NIGHT) return (original & 0xFF000000) | palette[tone.ordinal()];
        if (tone == Tone.ON_ACTION) tone = Tone.TITLE;
        int rgb = palette[tone.ordinal()];
        int delta = tone.reference == 255 ? 0 : Math.clamp((luminance(original) - tone.reference) / 2, -27, 27);
        return (original & 0xFF000000) | shift(rgb, 16, delta) | shift(rgb, 8, delta) | shift(rgb, 0, delta);
    }

    int swatchColor(Tone tone) {
        if (tone == Tone.ON_ACTION && this != NIGHT) tone = Tone.TITLE;
        return 0xFF000000 | palette[tone.ordinal()];
    }

    private static int shift(int color, int bit, int delta) {
        return Math.clamp((color >> bit & 255) + delta, 0, 255) << bit;
    }

    private static int luminance(int color) {
        return ((color >> 16 & 255) * 2126 + (color >> 8 & 255) * 7152 + (color & 255) * 722) / 10000;
    }
}
