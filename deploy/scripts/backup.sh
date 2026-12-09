#!/usr/bin/env bash
# Nightly backup: MySQL dump (all four schemas) + uploads + attachments. Keeps 14 days.
# Cron (installed by install-cron.sh): 15 2 * * * /opt/my-website/deploy/scripts/backup.sh
set -euo pipefail
DEST=/var/backups/my-website
KEEP_DAYS=${KEEP_DAYS:-14}
TS=$(date +%Y%m%d-%H%M%S)
cd "$(dirname "$0")/.."
umask 077
mkdir -p "$DEST"
if docker compose -f docker-compose.prod.yml ps --status running mysql | grep -q mysql; then
  docker compose -f docker-compose.prod.yml exec -T mysql sh -c \
    'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers --databases ak_auth ak_content ak_engagement ak_social' \
    | gzip > "$DEST/db-$TS.sql.gz"
  [[ $(stat -c %s "$DEST/db-$TS.sql.gz") -gt 1000 ]] || { echo "dump too small"; exit 1; }
fi
tar -czf "$DEST/files-$TS.tar.gz" -C / var/www/my-website/uploads var/lib/my-website/attachments
find "$DEST" -type f -mtime +"$KEEP_DAYS" -delete
echo "backup $TS done: $(du -sh "$DEST" | cut -f1) total"
