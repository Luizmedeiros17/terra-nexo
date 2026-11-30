-- =====================================================================
-- Terra Nexo — schema relacional (PostgreSQL), versão 1.
--
-- Princípios adotados (3ª forma normal):
--   * 1FN: nenhum atributo multivalorado — listas e conjuntos do domínio
--     (características, mídias, culturas, especialidades, contatos...) viram
--     tabelas filhas com chave composta (pai, posicao).
--   * 2FN: tabelas filhas com chave composta só guardam atributos que
--     dependem da chave inteira.
--   * 3FN: nada depende transitivamente de não-chave — o município (nome+UF)
--     é entidade própria; o nome do corretor de um imóvel vem por JOIN, não é
--     copiado; a área total em m² é coluna GERADA a partir do valor informado
--     e da unidade (não pode divergir).
--   * Relacionamentos são chaves estrangeiras reais (antes eram textos soltos:
--     corretorSlug, imovelCodigo, lista de códigos do proprietário).
--   * Identificadores sequenciais vêm de SEQUENCES (atômicas) — sem colisão
--     sob concorrência e sem reaproveitar o id de um registro excluído.
--   * Valores monetários em NUMERIC sem escala fixa: preserva exatamente o
--     valor informado (650000 continua 650000, não 650000.00).
-- =====================================================================

-- ---------------------------------------------------------------------
-- Referência: municípios (compartilhado por imóvel, proprietário e parceiro)
-- ---------------------------------------------------------------------
CREATE TABLE municipio (
    id    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nome  TEXT         NOT NULL CHECK (btrim(nome) <> ''),
    uf    CHAR(2)      NOT NULL CHECK (uf ~ '^[A-Z]{2}$')
);
-- Mesmo município não pode existir duas vezes com grafia de caixa diferente.
CREATE UNIQUE INDEX uq_municipio_nome_uf ON municipio (lower(nome), uf);

-- ---------------------------------------------------------------------
-- Corretores
-- ---------------------------------------------------------------------
CREATE SEQUENCE seq_corretor_id;

CREATE TABLE corretor (
    id             VARCHAR(20)  PRIMARY KEY,
    slug           VARCHAR(120) NOT NULL UNIQUE,
    nome           VARCHAR(150) NOT NULL,
    cargo          VARCHAR(120),
    creci          VARCHAR(60),
    foto           TEXT,
    bio            VARCHAR(2000),
    email          TEXT,
    telefone       TEXT,
    ativo          BOOLEAN      NOT NULL DEFAULT true,
    criado_em      TIMESTAMPTZ  NOT NULL,
    atualizado_em  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE corretor_especialidade (
    corretor_id    VARCHAR(20)  NOT NULL REFERENCES corretor (id) ON DELETE CASCADE,
    posicao        SMALLINT     NOT NULL,
    especialidade  TEXT NOT NULL,
    PRIMARY KEY (corretor_id, posicao)
);

CREATE TABLE corretor_regiao (
    corretor_id  VARCHAR(20)  NOT NULL REFERENCES corretor (id) ON DELETE CASCADE,
    posicao      SMALLINT     NOT NULL,
    regiao       TEXT NOT NULL,
    PRIMARY KEY (corretor_id, posicao)
);

-- ---------------------------------------------------------------------
-- Imóveis (raiz do agregado)
-- ---------------------------------------------------------------------
CREATE SEQUENCE seq_imovel_codigo_urbano START WITH 101;
CREATE SEQUENCE seq_imovel_codigo_rural  START WITH 201;

CREATE TABLE imovel (
    id                         VARCHAR(36)   PRIMARY KEY,
    codigo                     VARCHAR(20)   NOT NULL UNIQUE CHECK (codigo ~ '^(URB|RUR)-[0-9]{6}$'),
    slug                       VARCHAR(120)  NOT NULL UNIQUE,
    categoria                  VARCHAR(10)   NOT NULL CHECK (categoria IN ('URBANO', 'RURAL')),
    tipo                       TEXT   NOT NULL,
    finalidade                 VARCHAR(20)   NOT NULL
                               CHECK (finalidade IN ('VENDA', 'LOCACAO', 'VENDA_LOCACAO', 'ARRENDAMENTO')),
    situacao                   VARCHAR(20)   NOT NULL
                               CHECK (situacao IN ('RASCUNHO', 'AGUARDANDO_REVISAO', 'APROVADO', 'PUBLICADO',
                                                   'RESERVADO', 'EM_NEGOCIACAO', 'VENDIDO', 'ALUGADO',
                                                   'SUSPENSO', 'ARQUIVADO')),
    titulo                     VARCHAR(200)  NOT NULL,
    chamada                    VARCHAR(300)  NOT NULL DEFAULT '',
    descricao                  TEXT          NOT NULL DEFAULT '',

    -- valores
    preco                      NUMERIC CHECK (preco >= 0),
    condominio                 NUMERIC CHECK (condominio >= 0),
    iptu                       NUMERIC CHECK (iptu >= 0),
    arrendamento_por_hectare   NUMERIC CHECK (arrendamento_por_hectare >= 0),
    exibir_preco               BOOLEAN       NOT NULL DEFAULT true,
    texto_alternativo_preco    TEXT,

    -- áreas: o corretor informa valor + unidade; o total em m² é derivado
    area_unidade               VARCHAR(3)    NOT NULL CHECK (area_unidade IN ('m²', 'ha', 'alq')),
    area_valor_informado       DOUBLE PRECISION NOT NULL CHECK (area_valor_informado >= 0),
    area_total_m2              DOUBLE PRECISION GENERATED ALWAYS AS (
                                   area_valor_informado * CASE area_unidade
                                       WHEN 'ha'  THEN 10000.0::double precision
                                       WHEN 'alq' THEN 24200.0::double precision
                                       ELSE 1.0::double precision END) STORED,
    area_construida_m2         DOUBLE PRECISION CHECK (area_construida_m2 >= 0),
    area_terreno_m2            DOUBLE PRECISION CHECK (area_terreno_m2 >= 0),

    -- ambientes
    dormitorios                SMALLINT      NOT NULL DEFAULT 0 CHECK (dormitorios >= 0),
    suites                     SMALLINT      NOT NULL DEFAULT 0 CHECK (suites >= 0),
    banheiros                  SMALLINT      NOT NULL DEFAULT 0 CHECK (banheiros >= 0),
    vagas                      SMALLINT      NOT NULL DEFAULT 0 CHECK (vagas >= 0),

    -- endereço
    municipio_id               BIGINT        NOT NULL REFERENCES municipio (id),
    bairro                     TEXT,
    logradouro                 TEXT,
    numero                     TEXT,
    complemento                TEXT,
    cep                        VARCHAR(10),
    regiao_slug                TEXT,
    latitude                   DOUBLE PRECISION CHECK (latitude BETWEEN -90 AND 90),
    longitude                  DOUBLE PRECISION CHECK (longitude BETWEEN -180 AND 180),
    exposicao                  VARCHAR(20)   NOT NULL
                               CHECK (exposicao IN ('ENDERECO_COMPLETO', 'ENDERECO_PARCIAL',
                                                    'BAIRRO_MUNICIPIO', 'SOMENTE_MUNICIPIO')),

    -- corretor responsável (o nome vem por JOIN — nunca copiado)
    corretor_id                VARCHAR(20)   REFERENCES corretor (id) ON DELETE RESTRICT,

    destaque                   BOOLEAN       NOT NULL DEFAULT false,
    exclusivo                  BOOLEAN       NOT NULL DEFAULT false,
    lancamento                 BOOLEAN       NOT NULL DEFAULT false,
    oportunidade               BOOLEAN       NOT NULL DEFAULT false,
    aceita_permuta             BOOLEAN       NOT NULL DEFAULT false,
    aceita_financiamento       BOOLEAN       NOT NULL DEFAULT true,

    publicado_em               DATE          NOT NULL,
    atualizado_em              DATE          NOT NULL
);
CREATE INDEX ix_imovel_municipio ON imovel (municipio_id);
CREATE INDEX ix_imovel_corretor  ON imovel (corretor_id);
CREATE INDEX ix_imovel_situacao  ON imovel (situacao);

CREATE TABLE imovel_caracteristica (
    imovel_id       VARCHAR(36)  NOT NULL REFERENCES imovel (id) ON DELETE CASCADE,
    posicao         SMALLINT     NOT NULL,
    caracteristica  TEXT NOT NULL,
    PRIMARY KEY (imovel_id, posicao),
    UNIQUE (imovel_id, caracteristica)
);

CREATE TABLE imovel_midia (
    imovel_id           VARCHAR(36)  NOT NULL REFERENCES imovel (id) ON DELETE CASCADE,
    ordem               SMALLINT     NOT NULL CHECK (ordem >= 0),
    url                 TEXT NOT NULL,
    texto_alternativo   TEXT,
    capa                BOOLEAN      NOT NULL DEFAULT false,
    tipo                VARCHAR(10)  NOT NULL CHECK (tipo IN ('FOTO', 'VIDEO')),
    PRIMARY KEY (imovel_id, ordem),
    CHECK (NOT capa OR tipo = 'FOTO')
);
-- No máximo uma capa por imóvel.
CREATE UNIQUE INDEX uq_imovel_midia_capa ON imovel_midia (imovel_id) WHERE capa;

-- Extensão urbana (1:1 opcional)
CREATE TABLE imovel_urbano (
    imovel_id        VARCHAR(36)  PRIMARY KEY REFERENCES imovel (id) ON DELETE CASCADE,
    condominio_nome  TEXT,
    andar            INTEGER,
    ano_construcao   INTEGER,
    mobiliado        BOOLEAN NOT NULL DEFAULT false,
    aceita_animais   BOOLEAN NOT NULL DEFAULT false
);

CREATE TABLE imovel_urbano_transporte (
    imovel_id   VARCHAR(36)  NOT NULL REFERENCES imovel_urbano (imovel_id) ON DELETE CASCADE,
    posicao     SMALLINT     NOT NULL,
    transporte  TEXT NOT NULL,
    PRIMARY KEY (imovel_id, posicao)
);

-- Extensão rural (1:1 opcional). Acesso e documentação são 1:1 com o imóvel
-- rural e dependem só da chave — ficam na mesma tabela sem violar a 3FN.
CREATE TABLE imovel_rural (
    imovel_id                                VARCHAR(36) PRIMARY KEY REFERENCES imovel (id) ON DELETE CASCADE,
    area_produtiva_ha                        DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (area_produtiva_ha >= 0),
    area_pastagem_ha                         DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (area_pastagem_ha >= 0),
    area_cultivada_ha                        DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (area_cultivada_ha >= 0),
    area_mata_ha                             DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (area_mata_ha >= 0),
    reserva_legal_ha                         DOUBLE PRECISION CHECK (reserva_legal_ha >= 0),
    area_irrigada_ha                         DOUBLE PRECISION CHECK (area_irrigada_ha >= 0),
    solo_predominante                        TEXT,
    solo_fertilidade                         TEXT,
    fonte_informacao                         TEXT,
    data_referencia                          DATE,

    -- acesso
    acesso_tipo                              TEXT,
    acesso_distancia_asfalto_km              DOUBLE PRECISION CHECK (acesso_distancia_asfalto_km >= 0),
    acesso_distancia_cidade_km               DOUBLE PRECISION CHECK (acesso_distancia_cidade_km >= 0),
    acesso_municipio_referencia              TEXT,
    acesso_ano_todo                          BOOLEAN,
    acesso_energia_trifasica                 BOOLEAN,
    acesso_internet                          BOOLEAN,
    acesso_sinal_celular                     BOOLEAN,

    -- documentação (números privados — nunca expostos na API pública)
    doc_car_informado                        BOOLEAN NOT NULL DEFAULT false,
    doc_ccir_informado                       BOOLEAN NOT NULL DEFAULT false,
    doc_sigef_informado                      BOOLEAN NOT NULL DEFAULT false,
    doc_matricula_informada                  BOOLEAN NOT NULL DEFAULT false,
    doc_georreferenciado                     BOOLEAN NOT NULL DEFAULT false,
    doc_situacao_declarada                   TEXT,
    doc_matricula_numero                     TEXT,
    doc_car_recibo_numero                    TEXT,
    doc_car_demonstrativo_completo           BOOLEAN NOT NULL DEFAULT false,
    doc_car_mapa_poligono                    BOOLEAN NOT NULL DEFAULT false,
    doc_sigef_situacao_georreferenciamento   TEXT,
    doc_sigef_planta_memorial                BOOLEAN NOT NULL DEFAULT false,
    doc_sncr_incra_situacao                  TEXT,
    doc_cnir_cafir_cib                       TEXT,
    doc_cnir_cafir_situacao                  TEXT
);

CREATE TABLE imovel_rural_terreno (
    imovel_id  VARCHAR(36)  NOT NULL REFERENCES imovel_rural (imovel_id) ON DELETE CASCADE,
    posicao    SMALLINT     NOT NULL,
    terreno    TEXT  NOT NULL,
    PRIMARY KEY (imovel_id, posicao),
    UNIQUE (imovel_id, terreno)
);

CREATE TABLE imovel_rural_atividade (
    imovel_id  VARCHAR(36)  NOT NULL REFERENCES imovel_rural (imovel_id) ON DELETE CASCADE,
    posicao    SMALLINT     NOT NULL,
    atividade  TEXT  NOT NULL,
    PRIMARY KEY (imovel_id, posicao),
    UNIQUE (imovel_id, atividade)
);

CREATE TABLE imovel_rural_recurso_hidrico (
    imovel_id  VARCHAR(36)  NOT NULL REFERENCES imovel_rural (imovel_id) ON DELETE CASCADE,
    posicao    SMALLINT     NOT NULL,
    recurso    TEXT  NOT NULL,
    PRIMARY KEY (imovel_id, posicao),
    UNIQUE (imovel_id, recurso)
);

CREATE TABLE imovel_rural_cultura (
    imovel_id      VARCHAR(36)  NOT NULL REFERENCES imovel_rural (imovel_id) ON DELETE CASCADE,
    posicao        SMALLINT     NOT NULL,
    nome           TEXT         NOT NULL,
    categoria      TEXT,
    area_ha        DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (area_ha >= 0),
    safra          TEXT,
    produtividade  TEXT,
    PRIMARY KEY (imovel_id, posicao)
);

CREATE TABLE imovel_rural_benfeitoria (
    imovel_id    VARCHAR(36)  NOT NULL REFERENCES imovel_rural (imovel_id) ON DELETE CASCADE,
    posicao      SMALLINT     NOT NULL,
    tipo         TEXT         NOT NULL,
    quantidade   INTEGER      NOT NULL DEFAULT 1 CHECK (quantidade >= 0),
    area_m2      DOUBLE PRECISION CHECK (area_m2 >= 0),
    conservacao  TEXT,
    PRIMARY KEY (imovel_id, posicao)
);

-- Pecuária (1:1 opcional com o imóvel rural)
CREATE TABLE imovel_rural_pecuaria (
    imovel_id           VARCHAR(36)  PRIMARY KEY REFERENCES imovel_rural (imovel_id) ON DELETE CASCADE,
    tipo_criacao        TEXT NOT NULL,
    capacidade_cabecas  INTEGER CHECK (capacidade_cabecas >= 0),
    divisoes_pasto      INTEGER NOT NULL DEFAULT 0 CHECK (divisoes_pasto >= 0)
);

CREATE TABLE imovel_rural_pecuaria_estrutura (
    imovel_id  VARCHAR(36)  NOT NULL REFERENCES imovel_rural_pecuaria (imovel_id) ON DELETE CASCADE,
    posicao    SMALLINT     NOT NULL,
    estrutura  TEXT NOT NULL,
    PRIMARY KEY (imovel_id, posicao),
    UNIQUE (imovel_id, estrutura)
);

-- ---------------------------------------------------------------------
-- Proprietários
-- ---------------------------------------------------------------------
CREATE SEQUENCE seq_proprietario_id;

CREATE TABLE proprietario (
    id                    VARCHAR(20)  PRIMARY KEY,
    tipo_pessoa           VARCHAR(10)  NOT NULL CHECK (tipo_pessoa IN ('FISICA', 'JURIDICA')),
    nome                  VARCHAR(200) NOT NULL,
    documento             TEXT,
    email                 TEXT,
    telefone              TEXT,
    telefone_alternativo  TEXT,
    municipio_id          BIGINT       NOT NULL REFERENCES municipio (id),
    logradouro            TEXT,
    numero                TEXT,
    complemento           TEXT,
    bairro                TEXT,
    cep                   TEXT       ,
    observacoes           VARCHAR(2000),
    criado_em             TIMESTAMPTZ  NOT NULL,
    atualizado_em         TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_proprietario_municipio ON proprietario (municipio_id);
-- CPF/CNPJ único, independentemente da máscara digitada.
CREATE UNIQUE INDEX uq_proprietario_documento
    ON proprietario ((regexp_replace(documento, '[^0-9]', '', 'g')))
    WHERE documento IS NOT NULL AND btrim(documento) <> '';

-- N:N proprietário x imóvel (antes: lista de códigos em texto, sem integridade)
CREATE TABLE proprietario_imovel (
    proprietario_id  VARCHAR(20) NOT NULL REFERENCES proprietario (id) ON DELETE CASCADE,
    imovel_id        VARCHAR(36) NOT NULL REFERENCES imovel (id) ON DELETE CASCADE,
    posicao          SMALLINT    NOT NULL,
    PRIMARY KEY (proprietario_id, imovel_id),
    UNIQUE (proprietario_id, posicao)
);
CREATE INDEX ix_proprietario_imovel_imovel ON proprietario_imovel (imovel_id);

-- ---------------------------------------------------------------------
-- Leads
-- ---------------------------------------------------------------------
CREATE SEQUENCE seq_lead_protocolo;

CREATE TABLE lead (
    id                    VARCHAR(36)  PRIMARY KEY,
    protocolo             VARCHAR(20)  NOT NULL UNIQUE,
    nome                  VARCHAR(120) NOT NULL,
    email                 TEXT NOT NULL,
    telefone              TEXT  NOT NULL,
    mensagem              VARCHAR(2000),
    melhor_horario        VARCHAR(60),
    origem                VARCHAR(20)  NOT NULL
                          CHECK (origem IN ('FORMULARIO_IMOVEL', 'CONTATO_GERAL', 'WHATSAPP', 'TELEFONE', 'EMAIL',
                                            'CADASTRO_MANUAL', 'REDES_SOCIAIS', 'INDICACAO', 'CAMPANHA', 'OUTRA')),
    -- imóvel de interesse: excluir o imóvel não apaga o lead (histórico comercial)
    imovel_id             VARCHAR(36)  REFERENCES imovel (id) ON DELETE SET NULL,
    pagina_origem         TEXT,
    utm_source            TEXT,
    utm_medium            TEXT,
    utm_campaign          TEXT,
    consentimento         BOOLEAN      NOT NULL,
    consentimento_versao  TEXT,
    etapa                 VARCHAR(25)  NOT NULL
                          CHECK (etapa IN ('NOVO', 'AGUARDANDO_ATENDIMENTO', 'CONTATO_INICIADO', 'SEM_RESPOSTA',
                                           'QUALIFICADO', 'VISITA_AGENDADA', 'VISITA_REALIZADA', 'PROPOSTA',
                                           'NEGOCIACAO', 'CONVERTIDO', 'PERDIDO', 'DUPLICADO', 'DESCARTADO')),
    responsavel           VARCHAR(120),
    criado_em             TIMESTAMPTZ  NOT NULL,
    atualizado_em         TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_lead_imovel ON lead (imovel_id);
CREATE INDEX ix_lead_etapa  ON lead (etapa);

-- ---------------------------------------------------------------------
-- Parceiros (base de prospecção comercial)
-- ---------------------------------------------------------------------
CREATE SEQUENCE seq_parceiro_id;

CREATE TABLE parceiro (
    id                  VARCHAR(20)  PRIMARY KEY,
    municipio_id        BIGINT       NOT NULL REFERENCES municipio (id),
    setor               VARCHAR(20)  NOT NULL
                        CHECK (setor IN ('AGROPECUARIA', 'IMOBILIARIA', 'IRRIGACAO', 'SILOS_ARMAZENS',
                                         'LEILAO_ANIMAIS', 'LATICINIOS')),
    nome_fantasia       VARCHAR(200) NOT NULL,
    razao_social        TEXT,
    cnpj                TEXT,
    situacao_cadastral  TEXT,
    logradouro          TEXT,
    numero              TEXT,
    complemento         TEXT,
    bairro              TEXT,
    cep                 TEXT       ,
    site                TEXT,
    maps_url            TEXT,
    latitude            DOUBLE PRECISION CHECK (latitude BETWEEN -90 AND 90),
    longitude           DOUBLE PRECISION CHECK (longitude BETWEEN -180 AND 180),
    status              VARCHAR(20)  NOT NULL
                        CHECK (status IN ('NAO_INICIADO', 'PESQUISADO', 'CONTATADO', 'RESPONDEU', 'REUNIAO_MARCADA',
                                          'PROPOSTA_ENVIADA', 'CONVERTIDO', 'SEM_INTERESSE', 'CONTATO_INVALIDO')),
    fonte_informacao    TEXT,
    data_coleta         DATE,
    observacoes         VARCHAR(2000),
    criado_em           TIMESTAMPTZ  NOT NULL,
    atualizado_em       TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_parceiro_municipio ON parceiro (municipio_id);
CREATE INDEX ix_parceiro_status    ON parceiro (status);
-- CNPJ único, independentemente da máscara.
CREATE UNIQUE INDEX uq_parceiro_cnpj
    ON parceiro ((regexp_replace(cnpj, '[^0-9]', '', 'g')))
    WHERE cnpj IS NOT NULL AND btrim(cnpj) <> '';

CREATE TABLE parceiro_titular (
    parceiro_id    VARCHAR(20)  NOT NULL REFERENCES parceiro (id) ON DELETE CASCADE,
    posicao        SMALLINT     NOT NULL,
    nome           TEXT         NOT NULL,
    cpf_mascarado  TEXT,          -- sempre mascarado, como a Receita divulga no QSA (LGPD)
    qualificacao   TEXT,
    principal      BOOLEAN      NOT NULL DEFAULT false,
    PRIMARY KEY (parceiro_id, posicao)
);

CREATE TABLE parceiro_contato (
    parceiro_id  VARCHAR(20)  NOT NULL REFERENCES parceiro (id) ON DELETE CASCADE,
    posicao      SMALLINT     NOT NULL,
    tipo         VARCHAR(20)  NOT NULL
                 CHECK (tipo IN ('TELEFONE_FIXO', 'TELEFONE_CELULAR', 'WHATSAPP', 'EMAIL')),
    valor        TEXT NOT NULL,
    principal    BOOLEAN      NOT NULL DEFAULT false,
    PRIMARY KEY (parceiro_id, posicao)
);

CREATE TABLE parceiro_status_historico (
    parceiro_id  VARCHAR(20)  NOT NULL REFERENCES parceiro (id) ON DELETE CASCADE,
    posicao      SMALLINT     NOT NULL,
    status       VARCHAR(20)  NOT NULL
                 CHECK (status IN ('NAO_INICIADO', 'PESQUISADO', 'CONTATADO', 'RESPONDEU', 'REUNIAO_MARCADA',
                                   'PROPOSTA_ENVIADA', 'CONVERTIDO', 'SEM_INTERESSE', 'CONTATO_INVALIDO')),
    data_status  DATE         NOT NULL,
    responsavel  TEXT,
    observacao   TEXT,
    PRIMARY KEY (parceiro_id, posicao)
);

-- ---------------------------------------------------------------------
-- Controle técnico: cargas iniciais já executadas (uma vez por módulo)
-- ---------------------------------------------------------------------
CREATE TABLE carga_inicial (
    modulo        VARCHAR(40) PRIMARY KEY,
    executada_em  TIMESTAMPTZ NOT NULL DEFAULT now()
);
