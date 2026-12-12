#!/bin/bash
set -e
cd "$(dirname "$0")"
W="/c/Users/<user>/.codex/visualizations/2026/11/21/01a1fe88-6a26-75f2-9194-b4350cc4a889/event-templates/games/quests/.claude/worktrees/bingo-admin"
J=/c/Users/<user>/AppData/Roaming/PrismLauncher/java/java-runtime-epsilon/bin
rm -rf outc && mkdir -p outc
"$J/javac" -proc:none -encoding UTF-8 --release 25 -nowarn -d outc -cp "$(cat hudcp.txt);$W/hud/build/classes/java/main" AdminShots.java 2>&1 | grep -v "^Note\|Hinweis" || true
cat > outc/fabric.mod.json <<'JSON'
{"schemaVersion":1,"id":"admin_shots","version":"1.0.0","name":"admin shots","environment":"client","entrypoints":{"client":["dev.minihub.questshud.AdminShots"]}}
JSON
(cd outc && "$J/jar" cf ../admin-shots.jar .)
mkdir -p "$W/hud/run/mods"
cp admin-shots.jar "$W/hud/run/mods/"
echo built
