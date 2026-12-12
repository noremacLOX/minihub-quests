# Bingo objective pool window (branch bingo-admin): test notes

Server: scratch dedicated server (Loom runServer, `run/`, port 25582) with Bingo 2.15.1, FLK, minihub 1.4.2, this mod.
Client: Loom runClient of the hud module, user AdminShot (op), ru_ru, GUI scale 2, 1280x720.
Harness sources are in `harness/` (scratch tools, not part of the mod): BingoAdminCheck (server side, reflection into Bingo's CardService),
AdminShots (client driver that clicks through the panel and takes the PNGs).

## Server checks (check-write-run.log, check-restart-run.log): 66 + 5 PASS, 0 FAIL
- T1 lists per category and tier load from Bingo's runtime ScopedData.tierLists (items 110/483/219/402/319, advancements 52/27/24/11/9, challenge 10/19/23/19/24, simplified 36/96/128/114/84 before the test pack).
- T3 a datapack objective (minihub_test:challenge/waves_300 "Survive 300 waves") is listed with its name and icon; entries added to Bingo's config tier list file plus an objective from a second pack show up after /reload.
- T4 control: the ids to be switched off do appear in generated cards before (88..133 of 1800 cards each).
- T5/T6 after switching off, 6 filters x 400 new cards contain none of them (leaks=0); also gone from Bingo's live tier lists and from its "uncategorized" source set. Switching one back on restores it.
- T7 a music disc that only comes through the tag #minecraft:music_discs can be switched off.
- T8 refusals: a tier may not become empty; a list may not fall under 25 objectives (round-robin switching stops at exactly 25); whole-tier switch-off and unknown ids are refused; "enable all in tier" works.
- T9 settings persist in config/minihub-quests/admin.json (field disabledObjectives); an old admin.json without the field loads with nothing disabled and keeps other settings.
- T10 after /reload (Bingo builds new lists) the switched-off ids are removed again, 600 cards clean.
- T11 PoolPage survives the network codec (items/A: 483 rows, 51 KB).
- R1 second server start: switches loaded from admin.json, live lists and 1200 cards clean.

## Names and icons (round 2)
Names come from the objective's display.name (placeholders %min%/%max%/%count% replaced by the range, translated by the client, fallback text kept),
otherwise built per type: item = item name + amount range, stats = vanilla stat name (+ amount), inverse/all_of/one_of via Bingo's own lang keys,
advancement = its title; last resort is a prettified id tail, never the namespaced id. Icons: display.item, else the objective's item, the first inner item,
the advancement icon, or the spawn egg for kill stats; minecraft:paper when unknown. Only 6 rows in the stock lists are truly unknown
(items minecraft:chain and minecraft:scute do not exist in 26.3, two advancements Bingo itself reports as "Not found") and keep the barrier.
The howto_ru.json fallback (assets/minihub_quests_hud/bingo, bingo-k branch) is not wired: that file is not in this branch.

## Client screenshots (real client against the scratch server)
10-items-S ... 23b-simplified-B: all four categories, tiers S and B each; 30/31-challenge-C/D; 40/41 dark theme.

## Tier moves and variety between matches (round 3)
Server checks (check-write-run.log 114 PASS, check-restart-run.log 11 PASS, 0 FAIL):
- M1: beacon moved S->A: in S-only generations 176/300 before, 0/400 after; in A-only generations 162/800 after (Bingo weights ungrouped items up, so it is compared with the 20 most frequent native A items: 20.3% vs 22.6%).
- M2 a single tag member (music_disc_13 from #minecraft:music_discs) moves; M3 persistence, old admin.json without tierOverrides; M4 after /reload still moved; M5 per-row and per-tier reset; M6 refusals (same tier, unknown tier, id not in the tier, last objectives of a tier); M7 moved + switched off; R2 after restart.
- V1-V8 variety: ratio of hits for the ids of a recorded match against a control without history, 600 generations each: last match 0.16 (expected 0.15), two matches ago 0.45 (0.41), three ago 0.68 (0.70), fourth match pushes the oldest out (back to 1.06), strength "rarer" 0.62 (the match is then 2 ago, 0.58), "usual" 1.04 with no wrapper. Lobby re-roll not recorded. Small pool (list cut to 25, whole list in the history): 500 generations still produce 25 objectives. History and strength persist; old admin.json loads. R3 after restart 0.16. R4: Bingo's real state machine put into PLAYING is detected by the 1-second hook and recorded once.
Shots: 50-54 tier moves (light + dark), 60-62 variety row, recent markers, history reset.

## Bingo names and icons in the results windows (round 4)
Server: every archived Cell carries an optional Label(name = Bingo's display name as chat component JSON with amounts filled in, icon = item id), taken from the live Bingo data at archive time (70-archived-labels.txt). CellStat carries the newest label of its item. Old archives have no labels (new fields are optional, Gson leaves them null).
Client: ObjectiveLabels remembers labels per cell id from every loaded match and the all-time cell stats; fallbacks for older archives: item name, vanilla advancement title, Bingo's language key, prettified id tail (never a raw namespaced id), icon item or knowledge book/paper (70-fallback-names-old-archive.txt). Used by the cells tab, the drilldown from stats tiles, the race feed ("взял ..."), the map event tooltip and icon, the profile favourite cell.
Header: captions are now "Попалась / Готово / Не готово", columns slightly wider, caption scale up to 0.8: nothing is cut off.
Shots 70-77 (72 = old archive without labels, 76/77 dark). The map shot (75) shows the tab but no event icons because the test match has no tracks; the map code path (tooltip text and icon) is unchanged apart from the name lookup and was not seen in a screenshot.

## Round 5: История click, Статистика additions, Клетки separators (shots 80-90)
- История: panels compared the mouse button with 0, but InputConstants.MOUSE_BUTTON_LEFT is 1 in this build, so every click in История, Статистика, Клетки, Ход гонки and the scan marker page was dropped (the map already used the constant). Fixed in all of them. Also only the small «Открыть» button had a hit area; the whole row opens the match now. Checked on the real ItogiScreen.mouseClicked path with screen coordinates converted through the window frame transform: used=true, active tab becomes stats, back arrow state set (shot 81). The matches were archived through ItogiArchive.store (the production archive path), not played.
- Server, per match, new optional fields: Match.coinLog (coin ledger: quest rewards, Bingo place and participation rewards, operator gifts, shop purchases as negative rows with the product name) and Stat.RIDING (horse, pig, strider, happy ghast, nautilus; blocks). Mob kills per player and chunks per player already existed (Player.detail "mob_kills", stat "chunks"). Older archives: coin ledger rebuilt from QUEST events (shot 85), riding falls back to horse + pig.
- Client, Статистика: three buttons «Монеты» (totals earned, spent, net, per source, then every row in time order, green + and red minus), «Мобы» (icon, name, count), «В среднем за матч» (per-player averages over all stored matches from the profile, blocks and chunks).
- Клетки and drilldown rows: separators and alternating shade from MenuTheme (line colour), shots 86 light, 87 dark, 89 indigo; coins ledger 82 light, 88 dark, 90 indigo.

## Coin ledger with running balance (shots 91-93)
No «Итого» row. Every movement shows "<before> +N = <after>" or "<before> −N = <after>"; the top rows show 0 +earned = earned and earned −spent = net. Balances are recorded exactly by the server (CoinGain.after, the account balance right after the movement); older archives count from 0 and carry a small ≈. Source labels say «Бинго».

## Round 7: admin panel rebuilt (shots a01..a44, harness AdminShotsA + admin-script-a.txt, log check-admin-rebuild.log)
Draft model: every section edits a local copy (AdminDraft); the bar shows unsaved counts per section, Откатить (Ctrl+Z), Отменить всё, Сохранить (Ctrl+S); Esc or close asks when something is unsaved. Saving turns the difference into the existing payloads one by one and re-plans after every server answer (a new template is created first, its events follow).
Verified live on the scratch server: Основное (chaos, teleport delay, mode) -> admin.json; Квесты (reward, switch); Цены (price, limit); Награды (1-е место 160); Ивенты (new template with name prompt, new event, effect added, duration 1 s, test on self, rename, reorder) -> events.json; reopen shows the saved state. Themes: light, dark, indigo.
