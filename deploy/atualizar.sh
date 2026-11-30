#!/usr/bin/env bash
# Terra Nexo — publica uma nova versão na VPS: backup → git pull → rebuild → saúde.
#   bash deploy/atualizar.sh [branch]      (padrão: master)
set -euo pipefail
cd "$(dirname "$0")/.."
BRANCH="${1:-master}"
COMPOSE="${COMPOSE:-docker compose -f docker-compose.prod.yml}"

bash deploy/backup.sh
git fetch origin
git checkout "$BRANCH"
git pull --ff-only origin "$BRANCH"
$COMPOSE build --pull
$COMPOSE up -d
$COMPOSE ps
echo "Aguardando o backend ficar saudável…"
for _ in $(seq 1 40); do
  if [ "$($COMPOSE ps --format '{{.Health}}' backend)" = "healthy" ]; then
    echo "Versão $(git rev-parse --short HEAD) no ar."
    docker image prune -f >/dev/null
    exit 0
  fi
  sleep 5
done
echo "ERRO: backend não ficou saudável. Veja: $COMPOSE logs --tail=200 backend"
exit 1
