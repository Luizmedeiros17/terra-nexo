#!/usr/bin/env bash
# Terra Nexo — backup do banco (pg_dump) e das fotos/vídeos (volume de mídias).
#
#   bash deploy/backup.sh                 # gera deploy/backups/AAAA-MM-DD_HHMM/
# Agendar diariamente às 3h (crontab -e do usuário de deploy):
#   0 3 * * * cd /home/deploy/terra-nexo && bash deploy/backup.sh >> /var/log/terranexo-backup.log 2>&1
#
# Mantém os últimos DIAS_RETENCAO dias. COPIE os backups para fora da VPS
# (ex.: rclone para Google Drive/S3/Backblaze) — backup só na própria VPS não
# protege contra perda do servidor.
set -euo pipefail
cd "$(dirname "$0")/.."

DIAS_RETENCAO="${DIAS_RETENCAO:-14}"
DESTINO="deploy/backups/$(date +%Y-%m-%d_%H%M)"
COMPOSE="${COMPOSE:-docker compose -f docker-compose.prod.yml}"
mkdir -p "$DESTINO"
chmod 700 deploy/backups

echo "[$(date -Is)] backup do banco…"
$COMPOSE exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d terranexo --format=custom' > "$DESTINO/banco.dump"

echo "[$(date -Is)] backup das mídias…"
$COMPOSE run --rm --no-deps --user root -v "$(pwd)/$DESTINO:/backup" --entrypoint sh backend \
  -c 'tar czf /backup/midias.tar.gz -C /var/lib/terranexo/midias .'

(cd "$DESTINO" && sha256sum banco.dump midias.tar.gz > SHA256SUMS)
find deploy/backups -mindepth 1 -maxdepth 1 -type d -mtime +"$DIAS_RETENCAO" -exec rm -rf {} +
echo "[$(date -Is)] ok: $DESTINO ($(du -sh "$DESTINO" | cut -f1))"
