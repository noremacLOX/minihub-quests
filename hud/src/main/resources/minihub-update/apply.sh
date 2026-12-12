#!/bin/sh
# MiniHub updater (Linux/macOS): wait for the game to exit, swap the jars, start the game again.
# args: pid mods_dir old_jars(|) new_jars(|) relaunch_file
PID="$1"; MODS="$2"; OLDS="$3"; NEWS="$4"; RELAUNCH="$5"
HERE=$(cd "$(dirname "$0")" && pwd)
LOG="$HERE/update.log"
log() { echo "$(date +%FT%T) $*" >> "$LOG"; }
n=0
while kill -0 "$PID" 2>/dev/null; do
  n=$((n+1)); [ "$n" -gt 240 ] && { log "game did not exit, abort"; exit 1; }
  sleep 0.5
done
sleep 1
OLD_LIST=$(printf '%s' "$OLDS" | tr '|' '\n')
i=0
printf '%s' "$NEWS" | tr '|' '\n' | while IFS= read -r new; do
  i=$((i+1))
  old=$(printf '%s\n' "$OLD_LIST" | sed -n "${i}p")
  case "$new" in "$HERE"/*.jar) ;; *) log "skip new $new"; continue;; esac
  if [ -n "$old" ]; then
    case "$old" in "$MODS"/*.jar) ;; *) log "skip old $old"; continue;; esac
    rm -f "$old" || { log "cannot delete $old"; continue; }
  fi
  mv -f "$new" "$MODS/$(basename "$new")" && log "updated $old -> $new"
done
if [ -f "$RELAUNCH" ]; then
  DIR=$(sed -n 1p "$RELAUNCH"); EXE=$(sed -n 2p "$RELAUNCH")
  cd "$DIR" || exit 0
  set --
  while IFS= read -r line; do set -- "$@" "$line"; done <<EOA
$(sed -n '3,$p' "$RELAUNCH")
EOA
  rm -f "$RELAUNCH" # holds the session token
  nohup "$EXE" "$@" >/dev/null 2>&1 &
  log "relaunch started"
fi
