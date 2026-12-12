# Effects feature plan (cards 1,2,3,4,5,7,8; card 6 rejected)

Branch `effects` (from `bingo-k`), worktree `.claude/worktrees/effects`. Code is English, UI text Russian, no em dashes, MenuTheme shades, shared frame (WindowFrame/PullTabs). Settings only in menus: no always-on panels.

## 0. What exists (reused)
- Shared `questwire/CosmeticStyle` (per-effect personal sliders + `cosmetic_style_*` payloads), `ShopSection.EFFECTS`, `JournalState.Offer`.
- Server `Cosmetic` enum (11 built-ins, server-sent vanilla `ClientboundLevelParticlesPacket` bursts), `Cosmetic.isLobby/visibleIn`, `QuestShop.area()/cosmetic()/offers()/ownedEffects()`, `QuestAccounts.Account.select(Cosmetic)` (owned set + active id + price), `QuestAdmin.price/productEnabled`, tick hook in `QuestsMod` (~line 234), admin `AdminWire.ProductEdit` (enabled+price), operator check helper in `QuestsMod` (~line 491).
- Client `JournalScreen` (shop cards, acceptCosmeticStyle), `AdminPanel` (PullTabs section tabs), `QuestHud` receivers.
- Key constraint: server vanilla particles cannot carry a custom texture. Custom textured auras must be simulated and drawn on the client. Players without the mod see nothing for TEXTURE effects (card 6 fallback is rejected, as decided). VANILLA-kind effects (card 7) keep using the server burst path, so they work for everyone.

## 1. Data model (`questwire/EffectDef`, shared, pure Java + codecs)
```
EffectDef { String id            // "c_" + 8 hex, builtins keep old ids (reserved)
            String name          // 1..24 chars, [\p{L}\p{N} .,!?'()+-], no § or control chars
            Kind kind            // TEXTURE | VANILLA
            int frames           // 1..4 (TEXTURE)
            int fps              // 1..12 frame rate (TEXTURE, frames>1)
            String particle      // VANILLA only: id from curated whitelist (~30 no-argument types) 
            int rgb              // VANILLA dust-tint (optional, -1 none)
            Motion motion        // see below
            Sound sound          // NONE or one of ~8 curated events (enum id), volume<=40%
            int price            // 0..QuestAdmin max price
            boolean sold         // «Продаётся»
            String author        // name or "" (set by server on approve)
            int rev              // bumps on every edit, drives sync diff
            String hash }        // 16-hex SHA-256 prefix of canonical PNG (TEXTURE) else ""
Motion { Preset preset  // FEET(у ног) RING(кольцо) HALO(над головой) TRAIL(след) BEHIND(сзади) SWARM(рой)
         int count      // 1..24 particles alive per wearer
         int speed      // 10..300 %
         int size       // 20..300 % (100% = 0.14 block)
         int height     // -50..250 (cm offset from preset base)
         int spread     // 0..300 %
         boolean glow, fade }
```
`EffectDef.validate()` clamps/rejects every field; used by server (authoritative) and editor (live feedback).

## 2. Texture format and validation (`questwire/EffectPng`)
- Strip: 16 px wide, 16*frames tall (frames 1..4) => 16x16..16x64, RGBA PNG.
- Hard limits: PNG <= 6144 bytes; read IHDR first and reject before decoding if width!=16 or height not in {16,32,48,64}, bit depth/colour type outside RGBA/RGB/indexed 8-bit; at least 1 non-transparent pixel per frame.
- Server re-encodes every upload to a canonical PNG (strip all ancillary chunks, fixed filter and compression, no metadata), so nothing hidden survives and the hash is stable. `hash = hex(sha256(canonicalPng)).substring(0,16)`.
- Palette painter keeps colours in a 16x16x4 int[] and encodes with the same canonical encoder, so client and server hashes match.
- PNG import (card 2): from `config/minihub-quests-hud/effects-import/*.png`. Accepts 16x16 or 16x(16n); other sizes: nearest-neighbour fit only when a multiple of 16 per frame, otherwise rejected with a message. Dimensions are read from IHDR before full decode.

## 3. Wire format (`questwire/EffectWire`, namespace `minihub_quests`, registered where `CosmeticStyle.register()` is)
No chunking is needed: every blob is <= 6 KiB, far below the 32 KiB serverbound custom-payload limit, so a texture is one `byteArray(6144)` field. Instead we throttle: <= 4 textures and <= 24 KiB per player per second on S2C.

S2C
- `effect_manifest` : list of `EffectDef` without PNG bytes (what the shop and aura need), sent on join and when `rev` changes. Only `sold` or owned or currently worn effects are included for normal players (pending/unsold stay admin-only).
- `effect_tex` : `hash, byte[] png` (answer to a request).
- `effect_aura` : `int entityId, String effectId` (empty = none). Sent per viewer only when it differs from the viewer's known state (server keeps `Map<UUID viewer, Map<entityId,id>>`), on tracking start, dimension change, and cleared when `!visibleIn`. Radius 48 blocks, re-evaluated every 20 ticks.
- `effect_result` : `String code, String message` (Russian toasts for save/submit/approve/try-on errors).
- `effect_admin_state` : full list incl. built-ins rows, custom defs with sold/price/sales count, pending submissions (author, def, hash, age). Operator only.

C2S
- `effect_tex_request` : `List<String> hashes` (<= 8, per-player limit 20 requests/s, unknown hash ignored).
- `effect_tryon` : `String id` (or empty to stop).
- `effect_submit` : `EffectDef` + `byte[] png` (player submission, card 5).
- `effect_admin_edit` : `Action {SAVE, DELETE, COPY, SET_SOLD, SET_PRICE, APPROVE, REJECT, IMPORT} + id + optional EffectDef + optional png + reason`. Built-in «Продаётся»/price keeps using existing `ProductEdit`.
- `effect_admin_request` : operator asks for `effect_admin_state`.
Shop buy/equip/unequip keep the existing `JournalAction` flow; custom ids go through the same path.

Client texture cache: `config/minihub-quests-hud/effect-cache/<hash>.png`. On manifest, needed hashes (shop list, owned, worn auras in range) not in cache are requested lazily (<= 8 per batch). After receiving, the client recomputes the hash of the canonical bytes; mismatch means discard. Verified PNG goes into a `DynamicTexture` registered as `minihub_quests:effect/<hash>`; LRU keeps <= 64 files / 1 MiB on disk; textures released on disconnect. Same hash is shared by copies, so identical art is downloaded once.

## 4. Server storage (`config/minihub-quests/effects/`)
```
effects/index.json            {"version":1,"order":["c_ab12cd34",...]}
effects/<id>.json             EffectDef minus PNG
effects/<id>.png              canonical PNG
effects/pending/<pid>.json    submission: def, author uuid+name, submittedAt, status
effects/pending/<pid>.png
effects/rejected/             rejected submissions kept 7 days for the author's notice, then pruned
```
`EffectStore` (new): load at start, atomic writes (tmp file + `Files.move ATOMIC_MOVE`), synchronized, corrupt file is logged and skipped (never crashes). Hosting SQLite lacks UPSERT, so storage stays file-based and JSON, same style as `admin.json`. Account data is untouched: custom ids live in the existing `owned` set and `active`; unknown/deleted ids are treated as absent (auto-unequipped on next tick), owners are not refunded (open question 1).

## 5. Validation and limits (server, authoritative)
- Operator-only: SAVE, DELETE, COPY, SET_SOLD, SET_PRICE, APPROVE, REJECT, IMPORT, `effect_admin_request`. Re-checked in every receiver with the same permission helper `AdminWire` handlers already use (not trusting client UI).
- Max 16 custom effects (approve, save-new, copy, import all refuse with «Лимит 16 эффектов»). Built-ins do not count.
- Submissions (any player with the mod, only when `QuestShop.area(player) == LOBBY`): 1 submission per 10 minutes per player, <= 3 pending per player, <= 40 pending total, duplicate hash rejected, name filter as in section 1, Motion/Sound clamped, price ignored (admin sets it on approval, default 0 and not sold). Approve moves it into `effects/`, sets `author`; reject notifies the author (chat line on next tick if online, else on join) with optional reason.
- All payload fields bounds-checked before allocation; `effect_tex_request` and `effect_tryon` rate limited (see 3 and 7); unknown ids ignored silently.
- Client-only caps: <= 8 auras and <= 192 live particles total, own aura always first; option «Чужие эффекты» (off / близкие / все) in the existing journal options menu.

## 6. Aura rendering (client)
- `AuraSim` (pure Java, unit-checkable): per wearer, keeps `count` particles with phase, advances by `speed`, positions from preset (FEET: low random wander; RING: orbit radius .6 at waist; HALO: ring above head; TRAIL: spawn at wearer position while moving, drift + fade; BEHIND: cloud behind yaw; SWARM: noisy orbit with random target changes). The aura is continuous: particles are recycled forever while the wearer exists, is in range and `effect_aura` is non-empty, not tick-limited.
- Spike first (phase 1 gate): draw each particle as a camera-facing quad with the dynamic texture. Option A: custom `SingleQuadParticle` subclass with a `Layer` pointing at `minihub_quests:effect/<hash>` (UV window = current frame / frames). Option B (fallback if layers cannot bind a non-atlas texture): own billboard batch through Fabric world-render events (extract/submit). `AuraSim` is renderer-independent, so only `AuraRenderer` changes.
- Frame animation: `frame = floor(age * fps / 20) % frames`. `glow` = fullbright, `fade` = alpha ramp at both ends. Own particles within 0.8 block of the camera fade out so first-person is not blocked.
- Texture not yet downloaded: wearer drawn without particles until it arrives.
- VANILLA kind: server path, generalise `Cosmetic.show` into an `EffectDef`-driven burst (reuse `burst/orbitParticles` maths; motion numbers map onto the existing radius/height/speed/interval/spread semantic).
- Sound: server plays the chosen event at the wearer every `max(40, interval)` ticks, volume <= 40%, not in spectator.

## 7. Lobby-only purchase, try-on
- Purchase: `QuestShop.cosmetic` is keyed on the `Cosmetic` enum. Add an `EffectService.buy(player, EffectDef, action)` mirroring it: `area(player) == LOBBY` (else «Эффекты можно покупать в лобби»), exists and `sold`, not owned, `limitBlock`, coins >= price, then `Account.select(String id, int price)` (existing `select(Cosmetic)` delegates to it). `offers()` LOBBY branch appends sold custom effects; `ownedEffects()` appends owned ones. Shop card icon: `Offer.icon` carries `minihub_quests:effect/<hash>`, client draws the animated 16x16 instead of an item (no change to the Offer codec).
- Equip/unequip: allowed anywhere (like built-ins); aura only shows where `Cosmetic.visibleIn` (lobby or bingo world).
- Try-on («Примерить», card 4): `effect_tryon` allowed only in LOBBY area; server stores transient `tryOn{id, untilTick}` in the session (not persisted, never touches `active` or coins), 10 s duration, 3 s cooldown, one at a time, cleared on dimension change, disconnect, purchase, or area change. During try-on the aura is broadcast as if worn; client shows a countdown ring on the button, then the aura reverts. Editor previews (admin and painter) are purely local in the editor screen.

## 8. Export / import (card 8)
`*.mhfx.json`, written by client to `config/minihub-quests-hud/effects-export/<name>.mhfx.json`:
```
{"format":"minihub-effect","version":1,"name":"...","kind":"TEXTURE","frames":2,"fps":6,
 "motion":{...},"sound":"NONE","particle":null,"rgb":-1,"png":"<base64, canonical PNG>"}
```
Import lists files in `effects-import/` (no native file dialog), reads <= 16 KiB, checks `format`/`version` (unknown version refused), clamps every field via `EffectDef.validate`, then sends it as a normal `SAVE` (operator) or `effect_submit` (player), so server validation is the only trust boundary. Price/sold/author/id are not part of the file.

## 9. UI (client)
- `EffectsAdminSection` (self-contained, new): tab «Эффекты» + list of built-in and custom effects (icon, name, price stepper, «Продаётся» toggle, Новый / Копия / Удалить, counter n/16, badge for pending count) and the «Заявки» sub-list with Одобрить / Отклонить. Hook interface kept tiny so the AdminPanel rebuild merges easily:
  `tab()` (PullTabs.Tab), `open()`, `render(g,mx,my,dt,area)`, `mouseClicked/keyPressed/charTyped/scrolled`, `tick()`, `onClose()`, default `dirty()/save()/discard()` (false/no-op; immediate-action buttons today, can join the unsaved-changes bar later). AdminPanel changes limited to: register the tab, delegate those calls when the section is active.
- `EffectEditorScreen` (separate Screen, opened from admin and from shop «Нарисовать», parent restored on close): `PixelCanvas` widget (16x16 grid, up to 4 frame tabs, tools pencil/eraser/fill/picker/mirror H, undo/redo stack 64, palette of 24 colours + custom RGB, onion skin of the previous frame, live animated preview on a mini player silhouette), «Движение» tab (preset buttons, steppers for count/speed/size/height/spread, glow/fade toggles, sound picker), «Из частицы» tab (card 7: whitelist grid of vanilla particles + colour, creates a VANILLA effect in one click), footer: Сохранить (admin) / Отправить на проверку (player), Импорт PNG / Импорт файла / Экспорт.
- Shop: card with animated icon, price, Купить, Примерить (visible only in lobby), and a «Нарисовать свой» entry (card 5).
- Fonts/colours from `MenuTheme` shades and `WindowFrame`; no HUD panels added; the only new persistent setting («Чужие эффекты») lives in the existing journal options menu.

## 10. Files
New shared: `EffectDef`, `EffectPng`, `EffectWire`, `EffectFile`.
New server: `EffectStore`, `EffectService` (admin actions, submissions, try-on, aura sync, rate limits, lobby checks).
New client: `EffectsAdminSection`, `EffectEditorScreen`, `PixelCanvas`, `EffectTextures`, `AuraSim`, `AuraRenderer`, `EffectShopCard`.
Changed (small): `QuestJournal` (register receivers), `QuestsMod` (tick hook calls `EffectService.tick`), `QuestShop` (offers/ownedEffects/cosmetic dispatch), `QuestAccounts.Account.select(String,int)`, `QuestAdmin` (`price/productEnabled` for custom ids), `Cosmetic.show` (generic burst for VANILLA), `QuestHud` (receivers), `JournalScreen` (shop card hooks, try-on button), `JournalOptions` (one setting), `AdminPanel` (tab hook only).

## 11. Phases and checks
1. Spike: render one dynamic-texture quad as a particle (option A vs B). Decision recorded here.
2. Shared (`EffectDef/Png/Wire/File`) + `EffectStore` + devcheck for PNG canonicalisation, hash stability, file round trip, limits.
3. Server `EffectService`: admin CRUD, sync, buy, try-on, submissions, rate limits.
4. Client textures cache + `AuraSim/AuraRenderer`, shop card, try-on.
5. Editor screen + admin section + submit flow + export/import.
6. Build `.\gradlew.bat build --offline`, devchecks, screenshots through the AdminShots harness; code review before merge. No push, Prism instance untouched.

## 12. Open questions
1. Deleting a sold effect: owners lose it without refund (planned) or get coins back?
2. Approved-effect author reward (none planned).
3. Whitelist of vanilla particles and ~8 sounds: proposed in code, to be confirmed visually.
