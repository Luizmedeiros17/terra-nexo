#!/usr/bin/env bash
# Terra Nexo — preparação de uma VPS Ubuntu 24.04 LTS (executar UMA vez, como root).
#
#   curl -fsSL https://raw.githubusercontent.com/<usuario>/terra-nexo/<branch>/deploy/preparar-vps.sh -o preparar-vps.sh
#   less preparar-vps.sh          # leia antes de executar
#   sudo bash preparar-vps.sh <usuario-de-deploy> "<chave-publica-ssh>"
#
# O que faz:
#   1. Atualiza o sistema e liga atualizações automáticas de segurança.
#   2. Cria o usuário de deploy (sudo + docker) com login só por chave SSH.
#   3. Endurece o SSH: sem login de root, sem senha (só depois de confirmar a chave).
#   4. Firewall UFW: libera apenas SSH, HTTP e HTTPS.
#   5. Instala Docker Engine + Compose (repositório oficial).
#   6. Instala fail2ban com proteção para SSH e para o login do painel (Caddy).
#   7. Cria swap de 2GB (VPS pequenas) e o diretório de logs do Caddy.
set -euo pipefail

USUARIO="${1:?informe o usuário de deploy. Ex.: sudo bash preparar-vps.sh deploy \"ssh-ed25519 AAAA...\"}"
CHAVE_SSH="${2:?informe a chave pública SSH entre aspas}"
REPO_DIR="$(cd "$(dirname "$0")" && pwd)"

[ "$(id -u)" -eq 0 ] || { echo "Execute como root (sudo)."; exit 1; }
grep -q 'Ubuntu' /etc/os-release || echo "AVISO: script testado para Ubuntu 24.04; continue por sua conta."

echo "==> 1. Sistema e atualizações automáticas"
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get upgrade -y
apt-get install -y ca-certificates curl gnupg ufw fail2ban unattended-upgrades git
dpkg-reconfigure -f noninteractive unattended-upgrades
timedatectl set-timezone America/Sao_Paulo

echo "==> 2. Usuário de deploy: $USUARIO"
if ! id "$USUARIO" >/dev/null 2>&1; then
  adduser --disabled-password --gecos "" "$USUARIO"
fi
usermod -aG sudo "$USUARIO"
install -d -m 700 -o "$USUARIO" -g "$USUARIO" "/home/$USUARIO/.ssh"
touch "/home/$USUARIO/.ssh/authorized_keys"
grep -qxF "$CHAVE_SSH" "/home/$USUARIO/.ssh/authorized_keys" || echo "$CHAVE_SSH" >> "/home/$USUARIO/.ssh/authorized_keys"
chown "$USUARIO:$USUARIO" "/home/$USUARIO/.ssh/authorized_keys"
chmod 600 "/home/$USUARIO/.ssh/authorized_keys"

echo "==> 3. SSH: só chave, sem root"
cat > /etc/ssh/sshd_config.d/99-terranexo.conf <<'SSH'
PermitRootLogin no
PasswordAuthentication no
KbdInteractiveAuthentication no
PubkeyAuthentication yes
MaxAuthTries 3
LoginGraceTime 30
X11Forwarding no
SSH
sshd -t
systemctl reload ssh || systemctl reload sshd

echo "==> 4. Firewall (UFW): SSH, HTTP e HTTPS"
ufw default deny incoming
ufw default allow outgoing
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw allow 443/udp
ufw --force enable

echo "==> 5. Docker Engine + Compose"
if ! command -v docker >/dev/null 2>&1; then
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update -y
  apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
usermod -aG docker "$USUARIO"
# Logs dos containers com rotação (evita encher o disco).
cat > /etc/docker/daemon.json <<'DOCKER'
{ "log-driver": "json-file", "log-opts": { "max-size": "20m", "max-file": "5" }, "live-restore": true }
DOCKER
systemctl restart docker

echo "==> 6. fail2ban (SSH + login do painel)"
install -d -m 755 /var/log/caddy
touch /var/log/caddy/acesso.log
if [ -d "$REPO_DIR/fail2ban" ]; then
  cp "$REPO_DIR/fail2ban/filter.d/"*.conf /etc/fail2ban/filter.d/
  cp "$REPO_DIR/fail2ban/jail.d/"*.conf /etc/fail2ban/jail.d/
fi
systemctl enable --now fail2ban
systemctl restart fail2ban

echo "==> 7. Swap de 2GB (se ainda não houver)"
if ! swapon --show | grep -q .; then
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

cat <<FIM

Pronto. Próximos passos (como $USUARIO, em OUTRO terminal, ANTES de fechar esta sessão):
  ssh $USUARIO@<ip-da-vps>                 # confirme que o login por chave funciona
  git clone https://github.com/<usuario>/terra-nexo.git && cd terra-nexo
  cp deploy/.env.prod.example .env && chmod 600 .env && nano .env
  docker compose -f docker-compose.prod.yml up -d --build
Detalhes: docs/publicacao-vps.md
FIM
