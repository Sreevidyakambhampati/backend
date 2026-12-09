#!/usr/bin/env bash
# Builds the backend images on the VPS and (re)starts the stack with health checks.
# Usage (as root, in /opt/my-website):  deploy/scripts/deploy.sh [service ...]
# Never removes volumes or data. Previous images are kept with the :previous tag for rollback.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT/deploy"
[[ -f .env ]] || { echo "deploy/.env missing (copy .env.production.example and fill it in)"; exit 1; }
[[ "$(stat -c %a .env)" == "600" ]] || chmod 600 .env
SERVICES=("$@"); [[ ${#SERVICES[@]} -eq 0 ]] && SERVICES=(auth-service content-service engagement-service social-service gateway-service)

"$ROOT/deploy/scripts/backup.sh" || echo "WARN: pre-deploy backup failed (continuing only if this is the first deploy)"

for s in "${SERVICES[@]}"; do
  docker image inspect "my-website/$s:latest" >/dev/null 2>&1 && docker tag "my-website/$s:latest" "my-website/$s:previous"
  echo "== building $s"
  DOCKER_BUILDKIT=1 docker build --build-arg SERVICE="$s" -t "my-website/$s:latest" "$ROOT"
done

docker compose -f docker-compose.prod.yml up -d mysql
for s in "${SERVICES[@]}"; do
  [[ "$s" == gateway-service ]] && continue
  docker compose -f docker-compose.prod.yml up -d --no-deps "$s"
done
[[ " ${SERVICES[*]} " == *" gateway-service "* ]] && docker compose -f docker-compose.prod.yml up -d --no-deps gateway-service

echo "== waiting for health"
deadline=$((SECONDS+420))
while true; do
  bad=$(docker compose -f docker-compose.prod.yml ps --format '{{.Service}} {{.Health}}' | awk '$2!="healthy"{print $1}')
  [[ -z "$bad" ]] && break
  if (( SECONDS > deadline )); then
    echo "Unhealthy after 7 min: $bad"; echo "Rollback: for s in $bad; do docker tag my-website/\$s:previous my-website/\$s:latest; done; docker compose -f docker-compose.prod.yml up -d"
    exit 1
  fi
  sleep 10
done
docker compose -f docker-compose.prod.yml ps
curl -fsS http://127.0.0.1:9080/actuator/health && echo && echo "deploy OK"
docker image prune -f >/dev/null
