package br.com.terranexo.broker.infrastructure;

import br.com.terranexo.broker.domain.Broker;
import br.com.terranexo.broker.domain.BrokerRepository;
import br.com.terranexo.shared.infrastructure.jdbc.Jdbc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Persistência PostgreSQL dos corretores: tabela {@code corretor} + filhas
 * {@code corretor_especialidade} e {@code corretor_regiao} (1FN).
 */
@Repository
public class JdbcBrokerRepository implements BrokerRepository {

    private static final String SELECT = """
            SELECT id, slug, nome, cargo, creci, foto, bio, email, telefone, ativo, criado_em, atualizado_em
            FROM corretor
            """;

    private final JdbcClient jdbc;

    public JdbcBrokerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Broker> findAll() {
        return carregar(SELECT + " ORDER BY id", Map.of(), null);
    }

    @Override
    public Optional<Broker> findById(String id) {
        return carregar(SELECT + " WHERE id = :v", Map.of("v", id), List.of(id)).stream().findFirst();
    }

    @Override
    public Optional<Broker> findBySlug(String slug) {
        Optional<String> id = jdbc.sql("SELECT id FROM corretor WHERE slug = :s").param("s", slug)
                .query(String.class).optional();
        return id.flatMap(this::findById);
    }

    @Override
    @Transactional
    public Broker save(Broker b) {
        jdbc.sql("""
                        INSERT INTO corretor (id, slug, nome, cargo, creci, foto, bio, email, telefone, ativo,
                                              criado_em, atualizado_em)
                        VALUES (:id, :slug, :nome, :cargo, :creci, :foto, :bio, :email, :telefone, :ativo,
                                :criadoEm, :atualizadoEm)
                        ON CONFLICT (id) DO UPDATE SET
                            slug = EXCLUDED.slug, nome = EXCLUDED.nome, cargo = EXCLUDED.cargo,
                            creci = EXCLUDED.creci, foto = EXCLUDED.foto, bio = EXCLUDED.bio,
                            email = EXCLUDED.email, telefone = EXCLUDED.telefone, ativo = EXCLUDED.ativo,
                            atualizado_em = EXCLUDED.atualizado_em
                        """)
                .param("id", b.id()).param("slug", b.slug()).param("nome", b.nome())
                .param("cargo", b.cargo()).param("creci", b.creci()).param("foto", b.foto())
                .param("bio", b.bio()).param("email", b.email()).param("telefone", b.telefone())
                .param("ativo", b.ativo()).param("criadoEm", b.criadoEm()).param("atualizadoEm", b.atualizadoEm())
                .update();
        Jdbc.substituirValores(jdbc, "corretor_especialidade", "corretor_id", "especialidade", b.id(), b.especialidades());
        Jdbc.substituirValores(jdbc, "corretor_regiao", "corretor_id", "regiao", b.id(), b.regioes());
        return findById(b.id()).orElseThrow();
    }

    @Override
    @Transactional
    public void deleteById(String id) {
        // Filhas saem por ON DELETE CASCADE; imóveis vinculados bloqueiam (ON DELETE RESTRICT).
        jdbc.sql("DELETE FROM corretor WHERE id = :id").param("id", id).update();
    }

    @Override
    public String proximoId() {
        return "cor-%03d".formatted(Jdbc.proximoValor(jdbc, "seq_corretor_id"));
    }

    private List<Broker> carregar(String sql, Map<String, ?> params, Collection<String> ids) {
        Map<String, List<String>> especialidades =
                Jdbc.carregarValores(jdbc, "corretor_especialidade", "corretor_id", "especialidade", ids);
        Map<String, List<String>> regioes =
                Jdbc.carregarValores(jdbc, "corretor_regiao", "corretor_id", "regiao", ids);
        return jdbc.sql(sql).params(params).query((rs, n) -> {
            String id = rs.getString("id");
            return new Broker(id, rs.getString("slug"), rs.getString("nome"), rs.getString("cargo"),
                    rs.getString("creci"), rs.getString("foto"), rs.getString("bio"),
                    List.copyOf(especialidades.getOrDefault(id, List.of())),
                    List.copyOf(regioes.getOrDefault(id, List.of())),
                    rs.getString("email"), rs.getString("telefone"), rs.getBoolean("ativo"),
                    Jdbc.instante(rs, "criado_em"), Jdbc.instante(rs, "atualizado_em"));
        }).list();
    }
}
