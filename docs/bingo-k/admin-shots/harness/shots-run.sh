#!/bin/bash
T=/c/Users/<user>/AppData/Local/Temp/claude/s/026622115369/scratchpad/t
W="/c/Users/<user>/.codex/visualizations/2026/11/21/01a1fe88-6a26-75f2-9194-b4350cc4a889/event-templates/games/quests/.claude/worktrees/bingo-admin"
powershell.exe -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='java.exe'\" | Where-Object { \$_.CommandLine -match 'fabric.dli.config' -and \$_.CommandLine -match 'bingo-admin' } | ForEach-Object { Stop-Process -Id \$_.ProcessId -Force }"
sleep 3
cd $T && ./reset-run.sh >/dev/null
mkdir -p $W/run/config/minihub-quests
cp $T/admin-shots.json $W/run/config/minihub-quests/admin.json
./build-check.sh >/dev/null 2>&1
(./run-server.sh idle $T/server-idle.log >/dev/null 2>&1 &)
until grep -q "Done (" $T/server-idle.log 2>/dev/null; do sleep 3; done
cd $W && rm -rf hud/run/screenshots hud/run/admin-shots.log
export JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=C:/Users/<user>/AppData/Local/Temp/claude/s/026622115369/scratchpad/t/jtmp"
export JAVA_HOME='C:\Users\<user>\AppData\Roaming\PrismLauncher\java\java-runtime-epsilon'
./gradlew.bat :hud:runClient --offline --args="--username AdminShot --quickPlayMultiplayer localhost:25582" > $T/client.log 2>&1
powershell.exe -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='java.exe'\" | Where-Object { \$_.CommandLine -match 'fabric.dli.config' -and \$_.CommandLine -match 'bingo-admin' } | ForEach-Object { Stop-Process -Id \$_.ProcessId -Force }"
echo SHOTS-FINISHED
