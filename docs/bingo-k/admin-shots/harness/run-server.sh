#!/bin/bash
# usage: run-server.sh <mode> <logfile>
W="/c/Users/<user>/.codex/visualizations/2026/11/21/01a1fe88-6a26-75f2-9194-b4350cc4a889/event-templates/games/quests/.claude/worktrees/bingo-admin"
cd "$W"
export JAVA_HOME='C:\Users\<user>\AppData\Roaming\PrismLauncher\java\java-runtime-epsilon'
printf '%s' "$1" > run/check-mode.txt
./gradlew.bat runServer --offline > "$2" 2>&1
cp run/bingo-admin-check.log "${2%.log}-check.log" 2>/dev/null
