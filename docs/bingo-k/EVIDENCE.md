# Bingo K evidence (branch bingo-k, round 2)

Rig: dev client `:hud:runClient` (client language ru_ru, gui scale 2 = 640x360) with Bingo 2.15.1, FLK, YACL, JEI + JER and
`devcheck/DevCheck.java` (remote control + fake snapshots). Servers: Bingo-only `:hud:runServer` (live games) and the full
MiniHub server `:runServer` (journal, shop, admin). `devcheck/init.gradle` adds the client args.

## Shots (docs/bingo-k/shots)
- Card: r10 plain item (hint), r11 advancement, r12 `many_` collection, r13 `one_of`, r14 JEI by R, r20 captures, r30 stat task (bell, text only),
  r31 ride distance with blocks note ("4200 см (42 блока)"), r35 lobby with the Готов icon button, r01 lobby waiting.
- Teams r21/r32/r34 (4 and 6 teams), feed r22/r33, scores r36 (fake) and t40 (real game over, player head rendered), cards r37/t41.
- Как выполнить view: h09 short tooltip with "Подробнее: клик", h10 advancement, h11 non-craftable item with two ways (Способ 1/2), h13 allay advancement, h14 cell hover while the view is open (name only),
  h12 stat task. Texts are the real entries from howto_ru.json (the sidebar widens to half of the body while the view is open).
- Dark theme: d01-d03. Settings page "Бинго" in the journal: st-01, config screen opened by "Все настройки Бинго": st-03, toggle: frame-02b.
- Style pass: style-before-* / style-after-* (journal, journal Bingo page, results card, results teams, admin; light and dark).
- Frame: frame-01..08 and frame-strip.png (red rectangle = the shared frame, identical on every screen).

## Frame rect log (client log, `MiniHub Quests HUD/Frame`), screen 640x360, option "На 11 клеток шире"
journal  rect=133.00,64.77 374.00x213.34 scale=0.6585
results  rect=133.00,64.77 374.00x213.34 scale=0.6585
admin    rect=133.00,64.77 374.00x213.34 scale=0.6585
The admin art is 315 logical px tall (journal 324), so only its bottom edge sits 9 logical px higher; origin, width and scale are identical.

## K flow
- K with no screen: pending itogi results (120 s after a match end, dropped when a new match runs) -> window; else Bingo present and bridge healthy -> window
  (LIVE: Карточка; OVER first time: Очки, later: last tab; LOBBY: last tab); else old behaviour.
- Bingo's own screen (K, HUD click, automatic game over) is replaced by the window on the next tick. A window opened a moment ago is reused (one press = one window).
- K / Esc / the close tab close the window; a Bingo screen appearing in the same or next game tick after that is dropped, not reopened (verified live).
- Setting "По K открывать окно MiniHub" off: Bingo's screen stays. Bridge broken: hands over to Bingo's screen.

## Final check on d063e52 (merged build, full MiniHub server)
- m01: the «Квесты Бинго…» button sits between the "В матче Bingo" title and the teleport field, no overlap; the admin window uses the shared frame.
- m02/m03: the pool view fits inside the frame in light and dark. m04/m05: one toggle off (109/110, "Цель отключена") and back on (110/110).
- m06: back closes the pool and keeps the panel, a second back closes the panel. The top close tab closes the panel with the pool open. A section tab click closes the pool and keeps the panel (checked by state logs).
- K flow on the merged build: m10 lobby, m11 live (no camera), m12 over (camera), m13 history (camera; the server has no saved match yet, "Сохранённых матчей пока нет").

## Round 4: one window (shots u-*.png)
- u-frame-strip-live / u-frame-strip-lobby: the walk card -> teams -> feed -> shop (journal screen) -> settings -> admin in LIVE, and card -> stats -> history -> shop (effects only) in LOBBY, red rectangle = shared frame; the frame log prints the same rect for results, journal and admin (rect=133.00,64.77 374.00x213.34).
- u-tabs-results-* / u-tabs-journal-* (light, dark): bottom strip; inactive tabs are the plain window body of the theme with a dimmed icon, the open tab is the lighter card tone with the accent frame; all colours come from MenuTheme.
- u-teams-2 / 4 / 4-scrolled / 6-scrolled: the Команды row (two big cards, own team first, snapped scroll with bar, wheel, arrows and Left/Right).
- u-settings-size-*: window size arrows (100%, max 130% where the frame still fits 640x360, min 50%).
- u-lobby-team-picker: lobby sidebar with team chips; a click runs Bingo's /join (argument = preset name without the "bingo_" prefix). Joining red and then blue worked live (the chip and the card follow).
- Not verified live: the Готов flow (this survival-mode test server never sends the ready packet, so the button stays hidden), the Квесты list (the hub server offers no /minihubquests journal), joining as a non-op player.

- u-shop-light/dark: shop cards (names wrap on spaces only; a word that does not fit shrinks the name to 85 %, then ends with an ellipsis).
- u-back-*: the back arrow now sits in the title bar left of the close cross (same material, mirrored icon), shown only when there is somewhere to go back to: journal settings opened inside the journal and its sub-pages, the admin «Квесты Бинго» view, a match opened from История (shot uses a placeholder match id, the server has no saved match). The bottom strips no longer carry a back tab. Clicking it returned to the window page / the admin panel (state logs).

## Round 5 (shots v-*.png)
- v-t-{light,dark,gray,indigo,violet}-card: bottom strip and top close tab in all five themes (every shade comes from MenuTheme through PullTabs).
- Close/back: only title-bar tabs (PullTabs.drawTop / drawTopBack) in Bingo window, journal, shop, settings, admin, history; no close/back in a bottom strip anywhere.
- v-live-*, v-strip-live-card-shop-settings: Bingo card -> Магазин (journal screen) -> Настройки -> back (shop again) and card -> Настройки -> back (card). The strip keeps the same 4 left + 2 right tabs; the journal builds it from BingoTabs with the results window's visibility rule.
- Frame logs (client log), shop open from the Bingo window and K in the hub, all identical: `FRAME results ... rect=133,00,64,77 374,00x213,34 scale=0,6585` / `FRAME journal ... rect=133,00,64,77 374,00x213,34 scale=0,6585`. v-k-hub-journal-frame (K with takeover off) and v-k-hub-window-frame (takeover on).
- v-place-*: Настройки -> Экран: drag editor on a miniature for the Bingo card (Bingo ClientConfig alignment + offsets + scale), event plate (position + size) and map pointer card (mapslot options by reflection, size, two lines, text align). v-place-dark-2-dragged shows plate and card moved.
- Back arrow from Настройки restores the origin (results tab, or journal view shop/quests + scroll).
- Not verified: mapslot pointer drag in a live map-slot game (sample card only).

## Round 6 (shots w-*.png)
- Merged bingo-admin twice (second time for the running-balance ledger: w-live-coins-ledger-* show «Заработано/Потрачено», then each row with before +N = after).
- w-live-card-{light,dark,indigo}: Карточка shows only the own team; no team segment, no "Карточка 1 / N" (Bingo has one card per team, so no pager). Sidebar «Последнее» keeps the latest 4 events.
- w-over-lenta, w-over-scores, w-over-cards-tab: OVER tab «Лента» (race graph, feed icon), no «Клетки Бинго» tab, no coin box in the title bar, titles «Матч закончен · Вкладка».
- w-lobby-stats-light: Статистика in LOBBY has the section buttons Монеты / Мобы / В среднем за матч / Клетки Бинго; w-lobby-cells-from-stats opens the cells view in the same window with a back arrow (w-lobby-cells-back-to-stats).
- w-lobby-shop-one-category: LOBBY shop (effects only) has no category row; w-live-shop-title: «Идёт матч · Магазин».
- w-live-coins-ledger-{light,dark,indigo}: the coin box in the journal/shop opens Статистика → Монеты of the current player in the same window (title «Идёт матч · Статистика»). The ledger shown is the last stored match (a match injected with the DevCheck `match` command; the live server had no archive). With no stored match the panel says «Сохранённых матчей пока нет».
- w-admin-cells-{light,dark}: «Клетки Бинго» is a section tab next to Квесты / Цены / Ивенты / Награды Бинго, title «Админка · Клетки Бинго»; the button on Основное is gone, no back arrow needed.
- w-screen-steps-*: Настройки → Экран: ◀ ▶ step exactly 5 % for the Bingo card (50..200, and never larger than the screen), event plate (50..200) and map pointer (50..200); stored values are rounded to 5 on load (plate: old preset names migrate, pointer: new `percent` field next to the old size index).
- Bingo -> Бинго in every Russian user-facing string (hud + server, 37 literals). Brand name "Minecraft Бинго" untouched. Archived matches that already store the old ledger source label «Награды Bingo» keep it in their file (labels come from the kind key now).
