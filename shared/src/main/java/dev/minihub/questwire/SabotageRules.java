package dev.minihub.questwire;

import java.time.Duration;

public final class SabotageRules {
    public static final Duration PURCHASE_CUTOFF = Duration.ofMinutes(8);
    public static final Duration EFFECT_CUTOFF = Duration.ofMinutes(5);

    public static final String CARD_NOTE = "Покупка >8:00 · Стоп 5:00";
    public static final String PURCHASE_NOTE = "При 8:00 до конца покупка закрывается";
    public static final String EFFECT_NOTE = "При 5:00 до конца эффекты прекращаются";

    private SabotageRules() {}
}
