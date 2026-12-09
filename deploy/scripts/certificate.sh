#!/usr/bin/env bash
# Issues/expands one Let's Encrypt certificate for every host in domains.env, then renders the HTTPS config.
set -euo pipefail
DIR="$(cd "$(dirname "$0")/.." && pwd)"
set -a; . "$DIR/domains.env"; set +a
"$DIR/scripts/nginx-render.sh" --http-only
EMAIL_ARGS=(--register-unsafely-without-email); [[ -n "${CERT_EMAIL:-}" ]] && EMAIL_ARGS=(-m "$CERT_EMAIL")
certbot certonly --webroot -w /var/www/certbot --cert-name "$CERT_NAME" --non-interactive --agree-tos "${EMAIL_ARGS[@]}" \
  --expand -d "$SITE_HOST" -d "www.$SITE_HOST" -d "$ADMIN_HOST" -d "$API_HOST"
"$DIR/scripts/nginx-render.sh"
# Reload Nginx after automatic renewals
install -d /etc/letsencrypt/renewal-hooks/deploy
printf '#!/bin/sh\nsystemctl reload nginx\n' > /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh
chmod +x /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh
