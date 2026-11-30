package br.com.terranexo.municipio.infrastructure;

import br.com.terranexo.municipio.domain.Municipio;
import br.com.terranexo.municipio.domain.MunicipioRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Persistência PostgreSQL da tabela {@code municipio}. */
@Repository
public class JdbcMunicipioRepository implements MunicipioRepository {

    private static final RowMapper<Municipio> MAPPER =
            (rs, n) -> new Municipio(rs.getLong("id"), rs.getString("nome"), rs.getString("uf"));

    private final JdbcClient jdbc;

    public JdbcMunicipioRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Municipio> findAll() {
        return jdbc.sql("SELECT id, nome, uf FROM municipio ORDER BY uf, nome").query(MAPPER).list();
    }

    @Override
    public Optional<Municipio> findById(long id) {
        return jdbc.sql("SELECT id, nome, uf FROM municipio WHERE id = :id").param("id", id).query(MAPPER).optional();
    }

    @Override
    public Optional<Municipio> findByNomeEUf(String nome, String uf) {
        return jdbc.sql("SELECT id, nome, uf FROM municipio WHERE lower(nome) = lower(:nome) AND uf = :uf")
                .param("nome", nome.trim())
                .param("uf", uf.trim().toUpperCase(Locale.ROOT))
                .query(MAPPER).optional();
    }

    @Override
    @Transactional
    public long obterOuCriar(String nome, String uf) {
        String n = nome.trim();
        String u = uf.trim().toUpperCase(Locale.ROOT);
        // ON CONFLICT DO NOTHING: duas requisições simultâneas criando o mesmo município não colidem.
        jdbc.sql("INSERT INTO municipio (nome, uf) VALUES (:nome, :uf) ON CONFLICT DO NOTHING")
                .param("nome", n).param("uf", u).update();
        return findByNomeEUf(n, u).orElseThrow().id();
    }

    @Override
    @Transactional
    public Municipio save(Municipio m) {
        String nome = m.nome().trim();
        String uf = m.uf().trim().toUpperCase(Locale.ROOT);
        if (m.id() == null) {
            Long id = jdbc.sql("INSERT INTO municipio (nome, uf) VALUES (:nome, :uf) RETURNING id")
                    .param("nome", nome).param("uf", uf).query(Long.class).single();
            return new Municipio(id, nome, uf);
        }
        jdbc.sql("UPDATE municipio SET nome = :nome, uf = :uf WHERE id = :id")
                .param("nome", nome).param("uf", uf).param("id", m.id()).update();
        return new Municipio(m.id(), nome, uf);
    }

    @Override
    @Transactional
    public void deleteById(long id) {
        jdbc.sql("DELETE FROM municipio WHERE id = :id").param("id", id).update();
    }

    @Override
    public long contarReferencias(long id) {
        return jdbc.sql("""
                        SELECT (SELECT count(*) FROM imovel WHERE municipio_id = :id)
                             + (SELECT count(*) FROM proprietario WHERE municipio_id = :id)
                             + (SELECT count(*) FROM parceiro WHERE municipio_id = :id)
                        """)
                .param("id", id).query(Long.class).single();
    }
}
