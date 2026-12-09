#!/usr/bin/env bash
# Renders the Nginx site from deploy/domains.env. Usage: sudo deploy/scripts/nginx-render.sh [--http-only]
set -euo pipefail
DIR="$(cd "$(dirname "$0")/.." && pwd)"
set -a; . "$DIR/domains.env"; set +a
install -d /etc/nginx/snippets /var/www/certbot
sed "s/__CERT_NAME__/${CERT_NAME}/" "$DIR/nginx/my-website-common.conf" > /etc/nginx/snippets/my-website-common.conf
cp "$DIR/nginx/my-website-security.conf" "$DIR/nginx/my-website-proxy.conf" /etc/nginx/snippets/
if [[ "${1:-}" == "--http-only" || ! -f "/etc/letsencrypt/live/${CERT_NAME}/fullchain.pem" ]]; then
  # Before the certificate exists: only the ACME challenge server.
  cat > /etc/nginx/sites-available/my-website.conf <<CONF
server {
    listen 80; listen [::]:80;
    server_name ${SITE_HOST} www.${SITE_HOST} ${ADMIN_HOST} ${API_HOST};
    server_tokens off;
    location /.well-known/acme-challenge/ { root /var/www/certbot; }
    location / { return 503; }
}
CONF
else
  envsubst '${SITE_HOST} ${ADMIN_HOST} ${API_HOST}' < "$DIR/nginx/my-website.conf.template" > /etc/nginx/sites-available/my-website.conf
fi
ln -sf /etc/nginx/sites-available/my-website.conf /etc/nginx/sites-enabled/my-website.conf
rm -f /etc/nginx/sites-enabled/default
nginx -t
systemctl reload nginx
echo "nginx rendered for ${SITE_HOST}, ${ADMIN_HOST}, ${API_HOST}"
