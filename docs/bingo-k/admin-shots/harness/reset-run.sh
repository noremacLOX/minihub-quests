#!/bin/bash
W="/c/Users/<user>/.codex/visualizations/2026/11/21/01a1fe88-6a26-75f2-9194-b4350cc4a889/event-templates/games/quests/.claude/worktrees/bingo-admin"
cd "$W/run"
rm -rf world config logs bingo-admin-check.log check-expected.txt usercache.json
mkdir -p world/datapacks/bingo-admin-test/data/minihub_test/yet-another-minecraft-bingo/objectives/challenge world/datapacks/bingo-admin-test/data/minihub_test/yet-another-minecraft-bingo/tierlists
cat > world/datapacks/bingo-admin-test/pack.mcmeta <<'J'
{"pack": {"min_format": 101.1, "max_format": 200, "description": "bingo-admin test pack"}}
J
cat > world/datapacks/bingo-admin-test/data/minihub_test/yet-another-minecraft-bingo/objectives/challenge/waves_300.json <<'J'
{
  "type": "stats",
  "display": {
    "item": "minecraft:iron_sword",
    "name": {"translate": "bingo.objective.challenge.waves_300", "fallback": "Survive 300 waves"}
  },
  "statType": "minecraft:custom",
  "statName": "minecraft:raid_win",
  "min": 300,
  "max": 300
}
J
cat > world/datapacks/bingo-admin-test/data/minihub_test/yet-another-minecraft-bingo/tierlists/challenge.tierlist.json <<'J'
{"replace": false, "S": ["minihub_test:challenge/waves_300"]}
J
echo reset done
