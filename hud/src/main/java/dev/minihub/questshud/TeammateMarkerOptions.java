package dev.minihub.questshud;

final class TeammateMarkerOptions {
    enum Style {
        PIN("Пин"), CORNERS("Уголки"), PLAIN("Без рамки");
        final String label;
        Style(String label) { this.label = label; }
    }

    enum Tooltip {
        SHIFT("Прицел + Shift"), AIM("При наведении"), HIDDEN("Скрыта");
        final String label;
        Tooltip(String label) { this.label = label; }

        boolean visible(boolean shift) { return this == AIM || this == SHIFT && shift; }
    }

    static final int MIN_SIZE = 8;
    static final int MAX_SIZE = 36;

    boolean enabled = true;
    Style style = Style.PIN;
    int opacity = 45;
    int focusOpacity = 100;
    int size = 14;
    boolean enlargeOnAim = true;
    Tooltip tooltip = Tooltip.SHIFT;
    boolean showName = true;
    boolean showDistance = true;

    void normalize() {
        if (style == null) style = Style.PIN;
        if (tooltip == null) tooltip = Tooltip.SHIFT;
        opacity = Math.clamp(opacity, 0, 100);
        focusOpacity = Math.clamp(focusOpacity, 0, 100);
        size = Math.clamp(size, MIN_SIZE, MAX_SIZE);
    }

    int iconSize(boolean aimed) {
        return aimed && enlargeOnAim ? Math.min(MAX_SIZE, size + Math.max(3, size / 3)) : size;
    }

    int alpha(boolean aimedWithShift) {
        return Math.round((aimedWithShift ? focusOpacity : opacity) * 255 / 100f);
    }
}
