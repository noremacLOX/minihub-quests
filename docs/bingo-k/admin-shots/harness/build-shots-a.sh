#!/bin/bash
set -e
cd "$(dirname "$0")"
W="/c/Users/<user>/.codex/visualizations/2026/11/21/01a1fe88-6a26-75f2-9194-b4350cc4a889/event-templates/games/quests/.claude/worktrees/bingo-admin"
J=/c/Users/<user>/AppData/Roaming/PrismLauncher/java/java-runtime-epsilon/bin
T=/c/Users/<user>/AppData/Local/Temp/claude/s/026622115369/scratchpad/t
rm -rf outa && mkdir -p outa
"$J/javac" -proc:none -encoding UTF-8 --release 25 -nowarn -d outa -cp "$(cat $T/hudcp.txt);$W/hud/build/classes/java/main" AdminShotsA.java 2>&1 | grep -v "^Note\|Hinweis" || true
cat > outa/fabric.mod.json <<'JSON'
{"schemaVersion":1,"id":"admin_shots_a","version":"1.0.0","name":"admin shots a","environment":"client","entrypoints":{"client":["dev.minihub.questshud.AdminShotsA"]}}
JSON
(cd outa && "$J/jar" cf ../admin-shots-a.jar .)
mkdir -p "$W/hud/run/mods"
rm -f "$W/hud/run/mods/admin-shots.jar"
cp admin-shots-a.jar "$W/hud/run/mods/"
echo built
