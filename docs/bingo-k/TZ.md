# TZ: Bingo K screen inside the MiniHub results window (branch bingo-k)

Worktree: this folder (branch `bingo-k`, based on `dalshe-b-karta` + SettingsHooks cherry-picks). Build:
`$env:JAVA_HOME='C:\Users\<user>\AppData\Roaming\PrismLauncher\java\java-runtime-epsilon'; .\gradlew.bat build --offline`.
Approved mockup (user said yes to every card): `games/quests-itogi/bingo-ui.html`, PNGs in `games/quests-itogi/bingo-ui-shots/`. LOOK AT THE PNGs FIRST.
Bingo jar (read-only): `../../build/delivery-test-51ef1590-f389-434d-9f26-533559037eb5/mods/bingo-2.15.1+mc26.3.jar` (relative to repo root `games/quests`). Unpacked copy + javap notes: `docs/bingo-k/bingo-api-javap.txt` (filtered, re-run `javap -p` yourself, JDK 17 javap is on PATH). Bingo is Kotlin, Koin relocated to `me.jfenn.bingo.koin`.

## Rules
- No compile dependency on Bingo or JEI. Reflection only, all in NEW files prefixed `Bingo` in `hud/src/main/java/dev/minihub/questshud/`. Every reflective call guarded; on any failure set a "broken" flag, log once, and fall back to Bingo's own screen. Never crash, never spam logs.
- Owned files (ItogiScreen, PullTabs, QuestHud = session B; JournalScreen, SettingsHooks = session E): keep edits small and well-marked. Prefer hooks: e.g. make ItogiScreen's tab/panel list dynamic and let `BingoTabs` supply it.
- UI rule from the user: nothing new always-on on the game screen. Everything inside the window, behind tabs/buttons.
- Strings in Russian, no em dashes (use "-" or "·"). Code comments English.
- Do not push. Commit to `bingo-k` in small commits with clear messages, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## What Bingo has (verified)
- Keybinds `bingo.keybind.open_card` (default K, "Посмотреть карточку бинго") and `bingo.keybind.toggle_hud`. Controller `me.jfenn.bingo.client.common.hud.BingoHudController` (fields openCardKey, state, cardScreenFactory; method openCardScreen).
- Screen `me.jfenn.bingo.client.common.hud.screen.BingoHudScreen`, wrapped in a vanilla Screen subclass in `me.jfenn.bingo.client.impl.screen` (ScreenImpl / ScreenFactory). It shows: cards of all teams (BingoCardsWidget), sidebar GameInfoWidget + MessageHistoryWidget, buttons Настройки / Подробнее... / Закрыть; when game over: tabs SCORES/CARDS (GameOverPacket$EndScreenTab), BingoEndScoresWidget, duration, best time, win streak, vote buttons (ReadyUpdatePacket.voteOptions -> VoteOption, sent by BingoHudScreen.sendReady(VoteOption)).
- Client state `me.jfenn.bingo.client.common.state.BingoHudState` (Koin singleton): cards Map<BingoTeamKey, ClientCardBase> (ClientCard.getView() -> CardView: teamKey, display (teamColor Formatting, teamName IText, players), tiles List<CardTile>), selectedTeam, gameStatus (ingameDuration, remainingDuration), ready (ReadyUpdatePacket: state GameState, readyPlayers/totalPlayers, title, subtitle, canSendReady, voteOptions, remainingDuration), plus fields with `$` types I did not list (GameOver: packet + cards + isFirstOpen; ScoreMessage list = message history). Find the Koin instance (static holder or GlobalContext under me.jfenn.bingo.koin) to get it.
- CardTile: id, image (CardTileImage: item IItemStack, texture), action (CardTileAction$Item(item) / $Advancement(id) / $None), itemTier, name IText, lore List<IText> (objective description!), isHidden, isLocked, progress, teamKeys (who captured, in order), updatedAt, clientTooltip.
- GameOverPacket: title, subtitle, winner, duration, isReadyVoteAvailable, isWinner, winStreak, bestWinStreak, isBestWinStreak, capturedItems, isBestTime, prevBestTime, seed, scores List<ScoreRanking>, defaultTab.
- JEI integration interface `me.jfenn.bingo.client.integrations.jei.IJeiApi.openItemRecipe(IItemStack)` (Koin, used by BingoHudScreen.getJei()). JEI + JustEnoughResources are in the user's pack: opening recipes also shows mob drops / ore gen / loot.
- IText / IItemStack are platform wrappers: find the getter to the vanilla Component / ItemStack in `me.jfenn.bingo.platform.*` impl classes.
- Bingo's own placement editor BingoCardPlacementScreen and settings (YACL) stay as they are.
- Lang keys (ru) to reuse are in the jar `assets/yet-another-minecraft-bingo/lang/ru_ru.json` (use `Component.translatable` with Bingo keys where possible so Bingo's translation is used).

## What to build
One window = `ItogiScreen` frame with pull-out tabs (PullTabs). Tab set depends on Bingo state:
- LOBBY (no running game): Карточка (preview card if Bingo has one, else "Ожидание старта..." + "N из M готовы!" + Готов button when canSendReady), Статистика, Клетки, История (the existing itogi panels, last match), Квесты, Магазин.
- LIVE (game running): Карточка, Команды, Лента, Квесты, Магазин.
- OVER (game over packet present): Очки, Карточки, then existing Карта, Статистика, Номинации, Гонка, Переполох, Клетки, История.
- Right side always: camera (export), admin (if available), settings, close (as now).
- Quests/Shop tabs: run the existing QuestHud.openMenu path (`minihubquests journal` / `shop` command); the server opens JournalScreen. (A back-tab inside JournalScreen is a follow-up for session E, do not edit JournalScreen.)
- Icons: use existing atlas keys now: Карточка/Карточки=bingo, Команды=podium, Очки=podium, Лента=history, Квесты=tasks, Магазин=shop. New atlas keys "teams" and "feed" will be appended to PullTabs.ATLAS_KEYS later by the lead of this branch; write the code so switching is one constant.

Panels (new classes, implement ItogiPanel; add `default boolean needsMatch() { return true; }` to ItogiPanel is NOT allowed (contract file) - instead ItogiScreen asks `panel instanceof BingoPanel` / a marker interface in a new file):
1. BingoCardPanel "Карточка": big 5x5 (or NxN) grid of the selected card, real item icons (g.item(ItemStack)), fill = captured by viewer's team, coloured outline = captured by another team, locked/hidden tiles greyed. Team switch segment top-right (Моя команда / other teams), card switch ◀ N/M ▶ bottom-right when several cards. Right sidebar: Bingo scoreboard lines (Цель, Режим, Время, Осталось, Команда, Команда-лидер, Предметов собрано, Линий собрано - whatever is available) + last 4 feed lines. Hover tooltip: tile name, who captured and when (team + time if known), "Прогресс: x / y" if progress, the tile lore (objective description, e.g. advancement/challenge text), and for item tiles: if the item is in `assets/minihub_quests_hud/bingo/where_ru.json` (being written now, map item id -> Russian "where to get" text) show "Где взять: ...", else "Крафт: [R] рецепт в JEI". Click or R on an item tile -> open JEI recipe via Bingo's IJeiApi (only if JEI loaded; otherwise show the where-text only). 
2. BingoTeamsPanel "Команды": all teams side by side, mini cards scaled to FIT the panel (user: "must not overflow the edges" - compute tile size from available width/height and team count, wrap to 2 rows if needed), team name in team colour, items/lines count, players. Click a team -> Карточка with that team selected.
3. BingoFeedPanel "Лента": full message history, filter segment Все / Моя команда / Только линии, scroll.
4. BingoScoresPanel "Очки": GameOverPacket title big (e.g. БИНГО!), subtitle, duration, seed; table Клан / Счёт / Время / players with medals; side tiles Лучшее время, Серия побед (+ "новая!"), captured items; bottom bar with vote buttons from ReadyUpdatePacket.voteOptions (selected highlighted, votes count) and "Следующий раунд через m:ss · N из M готовы!". Click sends the vote exactly like BingoHudScreen.sendReady.
5. BingoCardsPanel "Карточки": final cards of all teams (GameOver.cards), same scaling rule as Команды, winner label.
6. Lobby variant of Карточка (state LOBBY).

Keys (inside the window): 1..9 jump to tab N (counting only non-right-side tabs), Tab / Shift+Tab next/prev, Esc close, K (our open key) closes, R = recipe on hovered tile, or Готов/first vote in lobby/over. Mouse wheel / ◀▶ switch cards, T next team.

Open logic (QuestHud, keep diff small, put logic in BingoHub.java):
- Our K when no screen: pending itogi -> window on Очки (if Bingo over) or old itogi tab; else if Bingo bridge works and Bingo is present -> window on: LIVE -> Карточка, OVER not yet seen -> Очки, else last used tab; else old behaviour (openMenu).
- Intercept Bingo's own screen: Fabric `ScreenEvents.BEFORE_INIT`/AFTER_INIT or a tick check: when the new screen is Bingo's ScreenImpl wrapping BingoHudScreen (K press, HUD card click, or the automatic game-over open), replace it next tick with our window (same rules; game-over auto-open -> Очки). Only when bridge healthy and setting "По K открывать окно MiniHub" is on (default on). Do not intercept BingoCardPlacementScreen or YACL screens.
- Both mods bind K: make sure one press opens exactly one window and no flicker. The "Итоги матча готовы [K]" toast stays.
- Settings: add a SettingsHooks page "Бинго" (see SettingsHooks.java) with: "По K открывать окно MiniHub" toggle (stored in JournalOptions or a small BingoOptions file in config), a button "Положение карточки" that opens Bingo's placement screen if reachable, and a button "Все настройки Бинго" that opens Bingo's own config screen (via modmenu entrypoint `me.jfenn.bingo.client.entrypoint.ModMenuEntrypoint` or YACL integration) - mapping every Bingo option natively is NOT required in this round.

## Done
- Builds. No crash without Bingo (test: client with hud jar, no Bingo) and with Bingo.
- Test on a local scratch copy (NOT the user's Prism instance): server with MiniHub Quests + Bingo + Fabric API, client with hud jar + Bingo + JEI if possible. Look at existing `../../build/verify-*` / `delivery-test-*` folders and `docs` for how earlier sessions ran headless client+server; the shared notes folder `C:\Users\<user>\AppData\Local\Claude-Data\claude_pzs8sxrjxfjjc\side-session-notes\local_6d627314-8253-4c21-b77c-51686aac2e36\b-render-harness` has a render harness from session B (offline renders of ItogiScreen panels) - reuse it to render each new panel with fake data if a live game is too hard, but at least one live check of: K opens our window during a Bingo game, tooltip, JEI open, game-over -> Очки, vote button works.
- Evidence PNGs into `docs/bingo-k/shots/`. Short report in English: what works, what is not verified, owned-file diffs (list them).
