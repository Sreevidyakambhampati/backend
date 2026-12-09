#!/usr/bin/env bash
set -euo pipefail
cat > /etc/cron.d/my-website <<'C'
SHELL=/bin/bash
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
15 2 * * * root /opt/my-website/deploy/scripts/backup.sh >> /var/log/my-website-backup.log 2>&1
C
chmod 644 /etc/cron.d/my-website
echo "cron installed"
