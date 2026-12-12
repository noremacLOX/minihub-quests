package dev.minihub.questwire;

public enum ShopSection {
    EFFECTS("Эффекты"), SCAN("Разведка"), CHAOS("Переполох"), HELP("Помощь");

    public final String title;

    ShopSection(String title) {
        this.title = title;
    }
}
