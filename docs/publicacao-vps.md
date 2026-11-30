# Publicação do Terra Nexo em uma VPS

Guia para colocar o portal e o painel no ar em um servidor próprio, com acesso
público seguro. Arquivos envolvidos:

| Arquivo | Função |
|---|---|
| `docker-compose.prod.yml` | Pilha de produção: PostgreSQL, backend, frontend e Caddy |
| `deploy/Caddyfile` | HTTPS automático, login do painel, cabeçalhos de segurança, bloqueio de rotas internas |
| `deploy/.env.prod.example` | Modelo das variáveis secretas (vira `.env` na VPS) |
| `deploy/preparar-vps.sh` | Endurecimento do Ubuntu: usuário, SSH, firewall, Docker, fail2ban, swap |
| `deploy/fail2ban/` | Bloqueio automático de força bruta (SSH e login do painel) |
| `deploy/backup.sh` / `deploy/restaurar-backup.sh` | Backup e restauração do banco + fotos/vídeos |
| `deploy/atualizar.sh` | Publica nova versão: backup → `git pull` → rebuild → checagem de saúde |
| `backend/src/main/resources/application-prod.yml` | Perfil `prod` do Spring (sem Swagger, actuator restrito, limite anti-spam) |

---

## 1. Requisitos

### 1.1 Servidor (VPS)

| Item | Mínimo | Recomendado |
|---|---|---|
| Sistema | Ubuntu 24.04 LTS (64 bits) | idem |
| CPU | 2 vCPU | 2–4 vCPU |
| Memória | 2 GB (+ 2 GB de swap, criado pelo script) | 4 GB |
| Disco | 40 GB SSD | 80 GB SSD — vídeos ocupam espaço (até 80 MB cada) |
| Rede | IPv4 público fixo | IPv4 + IPv6 |
| Região | — | Brasil (São Paulo): menor latência e dados no país (LGPD) |

Os limites de memória por serviço somam ~2,2 GB (`db` 512 MB, `backend` 768 MB,
`frontend` 384 MB, Caddy sem limite). Com 2 GB a pilha roda, mas o **build** das
imagens na própria VPS fica lento — 4 GB é o confortável.

Provedores que atendem: Hostinger, Contabo, Hetzner, DigitalOcean, Vultr, Magalu Cloud, Locaweb.

### 1.2 Domínio e DNS

- Domínio registrado (ex.: `terranexo.com.br` no Registro.br).
- Registros DNS apontando para o IP da VPS **antes** da primeira subida (o Let's Encrypt valida pelo DNS):
  - `A` → `@` (raiz) → IP da VPS
  - `A` → `www` → IP da VPS
  - `AAAA` para os dois, se a VPS tiver IPv6
- Portas **80** e **443** liberadas também no firewall do painel do provedor (alguns têm firewall próprio além do UFW).

### 1.3 Acessos e contas

- Par de chaves SSH no seu computador (`ssh-keygen -t ed25519`); a chave **pública** vai para a VPS.
- E-mail válido para avisos do Let's Encrypt.
- Senha forte para o painel (mínimo 16 caracteres; use um gerenciador de senhas).
- Acesso ao repositório GitHub a partir da VPS (público: `git clone` direto; privado: *deploy key* somente leitura).
- Destino externo para backups (Google Drive, Backblaze B2, S3…) via `rclone` — backup só na própria VPS não protege contra perda do servidor.

### 1.4 Software (instalado pelo `preparar-vps.sh`)

Docker Engine + Compose v2 (repositório oficial), UFW, fail2ban, unattended-upgrades, git.
Imagens usadas: `postgres:16-alpine`, `caddy:2.10-alpine`, `eclipse-temurin:21-jre-alpine`, `node:22-alpine`, `maven:3.9-eclipse-temurin-21` (build).

---

## 2. Passo a passo

### 2.1 Preparar o servidor (uma vez)

No seu computador:

```bash
ssh root@IP_DA_VPS
```

Na VPS (como root):

```bash
apt-get update && apt-get install -y git
git clone https://github.com/Luizmedeiros17/terra-nexo.git /root/terra-nexo
less /root/terra-nexo/deploy/preparar-vps.sh        # leia antes de executar
bash /root/terra-nexo/deploy/preparar-vps.sh deploy "ssh-ed25519 AAAA...sua-chave-publica"
```

**Antes de fechar a sessão de root**, abra outro terminal e confirme que entra com a chave:
`ssh deploy@IP_DA_VPS`. O script desliga login por senha e login de root.

### 2.2 Configurar e subir a aplicação

Como `deploy`:

```bash
git clone https://github.com/Luizmedeiros17/terra-nexo.git ~/terra-nexo
cd ~/terra-nexo
git checkout master            # ou o branch a publicar

cp deploy/.env.prod.example .env
chmod 600 .env
openssl rand -base64 32        # use como TERRANEXO_DB_PASSWORD
docker run --rm -it caddy:2.10-alpine caddy hash-password   # gera ADMIN_SENHA_HASH
nano .env                      # preencha DOMINIO, ACME_EMAIL, senhas e hash (hash entre aspas simples)

docker compose -f docker-compose.prod.yml up -d --build
docker compose -f docker-compose.prod.yml ps        # todos "healthy"/"running"
```

Em 1–2 minutos o Caddy obtém o certificado. Acesse:
- `https://SEU_DOMINIO` → portal
- `https://SEU_DOMINIO/admin` → o navegador pede usuário e senha

### 2.3 Backups automáticos

```bash
crontab -e
# backup diário às 3h:
0 3 * * * cd /home/deploy/terra-nexo && bash deploy/backup.sh >> /home/deploy/backup.log 2>&1
```

Configure o envio para fora da VPS (exemplo com rclone já configurado como `remoto:`):

```bash
30 3 * * * rclone sync /home/deploy/terra-nexo/deploy/backups remoto:terranexo-backups
```

Restaurar: `bash deploy/restaurar-backup.sh deploy/backups/AAAA-MM-DD_HHMM`.

### 2.4 Atualizar para uma nova versão

```bash
cd ~/terra-nexo && bash deploy/atualizar.sh master
```

---

## 3. Segurança para acesso público

### 3.1 Implementado e testado

| Camada | Controle |
|---|---|
| Transporte | HTTPS obrigatório (Let's Encrypt, renovação automática); HTTP → HTTPS (308); `www` → domínio principal; HSTS de 1 ano |
| Painel administrativo | `/admin` e `/api/v1/admin/**` exigem usuário e senha (hash bcrypt) no Caddy — visitante recebe 401 nas telas **e** na API |
| Força bruta | fail2ban bloqueia o IP após 8 senhas erradas em 10 min (1 h de bloqueio) no painel e 5 tentativas no SSH; bloqueio na cadeia `DOCKER-USER` (a única que tem efeito sobre portas publicadas pelo Docker) |
| Exposição de serviços | Somente o Caddy publica portas (80/443). PostgreSQL, backend e frontend ficam só na rede interna do Docker |
| Rotas internas | Swagger (`/docs`), OpenAPI (`/api-docs`, `/v3/api-docs`) e actuator retornam 404 mesmo para o administrador |
| Navegador | CSP restritiva (só recursos próprios + Google Fonts, Unsplash, ViaCEP), `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`; cabeçalho `Server` removido |
| Spam | Formulários públicos (`POST /api/v1/public/**`): máx. 10 envios por IP a cada 10 min → HTTP 429 |
| Erros | Respostas de erro sem stack trace nem detalhes internos |
| Segredos | Senhas só no `.env` (permissão 600, fora do git); o compose **se recusa a subir** se faltar alguma |
| Servidor | SSH só por chave, sem root, `MaxAuthTries 3`; UFW nega tudo exceto 22/80/443; atualizações de segurança automáticas |
| Containers | Backend e frontend rodam como usuário sem privilégios; limites de memória; rotação de logs |
| Dados | Backup diário (banco + mídias) com checagem SHA-256 e retenção de 14 dias; restauração testada |

**Validação local (30/11/2026):** a pilha de produção foi executada com `DOMINIO=localhost` (certificado
local do Caddy) e verificada: redirecionamento HTTP→HTTPS, cabeçalhos, 401 sem login/senha errada e 200 com
login, 404 nas rotas internas, nenhuma porta interna publicada, limite anti-spam (10× 201, depois 429),
navegação completa de portal e painel no Chromium **sem nenhuma violação de CSP ou erro de console**, cadastro
de imóvel com foto e vídeo pelo Caddy, backup → exclusão → restauração com dados e arquivos de volta. O
filtro do fail2ban foi conferido contra o log real do Caddy com uma reimplementação da expressão em Python
(4 de 4 tentativas com senha errada reconhecidas, nenhum falso positivo) — **o `fail2ban-regex` oficial não
foi executado**; confirme na VPS com:
`sudo fail2ban-regex /var/log/caddy/acesso.log /etc/fail2ban/filter.d/terranexo-caddy-auth.conf`.

### 3.2 Pendências e recomendações (antes ou logo após o lançamento)

1. **Repositório público com dados pessoais** — o GitHub `terra-nexo` está **público** e a carga inicial
   (`BrokerSeed.java`) contém e-mail e telefone pessoais. Recomendo tornar o repositório **privado**
   (Settings → General → Danger Zone → Change visibility) e usar *deploy key* na VPS.
2. **Dados de demonstração** — corretores fictícios, imóveis de exemplo com fotos do Unsplash e 77 parceiros
   de prospecção. Para o lançamento real, use `TERRANEXO_CARGA_INICIAL=false` e cadastre os dados reais.
3. **Login individual no painel** — o acesso atual é **uma credencial única** (adequado para um
   administrador). Para mais de um usuário (corretores com login próprio, perfis, registro de quem alterou o
   quê, "sair"), o próximo passo é o módulo de autenticação do backend (etapa 1 do MVP).
4. **Validação do conteúdo dos uploads** — o tipo do arquivo é conferido pelo *content-type* e pela extensão;
   recomenda-se também conferir a assinatura binária (magic bytes). O risco é mitigado por `nosniff` e pela
   CSP, mas vale implementar.
5. **Monitoramento** — cadastrar o domínio num serviço de *uptime* (ex.: UptimeRobot, gratuito) com alerta por
   e-mail/WhatsApp.
6. **LGPD** — revisar o texto da política de privacidade publicada (o consentimento do formulário referencia
   `politica-privacidade-v1`) e definir prazo de retenção dos leads.
7. **IP real atrás de NAT** — em VPS Linux o Docker preserva o IP do visitante. Se o provedor usar proxy/CDN
   na frente (ex.: Cloudflare), ajuste `trusted_proxies` no Caddy para o limite anti-spam e o fail2ban não
   enxergarem um único IP.

---

## 4. Operação do dia a dia

```bash
cd ~/terra-nexo
docker compose -f docker-compose.prod.yml ps                    # estado
docker compose -f docker-compose.prod.yml logs -f --tail=100 backend
sudo fail2ban-client status terranexo-painel                    # IPs bloqueados
sudo fail2ban-client set terranexo-painel unbanip 1.2.3.4       # desbloquear
docker compose -f docker-compose.prod.yml restart backend
```

Trocar a senha do painel: gere novo hash, edite `ADMIN_SENHA_HASH` no `.env` e rode
`docker compose -f docker-compose.prod.yml up -d caddy`.
