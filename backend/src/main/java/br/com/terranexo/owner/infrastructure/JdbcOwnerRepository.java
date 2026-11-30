package br.com.terranexo.owner.infrastructure;

import br.com.terranexo.municipio.domain.MunicipioRepository;
import br.com.terranexo.owner.domain.Owner;
import br.com.terranexo.owner.domain.OwnerRepository;
import br.com.terranexo.shared.infrastructure.jdbc.Jdbc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Persistência PostgreSQL dos proprietários: tabela {@code proprietario} e a
 * associação N:N {@code proprietario_imovel} — o vínculo com imóveis é agora
 * chave estrangeira real (antes era uma lista de códigos em texto, sem garantia
 * de que o imóvel existisse).
 */
@Repository
public class JdbcOwnerRepository implements OwnerRepository {

    private static final String SELECT = """
            SELECT p.*, m.nome AS municipio_nome, m.uf AS municipio_uf
            FROM proprietario p
            JOIN municipio m ON m.id = p.municipio_id
            """;

    private final JdbcClient jdbc;
    private final MunicipioRepository municipios;

    public JdbcOwnerRepository(JdbcClient jdbc, MunicipioRepository municipios) {
        this.jdbc = jdbc;
        this.municipios = municipios;
    }

    @Override
    public List<Owner> findAll() {
        return carregar(SELECT + " ORDER BY p.id", Map.of(), null);
    }

    @Override
    public Optional<Owner> findById(String id) {
        return carregar(SELECT + " WHERE p.id = :id", Map.of("id", id), List.of(id)).stream().findFirst();
    }

    @Override
    public Optional<Owner> findByDocumento(String documento) {
        if (documento == null || documento.replaceAll("\\D", "").isEmpty()) {
            return Optional.empty();
        }
        return jdbc.sql("""
                        SELECT id FROM proprietario
                        WHERE regexp_replace(documento, '[^0-9]', '', 'g') = :d
                        """)
                .param("d", documento.replaceAll("\\D", ""))
                .query(String.class).optional()
                .flatMap(this::findById);
    }

    @Override
    @Transactional
    public Owner save(Owner o) {
        Owner.Address e = o.endereco();
        long municipioId = municipios.obterOuCriar(e.municipio(), e.uf());
        jdbc.sql("""
                        INSERT INTO proprietario (id, tipo_pessoa, nome, documento, email, telefone,
                            telefone_alternativo, municipio_id, logradouro, numero, complemento, bairro, cep,
                            observacoes, criado_em, atualizado_em)
                        VALUES (:id, :tipo, :nome, :documento, :email, :telefone, :telefoneAlt, :municipioId,
                            :logradouro, :numero, :complemento, :bairro, :cep, :observacoes, :criadoEm, :atualizadoEm)
                        ON CONFLICT (id) DO UPDATE SET
                            tipo_pessoa = EXCLUDED.tipo_pessoa, nome = EXCLUDED.nome,
                            documento = EXCLUDED.documento, email = EXCLUDED.email, telefone = EXCLUDED.telefone,
                            telefone_alternativo = EXCLUDED.telefone_alternativo,
                            municipio_id = EXCLUDED.municipio_id, logradouro = EXCLUDED.logradouro,
                            numero = EXCLUDED.numero, complemento = EXCLUDED.complemento, bairro = EXCLUDED.bairro,
                            cep = EXCLUDED.cep, observacoes = EXCLUDED.observacoes,
                            atualizado_em = EXCLUDED.atualizado_em
                        """)
                .param("id", o.id()).param("tipo", Jdbc.nome(o.tipoPessoa())).param("nome", o.nome())
                .param("documento", o.documento()).param("email", o.email()).param("telefone", o.telefone())
                .param("telefoneAlt", o.telefoneAlternativo()).param("municipioId", municipioId)
                .param("logradouro", e.logradouro()).param("numero", e.numero())
                .param("complemento", e.complemento()).param("bairro", e.bairro()).param("cep", e.cep())
                .param("observacoes", o.observacoes())
                .param("criadoEm", o.criadoEm()).param("atualizadoEm", o.atualizadoEm())
                .update();

        jdbc.sql("DELETE FROM proprietario_imovel WHERE proprietario_id = :id").param("id", o.id()).update();
        int posicao = 0;
        for (String codigo : codigosUnicos(o.imoveisVinculados())) {
            String imovelId = jdbc.sql("SELECT id FROM imovel WHERE lower(codigo) = lower(:c)").param("c", codigo)
                    .query(String.class).optional()
                    .orElseThrow(() -> new IllegalArgumentException("Imóvel não encontrado para vínculo: " + codigo));
            jdbc.sql("""
                            INSERT INTO proprietario_imovel (proprietario_id, imovel_id, posicao)
                            VALUES (:p, :i, :pos)
                            """)
                    .param("p", o.id()).param("i", imovelId).param("pos", posicao++).update();
        }
        return findById(o.id()).orElseThrow();
    }

    @Override
    @Transactional
    public void deleteById(String id) {
        // Vínculos com imóveis saem por ON DELETE CASCADE (os imóveis permanecem).
        jdbc.sql("DELETE FROM proprietario WHERE id = :id").param("id", id).update();
    }

    @Override
    public List<Owner> findByImovelId(String imovelId) {
        List<String> ids = jdbc.sql("SELECT proprietario_id FROM proprietario_imovel WHERE imovel_id = :i ORDER BY proprietario_id")
                .param("i", imovelId).query(String.class).list();
        if (ids.isEmpty()) {
            return List.of();
        }
        return carregar(SELECT + " WHERE p.id IN (:ids) ORDER BY p.nome", Map.of("ids", ids), ids);
    }

    @Override
    @Transactional
    public void definirProprietariosDoImovel(String imovelId, Collection<String> proprietarioIds) {
        Set<String> novos = new LinkedHashSet<>();
        if (proprietarioIds != null) {
            proprietarioIds.stream().filter(id -> id != null && !id.isBlank()).map(String::trim).forEach(novos::add);
        }
        for (String id : novos) {
            boolean existe = jdbc.sql("SELECT count(*) FROM proprietario WHERE id = :id").param("id", id)
                    .query(Long.class).single() > 0;
            if (!existe) {
                throw new IllegalArgumentException("Proprietário não encontrado: " + id);
            }
        }
        if (novos.isEmpty()) {
            jdbc.sql("DELETE FROM proprietario_imovel WHERE imovel_id = :i").param("i", imovelId).update();
            return;
        }
        jdbc.sql("DELETE FROM proprietario_imovel WHERE imovel_id = :i AND proprietario_id NOT IN (:ids)")
                .param("i", imovelId).param("ids", novos).update();
        for (String id : novos) {
            // Novo vínculo entra no fim da lista de imóveis do proprietário (posicao = maior + 1).
            jdbc.sql("""
                            INSERT INTO proprietario_imovel (proprietario_id, imovel_id, posicao)
                            SELECT :p, :i, COALESCE(MAX(posicao) + 1, 0) FROM proprietario_imovel WHERE proprietario_id = :p
                            ON CONFLICT (proprietario_id, imovel_id) DO NOTHING
                            """)
                    .param("p", id).param("i", imovelId).update();
        }
    }

    @Override
    public String proximoId() {
        return "prop-%03d".formatted(Jdbc.proximoValor(jdbc, "seq_proprietario_id"));
    }

    private static Set<String> codigosUnicos(List<String> codigos) {
        Set<String> unicos = new LinkedHashSet<>();
        if (codigos != null) {
            codigos.stream().filter(c -> c != null && !c.isBlank())
                    .map(c -> c.trim().toUpperCase())
                    .forEach(unicos::add);
        }
        return unicos;
    }

    private List<Owner> carregar(String sql, Map<String, ?> params, Collection<String> ids) {
        Map<String, List<String>> vinculos = Jdbc.carregarFilhos(jdbc, """
                        SELECT pi.proprietario_id AS pai, pi.posicao, i.codigo
                        FROM proprietario_imovel pi JOIN imovel i ON i.id = pi.imovel_id""",
                "pi.proprietario_id", ids, (rs, n) -> rs.getString("codigo"));
        return jdbc.sql(sql).params(params).query((rs, n) -> {
            String id = rs.getString("id");
            return new Owner(id, Owner.TipoPessoa.valueOf(rs.getString("tipo_pessoa")), rs.getString("nome"),
                    rs.getString("documento"), rs.getString("email"), rs.getString("telefone"),
                    rs.getString("telefone_alternativo"),
                    new Owner.Address(rs.getString("municipio_nome"), rs.getString("municipio_uf"),
                            rs.getString("logradouro"), rs.getString("numero"), rs.getString("complemento"),
                            rs.getString("bairro"), rs.getString("cep")),
                    List.copyOf(vinculos.getOrDefault(id, List.of())),
                    rs.getString("observacoes"),
                    Jdbc.instante(rs, "criado_em"), Jdbc.instante(rs, "atualizado_em"));
        }).list();
    }
}
