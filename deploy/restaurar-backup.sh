#!/usr/bin/env bash
# Terra Nexo — restaura um backup gerado por deploy/backup.sh.
#   bash deploy/restaurar-backup.sh deploy/backups/2026-12-01_0300
# ATENÇÃO: substitui TODO o conteúdo atual do banco e das mídias.
set -euo pipefail
cd "$(dirname "$0")/.."
ORIGEM="${1:?informe a pasta do backup}"
COMPOSE="${COMPOSE:-docker compose -f docker-compose.prod.yml}"

(cd "$ORIGEM" && sha256sum -c SHA256SUMS)
read -r -p "Isto APAGA os dados atuais e restaura $ORIGEM. Digite RESTAURAR para continuar: " ok
[ "$ok" = "RESTAURAR" ] || { echo "Cancelado."; exit 1; }

$COMPOSE stop backend frontend
$COMPOSE exec -T db sh -c 'pg_restore -U "$POSTGRES_USER" -d terranexo --clean --if-exists --no-owner' < "$ORIGEM/banco.dump"
$COMPOSE run --rm --no-deps --user root -v "$(pwd)/$ORIGEM:/backup:ro" --entrypoint sh backend \
  -c 'rm -rf /var/lib/terranexo/midias/* && tar xzf /backup/midias.tar.gz -C /var/lib/terranexo/midias'
$COMPOSE up -d
echo "Restaurado a partir de $ORIGEM."
