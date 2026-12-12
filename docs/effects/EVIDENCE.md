# Effects evidence (branch effects, merged with bingo-k 98d4f67)

Rig: scratch server `:runServer` (full MiniHub, port 25731, whitelist) + two dev clients (`Tester` op, `Tester2` non-op) with `devcheck/FxCheck.java`
(not part of the build; copy into hud and add as a client entrypoint). Data layer: `devcheck/EffectCheck.java` (23 checks, all OK, `EffectCheck.out`).

Verified live:
- Spike: custom `SingleQuadParticle` with a `Layer` pointing at a `DynamicTexture` renders (shots/d03-aura-front.png). Option A of the plan works.
- Admin tab «Эффекты» inside AdminPanel (AdminUi controls, no unsaved bar for it): shots/b01-effects-empty.png.
- Editor: draw, save (server wrote effects/c_*.json + .png, manifest reached the client): shots/c02-editor-drawn.png.
- Shop card list and «Нарисовать»: shots/d01-shop.png. Buy (lobby) -> "Tester купил «Новый эффект»", aura on, 6 particles.
- Texture sync: second client with an empty cache downloaded the texture and drew the first player's aura: shots/e01-c2-sees-tester-aura.png.
- Try-on by packet: tryOn state set, aura on for the viewer, expires by itself.
- Submit by non-op: stored in pending/; second submit refused ("через 10 минут"); non-op `adm DELETE` ignored (operator only).
- Approve: author got the effect free ("одобрен и уже у тебя в коллекции"), equipped it. Delete: files removed, manifest 3 effects, the aura is gone.
- Submit away from the lobby refused ("можно в лобби"). Export wrote effects-export/*.mhfx.json; import of that file restored the drawing: shots/g02-import.png.
Not driven live: BUY refused outside the lobby (server check `area == LOBBY` is in code, shop only lists effects in the lobby), the vanilla-particle quick effect, PNG import.
