package br.com.terranexo.lead.infrastructure;

import br.com.terranexo.lead.domain.Lead;
import br.com.terranexo.lead.domain.LeadRepository;
import br.com.terranexo.shared.infrastructure.jdbc.Jdbc;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Persistência PostgreSQL dos leads. O imóvel de interesse é chave estrangeira
 * ({@code lead.imovel_id}); o código exibido vem por JOIN. O número do
 * protocolo sai de uma SEQUENCE — antes um contador em memória que voltava a
 * 0001 a cada reinício e gerava protocolos repetidos.
 */
@Repository
public class JdbcLeadRepository implements LeadRepository {

    private static final String SELECT = """
            SELECT l.*, i.codigo AS imovel_codigo
            FROM lead l
            LEFT JOIN imovel i ON i.id = l.imovel_id
            """;

    private static final RowMapper<Lead> MAPPER = (rs, n) -> new Lead(
            rs.getString("id"), rs.getString("protocolo"), rs.getString("nome"), rs.getString("email"),
            rs.getString("telefone"), rs.getString("mensagem"), rs.getString("melhor_horario"),
            Lead.Origin.valueOf(rs.getString("origem")), rs.getString("imovel_codigo"),
            rs.getString("pagina_origem"), rs.getString("utm_source"), rs.getString("utm_medium"),
            rs.getString("utm_campaign"), rs.getBoolean("consentimento"), rs.getString("consentimento_versao"),
            Lead.Stage.valueOf(rs.getString("etapa")), rs.getString("responsavel"),
            Jdbc.instante(rs, "criado_em"), Jdbc.instante(rs, "atualizado_em"));

    private final JdbcClient jdbc;

    public JdbcLeadRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Lead> findAll() {
        return jdbc.sql(SELECT + " ORDER BY l.criado_em DESC").query(MAPPER).list();
    }

    @Override
    public Optional<Lead> findById(String id) {
        return jdbc.sql(SELECT + " WHERE l.id = :id").param("id", id).query(MAPPER).optional();
    }

    @Override
    public boolean existsByEmailOrTelefoneAndImovel(String email, String telefone, String imovelCodigo) {
        boolean semImovel = imovelCodigo == null || imovelCodigo.isBlank();
        String filtroImovel = semImovel ? "l.imovel_id IS NULL" : "lower(i.codigo) = lower(:codigo)";
        JdbcClient.StatementSpec spec = jdbc.sql("""
                        SELECT count(*) FROM lead l LEFT JOIN imovel i ON i.id = l.imovel_id
                        WHERE %s AND (lower(l.email) = lower(:email) OR l.telefone = :telefone)
                        """.formatted(filtroImovel))
                .param("email", email == null ? "" : email)
                .param("telefone", telefone == null ? "" : telefone);
        if (!semImovel) {
            spec = spec.param("codigo", imovelCodigo.trim());
        }
        return spec.query(Long.class).single() > 0;
    }

    @Override
    @Transactional
    public Lead save(Lead l) {
        String imovelId = null;
        if (l.imovelCodigo() != null && !l.imovelCodigo().isBlank()) {
            imovelId = jdbc.sql("SELECT id FROM imovel WHERE lower(codigo) = lower(:c)")
                    .param("c", l.imovelCodigo().trim())
                    .query(String.class).optional()
                    .orElseThrow(() -> new IllegalArgumentException("Imóvel não encontrado: " + l.imovelCodigo()));
        }
        jdbc.sql("""
                        INSERT INTO lead (id, protocolo, nome, email, telefone, mensagem, melhor_horario, origem,
                            imovel_id, pagina_origem, utm_source, utm_medium, utm_campaign, consentimento,
                            consentimento_versao, etapa, responsavel, criado_em, atualizado_em)
                        VALUES (:id, :protocolo, :nome, :email, :telefone, :mensagem, :melhorHorario, :origem,
                            :imovelId, :paginaOrigem, :utmSource, :utmMedium, :utmCampaign, :consentimento,
                            :consentimentoVersao, :etapa, :responsavel, :criadoEm, :atualizadoEm)
                        ON CONFLICT (id) DO UPDATE SET
                            nome = EXCLUDED.nome, email = EXCLUDED.email, telefone = EXCLUDED.telefone,
                            mensagem = EXCLUDED.mensagem, melhor_horario = EXCLUDED.melhor_horario,
                            origem = EXCLUDED.origem, imovel_id = EXCLUDED.imovel_id,
                            pagina_origem = EXCLUDED.pagina_origem, utm_source = EXCLUDED.utm_source,
                            utm_medium = EXCLUDED.utm_medium, utm_campaign = EXCLUDED.utm_campaign,
                            consentimento = EXCLUDED.consentimento,
                            consentimento_versao = EXCLUDED.consentimento_versao, etapa = EXCLUDED.etapa,
                            responsavel = EXCLUDED.responsavel, atualizado_em = EXCLUDED.atualizado_em
                        """)
                .param("id", l.id()).param("protocolo", l.protocolo()).param("nome", l.nome())
                .param("email", l.email()).param("telefone", l.telefone()).param("mensagem", l.mensagem())
                .param("melhorHorario", l.melhorHorario()).param("origem", Jdbc.nome(l.origem()))
                .param("imovelId", imovelId).param("paginaOrigem", l.paginaOrigem())
                .param("utmSource", l.utmSource()).param("utmMedium", l.utmMedium())
                .param("utmCampaign", l.utmCampaign()).param("consentimento", l.consentimento())
                .param("consentimentoVersao", l.consentimentoVersao()).param("etapa", Jdbc.nome(l.etapa()))
                .param("responsavel", l.responsavel())
                .param("criadoEm", l.criadoEm()).param("atualizadoEm", l.atualizadoEm())
                .update();
        return findById(l.id()).orElseThrow();
    }

    @Override
    @Transactional
    public void deleteById(String id) {
        jdbc.sql("DELETE FROM lead WHERE id = :id").param("id", id).update();
    }

    @Override
    public int proximaSequencia() {
        return Math.toIntExact(Jdbc.proximoValor(jdbc, "seq_lead_protocolo"));
    }
}
