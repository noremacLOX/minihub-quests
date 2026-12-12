package dev.minihub.mapslot.client;

import net.fabricmc.loader.api.FabricLoader;

/** Adds the "Указатель" page to the MiniHub journal settings when MiniHub Quests HUD is installed. */
final class HudSettingsLink {
    static void register() {
        if (!FabricLoader.getInstance().isModLoaded("minihub_quests_hud")) return;
        Registration.run();
    }

    /** Separate class so the HUD classes are only loaded when the HUD mod is present. */
    private static final class Registration {
        static void run() {
            dev.minihub.questshud.SettingsHooks.registerPage("mapslot", "Указатель", "markers", new MapPointerPage());
        }
    }

    private HudSettingsLink() {}
}
