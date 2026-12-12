package dev.minihub.questshud;

/** Registrar of the lobby sections of the night theme (loaded by NightSections.ensureLoaded). */
final class NightLobbyPages {
    static {
        NightSections.register(NightSections.TABLE, new NightTablePage());
        NightSections.register(NightSections.PROFILE, new NightProfilePage());
        NightSections.register(NightSections.COLLECTION, new NightPersonaPage());
        NightSections.register(NightSections.HISTORY, new NightHistoryPage());
    }

    private NightLobbyPages() {}
}
