# TZ: admin window "Клетки Бинго" (branch bingo-admin)

Worktree: `.claude/worktrees/bingo-admin` (branch `bingo-admin`, from `bingo-k`). Another agent works on `bingo-k` in its own worktree (hud Bingo* panels, ItogiScreen, QuestHud): do NOT touch those files. Build:
`$env:JAVA_HOME='C:\Users\<user>\AppData\Roaming\PrismLauncher\java\java-runtime-epsilon'; .\gradlew.bat build --offline`.
Bingo jar (read-only, javap on PATH): `../../build/delivery-test-51ef1590-f389-434d-9f26-533559037eb5/mods/bingo-2.15.1+mc26.3.jar` (from repo root). Server code already reads Bingo by reflection in `src/main/java/dev/minihub/quests/BingoRoundSource.java` (reference).

## User request (RU, translated)
"In the admin panel make a separate window «Квесты» where I can see all possible quests (= Bingo card objectives), split by category, and view them tier by tier: never all at once, only one tier at a time. Let me disable individual quests." The user also mentioned a "quest for 300 waves" that exists on the hosted server but not in the stock Bingo jar: it probably comes from a datapack or config on the server, so the list MUST come from Bingo's runtime-loaded data, not from the jar files.

## What Bingo has
- Datapack data under `data/<ns>/yet-another-minecraft-bingo/`: `tierlists/{items,advancements,challenge,simplified}.tierlist.json` (keys S, A, B, C, D, groups, "replace": false = merged across packs), `objectives/challenge/*.json`, `objectives/simplified/*.json` (display name translate keys in `data/yet-another-minecraft-bingo/lang/ru_ru.json`), plus items/advancements referenced by id.
- Find via javap where Bingo loads tierlists/objectives at runtime (look under `me.jfenn.bingo.common.card.tierlist`, `me.jfenn.bingo.common.card.objective`, reload listeners) and how a card is generated, to (1) enumerate every objective per category and tier, with display name and icon item, and (2) exclude disabled ids from card generation.

## Build
1. Server (`src/main/java/dev/minihub/quests/`, new file `BingoObjectivePool.java` + small hooks): enumerate the runtime pool by reflection. Persist disabled ids in the existing admin settings (`QuestAdmin.Settings`, file `config/minihub-quests/admin.json`) as a new optional field (keep old files loading). Exclusion method, pick the most robust that you can verify:
   a) reflection: filter Bingo's loaded tierlist/objective registry after each datapack reload (and on server start), or
   b) generate a datapack `world/datapacks/minihub-bingo-disabled/` that overrides the tierlists with `"replace": true` = the merged runtime lists minus disabled ids, then trigger `/reload` (only when the operator presses "Применить").
   Disabling must never empty a tier that a card needs: refuse (with a message) if fewer than 25 enabled objectives would remain in total for any card mode, or if a tier becomes empty.
   Changes apply to the next card (say so in the UI).
2. Wire (`shared/.../AdminWire.java`): request/response for one (category, tier) page at a time: rows (id, Russian name, icon item id, enabled). Toggle edit uses the existing AdminWire.Edit path if it fits (new Kind), keep old clients compatible.
3. Client (`hud/.../AdminPanel.java`, plus new `BingoAdminObjectives*.java` if big): in the admin panel add a button/tab «Квесты Бинго» that opens a sub-window in the same admin look: category segment (Предметы / Достижения / Испытания / Наборы) + tier segment (S A B C D, one at a time, never all) + scrollable list with item icon, name, id in muted text, toggle «вкл/выкл», search box optional, counter "включено X из Y". Only operators. Follow the user's UI rule: everything inside menus, no new on-screen overlays.

## Done
- Builds. Test on a local scratch server copy with Bingo + this mod and a client with the hud (look at `../../build/verify-*` and the shared notes folder `C:\Users\<user>\AppData\Local\Claude-Data\claude_pzs8sxrjxfjjc\side-session-notes\local_6d627314-8253-4c21-b77c-51686aac2e36` for how earlier sessions ran tests). Prove: list per tier loads, a disabled objective never appears in newly generated cards (generate several cards / check the pool), setting survives restart, an extra datapack objective shows up in the list (add a tiny test datapack with one custom objective).
- Evidence PNGs + notes in `docs/bingo-k/admin-shots/`. Commit in small steps (end messages with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`), no push. Never touch the user's Prism instance or the hosted server.
- Report in English: commits, how exclusion works, what is verified, unverified, edits to existing files.
