package br.com.terranexo.partner.infrastructure;

import br.com.terranexo.municipio.domain.MunicipioRepository;
import br.com.terranexo.partner.domain.Partner;
import br.com.terranexo.partner.domain.PartnerRepository;
import br.com.terranexo.partner.domain.ProspectStatus;
import br.com.terranexo.partner.domain.Segment;
import br.com.terranexo.shared.infrastructure.jdbc.Jdbc;
import br.com.terranexo.shared.text.Textos;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Persistência PostgreSQL da base de prospecção: {@code parceiro} + filhas
 * {@code parceiro_titular}, {@code parceiro_contato} e
 * {@code parceiro_status_historico} (todas com ON DELETE CASCADE).
 */
@Repository
public class JdbcPartnerRepository implements PartnerRepository {

    private static final String SELECT = """
            SELECT p.*, m.nome AS municipio_nome, m.uf AS municipio_uf
            FROM parceiro p
            JOIN municipio m ON m.id = p.municipio_id
            """;

    private final JdbcClient jdbc;
    private final MunicipioRepository municipios;

    public JdbcPartnerRepository(JdbcClient jdbc, MunicipioRepository municipios) {
        this.jdbc = jdbc;
        this.municipios = municipios;
    }

    @Override
    public List<Partner> findAll() {
        return carregar(SELECT + " ORDER BY p.id", Map.of(), null);
    }

    @Override
    public Optional<Partner> findById(String id) {
        return carregar(SELECT + " WHERE p.id = :id", Map.of("id", id), List.of(id)).stream().findFirst();
    }

    @Override
    public Optional<Partner> findByCnpj(String cnpj) {
        if (cnpj == null || cnpj.replaceAll("\\D", "").isEmpty()) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT id FROM parceiro WHERE regexp_replace(cnpj, '[^0-9]', '', 'g') = :c")
                .param("c", cnpj.replaceAll("\\D", ""))
                .query(String.class).optional()
                .flatMap(this::findById);
    }

    /** Comparação sem acento/caixa, como no restante do módulo ({@link Textos#normalizar}). */
    @Override
    public List<Partner> findByMunicipio(String municipio) {
        String alvo = Textos.normalizar(municipio);
        return findAll().stream().filter(p -> Textos.normalizar(p.municipio()).equals(alvo)).toList();
    }

    @Override
    @Transactional
    public Partner save(Partner p) {
        long municipioId = municipios.obterOuCriar(p.municipio(), p.uf());
        Partner.Address e = p.endereco() == null ? new Partner.Address(null, null, null, null, null) : p.endereco();
        Partner.Geo g = p.geolocalizacao();

        Map<String, Object> v = new HashMap<>();
        v.put("id", p.id());
        v.put("municipioId", municipioId);
        v.put("setor", Jdbc.nome(p.setor()));
        v.put("nomeFantasia", p.nomeFantasia());
        v.put("razaoSocial", p.razaoSocial());
        v.put("cnpj", p.cnpj());
        v.put("situacaoCadastral", p.situacaoCadastral());
        v.put("logradouro", e.logradouro());
        v.put("numero", e.numero());
        v.put("complemento", e.complemento());
        v.put("bairro", e.bairro());
        v.put("cep", e.cep());
        v.put("site", p.site());
        v.put("mapsUrl", g == null ? null : g.mapsUrl());
        v.put("latitude", g == null ? null : g.latitude());
        v.put("longitude", g == null ? null : g.longitude());
        v.put("status", Jdbc.nome(p.status()));
        v.put("fonte", p.fonteInformacao());
        v.put("dataColeta", p.dataColeta());
        v.put("observacoes", p.observacoes());
        v.put("criadoEm", p.criadoEm());
        v.put("atualizadoEm", p.atualizadoEm());

        jdbc.sql("""
                        INSERT INTO parceiro (id, municipio_id, setor, nome_fantasia, razao_social, cnpj,
                            situacao_cadastral, logradouro, numero, complemento, bairro, cep, site, maps_url,
                            latitude, longitude, status, fonte_informacao, data_coleta, observacoes, criado_em,
                            atualizado_em)
                        VALUES (:id, :municipioId, :setor, :nomeFantasia, :razaoSocial, :cnpj, :situacaoCadastral,
                            :logradouro, :numero, :complemento, :bairro, :cep, :site, :mapsUrl, :latitude,
                            :longitude, :status, :fonte, :dataColeta, :observacoes, :criadoEm, :atualizadoEm)
                        ON CONFLICT (id) DO UPDATE SET
                            municipio_id = EXCLUDED.municipio_id, setor = EXCLUDED.setor,
                            nome_fantasia = EXCLUDED.nome_fantasia, razao_social = EXCLUDED.razao_social,
                            cnpj = EXCLUDED.cnpj, situacao_cadastral = EXCLUDED.situacao_cadastral,
                            logradouro = EXCLUDED.logradouro, numero = EXCLUDED.numero,
                            complemento = EXCLUDED.complemento, bairro = EXCLUDED.bairro, cep = EXCLUDED.cep,
                            site = EXCLUDED.site, maps_url = EXCLUDED.maps_url, latitude = EXCLUDED.latitude,
                            longitude = EXCLUDED.longitude, status = EXCLUDED.status,
                            fonte_informacao = EXCLUDED.fonte_informacao, data_coleta = EXCLUDED.data_coleta,
                            observacoes = EXCLUDED.observacoes, atualizado_em = EXCLUDED.atualizado_em
                        """)
                .params(v).update();

        for (String tabela : List.of("parceiro_titular", "parceiro_contato", "parceiro_status_historico")) {
            jdbc.sql("DELETE FROM " + tabela + " WHERE parceiro_id = :id").param("id", p.id()).update();
        }
        int posicao = 0;
        for (Partner.Titular t : p.titulares() == null ? List.<Partner.Titular>of() : p.titulares()) {
            jdbc.sql("""
                            INSERT INTO parceiro_titular (parceiro_id, posicao, nome, cpf_mascarado, qualificacao,
                                                          principal)
                            VALUES (:id, :posicao, :nome, :cpf, :qualificacao, :principal)
                            """)
                    .param("id", p.id()).param("posicao", posicao++).param("nome", t.nome())
                    .param("cpf", t.cpfMascarado()).param("qualificacao", t.qualificacao())
                    .param("principal", t.principal())
                    .update();
        }
        posicao = 0;
        for (Partner.Contato c : p.contatos() == null ? List.<Partner.Contato>of() : p.contatos()) {
            jdbc.sql("""
                            INSERT INTO parceiro_contato (parceiro_id, posicao, tipo, valor, principal)
                            VALUES (:id, :posicao, :tipo, :valor, :principal)
                            """)
                    .param("id", p.id()).param("posicao", posicao++).param("tipo", Jdbc.nome(c.tipo()))
                    .param("valor", c.valor()).param("principal", c.principal())
                    .update();
        }
        posicao = 0;
        for (Partner.StatusEvent h : p.historicoStatus() == null
                ? List.<Partner.StatusEvent>of() : p.historicoStatus()) {
            jdbc.sql("""
                            INSERT INTO parceiro_status_historico (parceiro_id, posicao, status, data_status,
                                                                   responsavel, observacao)
                            VALUES (:id, :posicao, :status, :data, :responsavel, :observacao)
                            """)
                    .param("id", p.id()).param("posicao", posicao++).param("status", Jdbc.nome(h.status()))
                    .param("data", h.data()).param("responsavel", h.responsavel())
                    .param("observacao", h.observacao())
                    .update();
        }
        return findById(p.id()).orElseThrow();
    }

    @Override
    @Transactional
    public void deleteById(String id) {
        jdbc.sql("DELETE FROM parceiro WHERE id = :id").param("id", id).update();
    }

    @Override
    public String proximoId() {
        return "prt-%03d".formatted(Jdbc.proximoValor(jdbc, "seq_parceiro_id"));
    }

    private List<Partner> carregar(String sql, Map<String, ?> params, Collection<String> ids) {
        Map<String, List<Partner.Titular>> titulares = Jdbc.carregarFilhos(jdbc, """
                        SELECT parceiro_id AS pai, posicao, nome, cpf_mascarado, qualificacao, principal
                        FROM parceiro_titular""", "parceiro_id", ids,
                (rs, n) -> new Partner.Titular(rs.getString("nome"), rs.getString("cpf_mascarado"),
                        rs.getString("qualificacao"), rs.getBoolean("principal")));
        Map<String, List<Partner.Contato>> contatos = Jdbc.carregarFilhos(jdbc, """
                        SELECT parceiro_id AS pai, posicao, tipo, valor, principal
                        FROM parceiro_contato""", "parceiro_id", ids,
                (rs, n) -> new Partner.Contato(Partner.ContatoTipo.valueOf(rs.getString("tipo")),
                        rs.getString("valor"), rs.getBoolean("principal")));
        Map<String, List<Partner.StatusEvent>> historico = Jdbc.carregarFilhos(jdbc, """
                        SELECT parceiro_id AS pai, posicao, status, data_status, responsavel, observacao
                        FROM parceiro_status_historico""", "parceiro_id", ids,
                (rs, n) -> new Partner.StatusEvent(ProspectStatus.valueOf(rs.getString("status")),
                        Jdbc.data(rs, "data_status"), rs.getString("responsavel"), rs.getString("observacao")));

        return jdbc.sql(sql).params(params).query((rs, n) -> {
            String id = rs.getString("id");
            String mapsUrl = rs.getString("maps_url");
            Double lat = Jdbc.dbl(rs, "latitude");
            Double lng = Jdbc.dbl(rs, "longitude");
            Partner.Geo geo = mapsUrl == null && lat == null && lng == null ? null
                    : new Partner.Geo(mapsUrl, lat, lng);
            return new Partner(id, rs.getString("municipio_nome"), rs.getString("municipio_uf"),
                    Segment.valueOf(rs.getString("setor")), rs.getString("nome_fantasia"),
                    rs.getString("razao_social"), rs.getString("cnpj"), rs.getString("situacao_cadastral"),
                    new Partner.Address(rs.getString("logradouro"), rs.getString("numero"),
                            rs.getString("complemento"), rs.getString("bairro"), rs.getString("cep")),
                    rs.getString("site"), geo,
                    List.copyOf(titulares.getOrDefault(id, List.of())),
                    List.copyOf(contatos.getOrDefault(id, List.of())),
                    ProspectStatus.valueOf(rs.getString("status")), rs.getString("fonte_informacao"),
                    Jdbc.data(rs, "data_coleta"), rs.getString("observacoes"),
                    Jdbc.instante(rs, "criado_em"), Jdbc.instante(rs, "atualizado_em"),
                    List.copyOf(historico.getOrDefault(id, List.of())));
        }).list();
    }
}
