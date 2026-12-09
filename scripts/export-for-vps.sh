#!/usr/bin/env bash
# Exports the local database + uploaded images for migration to the VPS. Output: data/export/ (git-ignored).
# Image URLs are rewritten from the local gateway address to the host-independent /uploads/ path.
# Nothing is deleted locally. Passwords are read from .env inside the container, never printed.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=data/export; mkdir -p "$OUT"
docker exec backend-mysql-1 sh -c 'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --no-create-db --databases ak_auth ak_content ak_engagement ak_social 2>/dev/null' \
  | sed -e 's#http://localhost:9080/api/v1/files/#/uploads/#g' -e 's#http:\/\/localhost:9080\/api\/v1\/files\/#\/uploads\/#g' \
  | gzip > "$OUT/db.sql.gz"
tar -czf "$OUT/uploads.tar.gz" -C data uploads
ls -la "$OUT"
echo "remaining localhost references: $(gzip -dc "$OUT/db.sql.gz" | grep -o 'localhost:9080' | wc -l)"
