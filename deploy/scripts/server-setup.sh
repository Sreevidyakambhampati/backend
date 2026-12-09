#!/usr/bin/env bash
# One-time VPS preparation (Ubuntu 22.04/24.04). Idempotent: safe to run again. Run as root.
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y ca-certificates curl gnupg nginx certbot gettext-base ufw fail2ban unattended-upgrades rsync

# Docker Engine + compose plugin (official repository)
if ! command -v docker >/dev/null; then
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  . /etc/os-release
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME} stable" > /etc/apt/sources.list.d/docker.list
  apt-get update -y
  apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
systemctl enable --now docker nginx

# Docker daemon: bounded logs
if [[ ! -f /etc/docker/daemon.json ]]; then
  echo '{ "log-driver": "json-file", "log-opts": { "max-size": "10m", "max-file": "5" } }' > /etc/docker/daemon.json
  systemctl restart docker
fi

# Swap (2 GB) as a safety net for builds
if ! swapon --show | grep -q .; then
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  sysctl -w vm.swappiness=10 && echo 'vm.swappiness=10' > /etc/sysctl.d/99-swappiness.conf
fi

# Firewall: SSH + web only. Docker publishes the gateway on 127.0.0.1 only, so it is not reachable from outside.
ufw default deny incoming
ufw default allow outgoing
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable

# fail2ban for SSH
cat > /etc/fail2ban/jail.d/sshd.local <<'J'
[sshd]
enabled = true
maxretry = 5
bantime = 1h
J
systemctl enable --now fail2ban && systemctl restart fail2ban

# Automatic security updates
dpkg-reconfigure -f noninteractive unattended-upgrades

# Persistent data (outside containers). Containers run as uid 10001.
install -d -m 755 /var/www/my-website /var/www/my-website/user /var/www/my-website/admin
install -d -m 755 -o 10001 -g 10001 /var/www/my-website/uploads
install -d -m 700 -o 10001 -g 10001 /var/lib/my-website/attachments
install -d -m 700 /var/backups/my-website /opt/my-website
docker volume inspect my-website-mysql-data >/dev/null 2>&1 || docker volume create my-website-mysql-data
echo "server-setup complete"
