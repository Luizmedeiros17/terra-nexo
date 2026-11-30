package br.com.terranexo.property.infrastructure;

import br.com.terranexo.municipio.domain.MunicipioRepository;
import br.com.terranexo.property.domain.Category;
import br.com.terranexo.property.domain.Property;
import br.com.terranexo.property.domain.PropertyRepository;
import br.com.terranexo.property.domain.PropertyStatus;
import br.com.terranexo.property.domain.Purpose;
import br.com.terranexo.shared.infrastructure.jdbc.Jdbc;
import br.com.terranexo.shared.util.Colecoes;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Persistência PostgreSQL do agregado {@link Property}.
 *
 * <p>Tabelas: {@code imovel} (raiz) + {@code imovel_caracteristica},
 * {@code imovel_midia}, {@code imovel_urbano}(+{@code _transporte}),
 * {@code imovel_rural}(+{@code _terreno}, {@code _atividade},
 * {@code _recurso_hidrico}, {@code _cultura}, {@code _benfeitoria},
 * {@code _pecuaria}, {@code _pecuaria_estrutura}). O agregado é gravado numa
 * única transação: raiz por UPSERT, filhas substituídas.</p>
 *
 * <p>Carga sem N+1: cada tabela filha é lida uma única vez por consulta e
 * agrupada em memória pelo id do imóvel.</p>
 */
@Repository
public class JdbcPropertyRepository implements PropertyRepository {

    private static final Pattern CODIGO_NO_FINAL = Pattern.compile("([a-zA-Z]{3}-\\d{6})$");

    private static final String SELECT = """
            SELECT i.*,
                   m.nome AS municipio_nome, m.uf AS municipio_uf,
                   c.slug AS corretor_slug, c.nome AS corretor_nome,
                   u.imovel_id AS urbano_id, u.condominio_nome, u.andar, u.ano_construcao, u.mobiliado,
                   u.aceita_animais,
                   r.imovel_id AS rural_id, r.area_produtiva_ha, r.area_pastagem_ha, r.area_cultivada_ha,
                   r.area_mata_ha, r.reserva_legal_ha, r.area_irrigada_ha, r.solo_predominante,
                   r.solo_fertilidade, r.fonte_informacao, r.data_referencia,
                   r.acesso_tipo, r.acesso_distancia_asfalto_km, r.acesso_distancia_cidade_km,
                   r.acesso_municipio_referencia, r.acesso_ano_todo, r.acesso_energia_trifasica,
                   r.acesso_internet, r.acesso_sinal_celular,
                   r.doc_car_informado, r.doc_ccir_informado, r.doc_sigef_informado, r.doc_matricula_informada,
                   r.doc_georreferenciado, r.doc_situacao_declarada, r.doc_matricula_numero,
                   r.doc_car_recibo_numero, r.doc_car_demonstrativo_completo, r.doc_car_mapa_poligono,
                   r.doc_sigef_situacao_georreferenciamento, r.doc_sigef_planta_memorial,
                   r.doc_sncr_incra_situacao, r.doc_cnir_cafir_cib, r.doc_cnir_cafir_situacao,
                   pe.imovel_id AS pecuaria_id, pe.tipo_criacao, pe.capacidade_cabecas, pe.divisoes_pasto
            FROM imovel i
            JOIN municipio m ON m.id = i.municipio_id
            LEFT JOIN corretor c ON c.id = i.corretor_id
            LEFT JOIN imovel_urbano u ON u.imovel_id = i.id
            LEFT JOIN imovel_rural r ON r.imovel_id = i.id
            LEFT JOIN imovel_rural_pecuaria pe ON pe.imovel_id = i.id
            """;

    private final JdbcClient jdbc;
    private final MunicipioRepository municipios;

    public JdbcPropertyRepository(JdbcClient jdbc, MunicipioRepository municipios) {
        this.jdbc = jdbc;
        this.municipios = municipios;
    }

    // ------------------------------------------------------------------
    // Consultas
    // ------------------------------------------------------------------

    @Override
    public List<Property> findAll() {
        // Mais recentes primeiro (mesma convenção do repositório em memória anterior).
        return carregar(SELECT + " ORDER BY i.atualizado_em DESC, i.codigo DESC", Map.of(), null);
    }

    @Override
    public Optional<Property> findById(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return carregar(SELECT + " WHERE i.id = :id", Map.of("id", id), List.of(id)).stream().findFirst();
    }

    /**
     * Aceita o código (RUR-000201), o slug puro ou a URL pública completa
     * ({@code slug-codigo}) — o código no final mantém o link estável mesmo
     * que o título mude (seção 7).
     */
    @Override
    public Optional<Property> findByCodeOrSlug(String codeOrSlug) {
        if (codeOrSlug == null || codeOrSlug.isBlank()) {
            return Optional.empty();
        }
        String alvo = codeOrSlug.trim();
        Optional<String> id = jdbc.sql("""
                        SELECT id FROM imovel
                        WHERE lower(slug) = lower(:a) OR lower(codigo) = lower(:a)
                        ORDER BY (lower(slug) = lower(:a)) DESC
                        LIMIT 1
                        """)
                .param("a", alvo).query(String.class).optional();
        if (id.isEmpty()) {
            Matcher m = CODIGO_NO_FINAL.matcher(alvo);
            if (m.find()) {
                id = jdbc.sql("SELECT id FROM imovel WHERE lower(codigo) = lower(:c)")
                        .param("c", m.group(1)).query(String.class).optional();
            }
        }
        return id.flatMap(this::findById);
    }

    @Override
    public String proximoCodigo(Category categoria) {
        boolean rural = categoria == Category.RURAL;
        long n = Jdbc.proximoValor(jdbc, rural ? "seq_imovel_codigo_rural" : "seq_imovel_codigo_urbano");
        return "%s-%06d".formatted(rural ? "RUR" : "URB", n);
    }

    @Override
    public boolean slugEmUso(String slug, String idIgnorado) {
        JdbcClient.StatementSpec spec = idIgnorado == null
                ? jdbc.sql("SELECT count(*) FROM imovel WHERE slug = :s").param("s", slug)
                : jdbc.sql("SELECT count(*) FROM imovel WHERE slug = :s AND id <> :id")
                .param("s", slug).param("id", idIgnorado);
        return spec.query(Long.class).single() > 0;
    }

    // ------------------------------------------------------------------
    // Escrita
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public Property save(Property p) {
        Property.Address e = p.endereco();
        long municipioId = municipios.obterOuCriar(e.municipio(), e.uf());
        String corretorId = corretorIdPorSlug(p.corretorSlug());

        Map<String, Object> v = new HashMap<>();
        v.put("id", p.id());
        v.put("codigo", p.codigo());
        v.put("slug", p.slug());
        v.put("categoria", Jdbc.nome(p.categoria()));
        v.put("tipo", p.tipo());
        v.put("finalidade", Jdbc.nome(p.finalidade()));
        v.put("situacao", Jdbc.nome(p.situacao()));
        v.put("titulo", p.titulo());
        v.put("chamada", p.chamada() == null ? "" : p.chamada());
        v.put("descricao", p.descricao() == null ? "" : p.descricao());
        Property.Money din = p.valores();
        v.put("preco", din == null ? null : din.preco());
        v.put("condominio", din == null ? null : din.condominio());
        v.put("iptu", din == null ? null : din.iptu());
        v.put("arrendamento", din == null ? null : din.arrendamentoPorHectare());
        v.put("exibirPreco", din != null && din.exibirPreco());
        v.put("textoAlternativo", din == null ? null : din.textoAlternativo());
        Property.Areas a = p.areas();
        v.put("unidade", a.unidadeInformada());
        v.put("valorInformado", a.valorNaUnidadeInformada());
        v.put("construida", a.areaConstruidaM2());
        v.put("terreno", a.areaTerrenoM2());
        Property.Rooms r = p.ambientes() == null ? Property.Rooms.nenhum() : p.ambientes();
        v.put("dormitorios", r.dormitorios());
        v.put("suites", r.suites());
        v.put("banheiros", r.banheiros());
        v.put("vagas", r.vagas());
        v.put("municipioId", municipioId);
        v.put("bairro", e.bairro());
        v.put("logradouro", e.logradouro());
        v.put("numero", e.numero());
        v.put("complemento", e.complemento());
        v.put("cep", e.cep());
        v.put("regiao", e.regiaoSlug());
        v.put("latitude", e.latitude());
        v.put("longitude", e.longitude());
        v.put("exposicao", Jdbc.nome(e.exposicao()));
        v.put("corretorId", corretorId);
        v.put("destaque", p.destaque());
        v.put("exclusivo", p.exclusivo());
        v.put("lancamento", p.lancamento());
        v.put("oportunidade", p.oportunidade());
        v.put("permuta", p.aceitaPermuta());
        v.put("financiamento", p.aceitaFinanciamento());
        v.put("publicadoEm", p.publicadoEm());
        v.put("atualizadoEm", p.atualizadoEm());

        jdbc.sql("""
                        INSERT INTO imovel (id, codigo, slug, categoria, tipo, finalidade, situacao, titulo, chamada,
                            descricao, preco, condominio, iptu, arrendamento_por_hectare, exibir_preco,
                            texto_alternativo_preco, area_unidade, area_valor_informado, area_construida_m2,
                            area_terreno_m2, dormitorios, suites, banheiros, vagas, municipio_id, bairro, logradouro,
                            numero, complemento, cep, regiao_slug, latitude, longitude, exposicao, corretor_id,
                            destaque, exclusivo, lancamento, oportunidade, aceita_permuta, aceita_financiamento,
                            publicado_em, atualizado_em)
                        VALUES (:id, :codigo, :slug, :categoria, :tipo, :finalidade, :situacao, :titulo, :chamada,
                            :descricao, :preco, :condominio, :iptu, :arrendamento, :exibirPreco,
                            :textoAlternativo, :unidade, :valorInformado, :construida,
                            :terreno, :dormitorios, :suites, :banheiros, :vagas, :municipioId, :bairro, :logradouro,
                            :numero, :complemento, :cep, :regiao, :latitude, :longitude, :exposicao, :corretorId,
                            :destaque, :exclusivo, :lancamento, :oportunidade, :permuta, :financiamento,
                            :publicadoEm, :atualizadoEm)
                        ON CONFLICT (id) DO UPDATE SET
                            codigo = EXCLUDED.codigo, slug = EXCLUDED.slug, categoria = EXCLUDED.categoria,
                            tipo = EXCLUDED.tipo, finalidade = EXCLUDED.finalidade, situacao = EXCLUDED.situacao,
                            titulo = EXCLUDED.titulo, chamada = EXCLUDED.chamada, descricao = EXCLUDED.descricao,
                            preco = EXCLUDED.preco, condominio = EXCLUDED.condominio, iptu = EXCLUDED.iptu,
                            arrendamento_por_hectare = EXCLUDED.arrendamento_por_hectare,
                            exibir_preco = EXCLUDED.exibir_preco,
                            texto_alternativo_preco = EXCLUDED.texto_alternativo_preco,
                            area_unidade = EXCLUDED.area_unidade, area_valor_informado = EXCLUDED.area_valor_informado,
                            area_construida_m2 = EXCLUDED.area_construida_m2,
                            area_terreno_m2 = EXCLUDED.area_terreno_m2,
                            dormitorios = EXCLUDED.dormitorios, suites = EXCLUDED.suites,
                            banheiros = EXCLUDED.banheiros, vagas = EXCLUDED.vagas,
                            municipio_id = EXCLUDED.municipio_id, bairro = EXCLUDED.bairro,
                            logradouro = EXCLUDED.logradouro, numero = EXCLUDED.numero,
                            complemento = EXCLUDED.complemento, cep = EXCLUDED.cep,
                            regiao_slug = EXCLUDED.regiao_slug, latitude = EXCLUDED.latitude,
                            longitude = EXCLUDED.longitude, exposicao = EXCLUDED.exposicao,
                            corretor_id = EXCLUDED.corretor_id, destaque = EXCLUDED.destaque,
                            exclusivo = EXCLUDED.exclusivo, lancamento = EXCLUDED.lancamento,
                            oportunidade = EXCLUDED.oportunidade, aceita_permuta = EXCLUDED.aceita_permuta,
                            aceita_financiamento = EXCLUDED.aceita_financiamento,
                            publicado_em = EXCLUDED.publicado_em, atualizado_em = EXCLUDED.atualizado_em
                        """)
                .params(v).update();

        // Filhas: apaga e regrava (CASCADE remove netas das extensões urbana/rural).
        for (String tabela : List.of("imovel_caracteristica", "imovel_midia", "imovel_urbano", "imovel_rural")) {
            jdbc.sql("DELETE FROM " + tabela + " WHERE imovel_id = :id").param("id", p.id()).update();
        }
        Jdbc.inserirValores(jdbc, "imovel_caracteristica", "imovel_id", "caracteristica", p.id(), p.caracteristicas());
        inserirMidias(p);
        if (p.urbano() != null) {
            inserirUrbano(p.id(), p.urbano());
        }
        if (p.rural() != null) {
            inserirRural(p.id(), p.rural());
        }
        return findById(p.id()).orElseThrow();
    }

    @Override
    @Transactional
    public void deleteById(String id) {
        // Filhas por ON DELETE CASCADE; leads ficam com imovel_id NULL (ON DELETE SET NULL).
        jdbc.sql("DELETE FROM imovel WHERE id = :id").param("id", id).update();
    }

    private String corretorIdPorSlug(String slug) {
        if (slug == null || slug.isBlank()) {
            return null;
        }
        return jdbc.sql("SELECT id FROM corretor WHERE slug = :s").param("s", slug)
                .query(String.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("Corretor não encontrado: " + slug));
    }

    private void inserirMidias(Property p) {
        if (p.midias() == null) {
            return;
        }
        for (Property.Media m : p.midias()) {
            jdbc.sql("""
                            INSERT INTO imovel_midia (imovel_id, ordem, url, texto_alternativo, capa, tipo)
                            VALUES (:id, :ordem, :url, :alt, :capa, :tipo)
                            """)
                    .param("id", p.id()).param("ordem", m.ordem()).param("url", m.url())
                    .param("alt", m.textoAlternativo()).param("capa", m.capa())
                    .param("tipo", Jdbc.nome(m.tipo() == null ? Property.MediaType.FOTO : m.tipo()))
                    .update();
        }
    }

    private void inserirUrbano(String id, Property.Urban u) {
        jdbc.sql("""
                        INSERT INTO imovel_urbano (imovel_id, condominio_nome, andar, ano_construcao, mobiliado,
                                                   aceita_animais)
                        VALUES (:id, :condominio, :andar, :ano, :mobiliado, :animais)
                        """)
                .param("id", id).param("condominio", u.condominioNome()).param("andar", u.andar())
                .param("ano", u.anoConstrucao()).param("mobiliado", u.mobiliado())
                .param("animais", u.aceitaAnimais())
                .update();
        Jdbc.inserirValores(jdbc, "imovel_urbano_transporte", "imovel_id", "transporte", id, u.transporteProximo());
    }

    private void inserirRural(String id, Property.Rural r) {
        Map<String, Object> v = new HashMap<>();
        v.put("id", id);
        v.put("produtiva", r.areaProdutivaHa());
        v.put("pastagem", r.areaPastagemHa());
        v.put("cultivada", r.areaCultivadaHa());
        v.put("mata", r.areaMataHa());
        v.put("reserva", r.reservaLegalHa());
        v.put("irrigada", r.areaIrrigadaHa());
        v.put("solo", r.soloPredominante());
        v.put("fertilidade", r.soloFertilidade());
        v.put("fonte", r.fonteInformacao());
        v.put("referencia", r.dataReferencia());
        Property.Rural.Access a = r.acesso();
        v.put("acessoTipo", a == null ? null : a.tipoAcesso());
        v.put("asfalto", a == null ? null : a.distanciaAsfaltoKm());
        v.put("cidade", a == null ? null : a.distanciaCidadeKm());
        v.put("municipioRef", a == null ? null : a.municipioReferencia());
        v.put("anoTodo", a == null ? null : a.acessoAnoTodo());
        v.put("trifasica", a == null ? null : a.energiaTrifasica());
        v.put("internet", a == null ? null : a.internet());
        v.put("celular", a == null ? null : a.sinalCelular());
        Property.Rural.Documentation d = r.documentacao() == null
                ? new Property.Rural.Documentation(false, false, false, false, false, null)
                : r.documentacao();
        v.put("car", d.carInformado());
        v.put("ccir", d.ccirInformado());
        v.put("sigef", d.sigefInformado());
        v.put("matricula", d.matriculaInformada());
        v.put("georref", d.georreferenciado());
        v.put("situacao", d.situacaoDeclarada());
        v.put("matriculaNumero", d.matriculaNumero());
        v.put("carRecibo", d.carReciboNumero());
        v.put("carDemonstrativo", d.carDemonstrativoCompletoInformado());
        v.put("carMapa", d.carMapaPoligonoInformado());
        v.put("sigefSituacao", d.sigefSituacaoGeorreferenciamento());
        v.put("sigefPlanta", d.sigefPlantaMemorialDisponivel());
        v.put("sncr", d.sncrIncraSituacaoCadastral());
        v.put("cib", d.cnirCafirCib());
        v.put("cafirSituacao", d.cnirCafirSituacaoCadastral());

        jdbc.sql("""
                        INSERT INTO imovel_rural (imovel_id, area_produtiva_ha, area_pastagem_ha, area_cultivada_ha,
                            area_mata_ha, reserva_legal_ha, area_irrigada_ha, solo_predominante, solo_fertilidade,
                            fonte_informacao, data_referencia, acesso_tipo, acesso_distancia_asfalto_km,
                            acesso_distancia_cidade_km, acesso_municipio_referencia, acesso_ano_todo,
                            acesso_energia_trifasica, acesso_internet, acesso_sinal_celular,
                            doc_car_informado, doc_ccir_informado, doc_sigef_informado, doc_matricula_informada,
                            doc_georreferenciado, doc_situacao_declarada, doc_matricula_numero, doc_car_recibo_numero,
                            doc_car_demonstrativo_completo, doc_car_mapa_poligono,
                            doc_sigef_situacao_georreferenciamento, doc_sigef_planta_memorial,
                            doc_sncr_incra_situacao, doc_cnir_cafir_cib, doc_cnir_cafir_situacao)
                        VALUES (:id, :produtiva, :pastagem, :cultivada, :mata, :reserva, :irrigada, :solo,
                            :fertilidade, :fonte, :referencia, :acessoTipo, :asfalto, :cidade, :municipioRef,
                            :anoTodo, :trifasica, :internet, :celular, :car, :ccir, :sigef, :matricula, :georref,
                            :situacao, :matriculaNumero, :carRecibo, :carDemonstrativo, :carMapa, :sigefSituacao,
                            :sigefPlanta, :sncr, :cib, :cafirSituacao)
                        """)
                .params(v).update();

        Jdbc.inserirValores(jdbc, "imovel_rural_terreno", "imovel_id", "terreno", id, r.terreno());
        Jdbc.inserirValores(jdbc, "imovel_rural_atividade", "imovel_id", "atividade", id, r.atividades());
        Jdbc.inserirValores(jdbc, "imovel_rural_recurso_hidrico", "imovel_id", "recurso", id, r.recursosHidricos());

        int posicao = 0;
        for (Property.Rural.Culture c : r.culturas() == null ? List.<Property.Rural.Culture>of() : r.culturas()) {
            jdbc.sql("""
                            INSERT INTO imovel_rural_cultura (imovel_id, posicao, nome, categoria, area_ha, safra,
                                                              produtividade)
                            VALUES (:id, :posicao, :nome, :categoria, :area, :safra, :produtividade)
                            """)
                    .param("id", id).param("posicao", posicao++).param("nome", c.nome())
                    .param("categoria", c.categoria()).param("area", c.areaHa()).param("safra", c.safra())
                    .param("produtividade", c.produtividade())
                    .update();
        }
        posicao = 0;
        for (Property.Rural.Improvement b : r.benfeitorias() == null
                ? List.<Property.Rural.Improvement>of() : r.benfeitorias()) {
            jdbc.sql("""
                            INSERT INTO imovel_rural_benfeitoria (imovel_id, posicao, tipo, quantidade, area_m2,
                                                                  conservacao)
                            VALUES (:id, :posicao, :tipo, :quantidade, :area, :conservacao)
                            """)
                    .param("id", id).param("posicao", posicao++).param("tipo", b.tipo())
                    .param("quantidade", b.quantidade()).param("area", b.areaM2())
                    .param("conservacao", b.conservacao())
                    .update();
        }
        Property.Rural.Livestock pe = r.pecuaria();
        if (pe != null) {
            jdbc.sql("""
                            INSERT INTO imovel_rural_pecuaria (imovel_id, tipo_criacao, capacidade_cabecas,
                                                               divisoes_pasto)
                            VALUES (:id, :tipo, :capacidade, :divisoes)
                            """)
                    .param("id", id).param("tipo", pe.tipoCriacao()).param("capacidade", pe.capacidadeCabecas())
                    .param("divisoes", pe.divisoesPasto())
                    .update();
            Jdbc.inserirValores(jdbc, "imovel_rural_pecuaria_estrutura", "imovel_id", "estrutura", id,
                    pe.estruturas());
        }
    }

    // ------------------------------------------------------------------
    // Montagem do agregado
    // ------------------------------------------------------------------

    /** Filhas carregadas em lote para um conjunto de imóveis ({@code null} = todos). */
    private record Filhas(
            Map<String, List<String>> caracteristicas,
            Map<String, List<Property.Media>> midias,
            Map<String, List<String>> transportes,
            Map<String, List<String>> terrenos,
            Map<String, List<String>> atividades,
            Map<String, List<String>> recursos,
            Map<String, List<Property.Rural.Culture>> culturas,
            Map<String, List<Property.Rural.Improvement>> benfeitorias,
            Map<String, List<String>> estruturas) {
    }

    private Filhas carregarFilhas(Collection<String> ids) {
        return new Filhas(
                Jdbc.carregarValores(jdbc, "imovel_caracteristica", "imovel_id", "caracteristica", ids),
                Jdbc.carregarFilhos(jdbc, """
                                SELECT imovel_id AS pai, ordem AS posicao, url, texto_alternativo, capa, tipo
                                FROM imovel_midia""", "imovel_id", ids,
                        (rs, n) -> new Property.Media(rs.getString("url"), rs.getString("texto_alternativo"),
                                rs.getInt("posicao"), rs.getBoolean("capa"),
                                Property.MediaType.valueOf(rs.getString("tipo")))),
                Jdbc.carregarValores(jdbc, "imovel_urbano_transporte", "imovel_id", "transporte", ids),
                Jdbc.carregarValores(jdbc, "imovel_rural_terreno", "imovel_id", "terreno", ids),
                Jdbc.carregarValores(jdbc, "imovel_rural_atividade", "imovel_id", "atividade", ids),
                Jdbc.carregarValores(jdbc, "imovel_rural_recurso_hidrico", "imovel_id", "recurso", ids),
                Jdbc.carregarFilhos(jdbc, """
                                SELECT imovel_id AS pai, posicao, nome, categoria, area_ha, safra, produtividade
                                FROM imovel_rural_cultura""", "imovel_id", ids,
                        (rs, n) -> new Property.Rural.Culture(rs.getString("nome"), rs.getString("categoria"),
                                rs.getDouble("area_ha"), rs.getString("safra"), rs.getString("produtividade"))),
                Jdbc.carregarFilhos(jdbc, """
                                SELECT imovel_id AS pai, posicao, tipo, quantidade, area_m2, conservacao
                                FROM imovel_rural_benfeitoria""", "imovel_id", ids,
                        (rs, n) -> new Property.Rural.Improvement(rs.getString("tipo"), rs.getInt("quantidade"),
                                Jdbc.dbl(rs, "area_m2"), rs.getString("conservacao"))),
                Jdbc.carregarValores(jdbc, "imovel_rural_pecuaria_estrutura", "imovel_id", "estrutura", ids));
    }

    private List<Property> carregar(String sql, Map<String, ?> params, Collection<String> ids) {
        Filhas f = carregarFilhas(ids);
        return jdbc.sql(sql).params(params).query((rs, n) -> montar(rs, f)).list();
    }

    private Property montar(ResultSet rs, Filhas f) throws SQLException {
        String id = rs.getString("id");

        Property.Money valores = new Property.Money(rs.getBigDecimal("preco"), rs.getBigDecimal("condominio"),
                rs.getBigDecimal("iptu"), rs.getBigDecimal("arrendamento_por_hectare"),
                rs.getBoolean("exibir_preco"), rs.getString("texto_alternativo_preco"));
        Property.Areas areas = new Property.Areas(rs.getDouble("area_total_m2"), Jdbc.dbl(rs, "area_construida_m2"),
                Jdbc.dbl(rs, "area_terreno_m2"), rs.getString("area_unidade"), rs.getDouble("area_valor_informado"));
        Property.Rooms ambientes = new Property.Rooms(rs.getInt("dormitorios"), rs.getInt("suites"),
                rs.getInt("banheiros"), rs.getInt("vagas"));
        Property.Address endereco = new Property.Address(rs.getString("municipio_uf"), rs.getString("municipio_nome"),
                rs.getString("bairro"), rs.getString("logradouro"), rs.getString("numero"),
                rs.getString("complemento"), rs.getString("cep"), rs.getString("regiao_slug"),
                Jdbc.dbl(rs, "latitude"), Jdbc.dbl(rs, "longitude"),
                Property.Address.Exposure.valueOf(rs.getString("exposicao")));

        Property.Urban urbano = rs.getString("urbano_id") == null ? null : new Property.Urban(
                rs.getString("condominio_nome"), Jdbc.inteiro(rs, "andar"), Jdbc.inteiro(rs, "ano_construcao"),
                rs.getBoolean("mobiliado"), rs.getBoolean("aceita_animais"),
                List.copyOf(f.transportes().getOrDefault(id, List.of())));

        Property.Rural rural = rs.getString("rural_id") == null ? null : montarRural(rs, id, f);

        return new Property(id, rs.getString("codigo"), rs.getString("slug"),
                Category.valueOf(rs.getString("categoria")), rs.getString("tipo"),
                Purpose.valueOf(rs.getString("finalidade")), PropertyStatus.valueOf(rs.getString("situacao")),
                rs.getString("titulo"), rs.getString("chamada"), rs.getString("descricao"),
                valores, areas, ambientes, endereco,
                Colecoes.conjunto(f.caracteristicas().getOrDefault(id, List.of())),
                List.copyOf(f.midias().getOrDefault(id, List.of())),
                urbano, rural,
                rs.getString("corretor_slug"), rs.getString("corretor_nome"),
                rs.getBoolean("destaque"), rs.getBoolean("exclusivo"), rs.getBoolean("lancamento"),
                rs.getBoolean("oportunidade"), rs.getBoolean("aceita_permuta"), rs.getBoolean("aceita_financiamento"),
                Jdbc.data(rs, "publicado_em"), Jdbc.data(rs, "atualizado_em"));
    }

    private Property.Rural montarRural(ResultSet rs, String id, Filhas f) throws SQLException {
        Property.Rural.Livestock pecuaria = rs.getString("pecuaria_id") == null ? null
                : new Property.Rural.Livestock(rs.getString("tipo_criacao"), Jdbc.inteiro(rs, "capacidade_cabecas"),
                rs.getInt("divisoes_pasto"), Colecoes.conjunto(f.estruturas().getOrDefault(id, List.of())));

        Property.Rural.Access acesso = rs.getString("acesso_tipo") == null ? null
                : new Property.Rural.Access(rs.getString("acesso_tipo"),
                rs.getDouble("acesso_distancia_asfalto_km"), rs.getDouble("acesso_distancia_cidade_km"),
                rs.getString("acesso_municipio_referencia"), rs.getBoolean("acesso_ano_todo"),
                rs.getBoolean("acesso_energia_trifasica"), rs.getBoolean("acesso_internet"),
                rs.getBoolean("acesso_sinal_celular"));

        Property.Rural.Documentation documentacao = new Property.Rural.Documentation(
                rs.getBoolean("doc_car_informado"), rs.getBoolean("doc_ccir_informado"),
                rs.getBoolean("doc_sigef_informado"), rs.getBoolean("doc_matricula_informada"),
                rs.getBoolean("doc_georreferenciado"), rs.getString("doc_situacao_declarada"),
                rs.getString("doc_matricula_numero"), rs.getString("doc_car_recibo_numero"),
                rs.getBoolean("doc_car_demonstrativo_completo"), rs.getBoolean("doc_car_mapa_poligono"),
                rs.getString("doc_sigef_situacao_georreferenciamento"), rs.getBoolean("doc_sigef_planta_memorial"),
                rs.getString("doc_sncr_incra_situacao"), rs.getString("doc_cnir_cafir_cib"),
                rs.getString("doc_cnir_cafir_situacao"));

        return new Property.Rural(
                rs.getDouble("area_produtiva_ha"), rs.getDouble("area_pastagem_ha"),
                rs.getDouble("area_cultivada_ha"), rs.getDouble("area_mata_ha"),
                Jdbc.dbl(rs, "reserva_legal_ha"), Jdbc.dbl(rs, "area_irrigada_ha"),
                Colecoes.conjunto(f.terrenos().getOrDefault(id, List.of())),
                rs.getString("solo_predominante"), rs.getString("solo_fertilidade"),
                Colecoes.conjunto(f.atividades().getOrDefault(id, List.of())),
                List.copyOf(f.culturas().getOrDefault(id, List.of())),
                pecuaria,
                Colecoes.conjunto(f.recursos().getOrDefault(id, List.of())),
                List.copyOf(f.benfeitorias().getOrDefault(id, List.of())),
                acesso, documentacao,
                rs.getString("fonte_informacao"), Jdbc.data(rs, "data_referencia"));
    }
}
