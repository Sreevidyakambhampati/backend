#!/usr/bin/env bash
# Starts all five services from the built jars with variables from backend/.env.
# Usage: scripts/run-local.sh        (logs go to backend/data/logs/<service>.log)
set -euo pipefail
cd "$(dirname "$0")/.."
set -a; . ./.env; set +a
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"
if [ -x "/c/Program Files/Java/jdk-17/bin/java" ] && [ -z "${JAVA_HOME:-}" ]; then JAVA_BIN="/c/Program Files/Java/jdk-17/bin/java"; fi
JAVA_OPTS="${JAVA_OPTS:--Xmx256m -Xss512k -XX:+UseSerialGC -XX:MaxMetaspaceSize=192m -XX:ReservedCodeCacheSize=64m -XX:TieredStopAtLevel=1}"
mkdir -p data/logs data/uploads data/attachments
export UPLOAD_DIR="$PWD/data/uploads" ATTACHMENT_DIR="$PWD/data/attachments"
for s in auth-service content-service engagement-service social-service gateway-service; do
  # shellcheck disable=SC2086
  nohup "$JAVA_BIN" $JAVA_OPTS -jar "$s/target/$s-1.0.0.jar" > "data/logs/$s.log" 2>&1 &
  echo "$!" > "data/logs/$s.pid"
  echo "started $s (pid $!)"
  sleep "${STAGGER_SECONDS:-12}"
done
if [ "${1:-}" = "--wait" ]; then wait; fi
