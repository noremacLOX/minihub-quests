#!/bin/bash
set -e
cd "/c/Users/<user>/AppData/Local/Temp/claude/s/026622115369/scratchpad/t"
J=/c/Users/<user>/AppData/Roaming/PrismLauncher/java/java-runtime-epsilon/bin
rm -rf out && mkdir -p out
CP="$(cat cp.txt);C:/Users/<user>/.codex/visualizations/2026/11/21/01a1fe88-6a26-75f2-9194-b4350cc4a889/event-templates/games/quests/.claude/worktrees/bingo-admin/build/classes/java/main"
$J/javac -proc:none -encoding UTF-8 --release 25 -nowarn -d out -cp "$CP" BingoAdminCheck.java 2>&1 | grep -v "^Note" || true
cat > out/fabric.mod.json <<'JSON'
{"schemaVersion":1,"id":"bingo_admin_check","version":"1.0.0","name":"bingo admin check","environment":"server","entrypoints":{"server":["dev.minihub.quests.BingoAdminCheck"]},"depends":{"minihub_quests":"*"}}
JSON
(cd out && $J/jar cf ../bingo-admin-check.jar .)
cp bingo-admin-check.jar "C:/Users/<user>/.codex/visualizations/2026/11/21/01a1fe88-6a26-75f2-9194-b4350cc4a889/event-templates/games/quests/.claude/worktrees/bingo-admin/run/mods/"
echo built
