package br.com.terranexo.shared.infrastructure;

import br.com.terranexo.broker.domain.BrokerRepository;
import br.com.terranexo.broker.infrastructure.BrokerSeed;
import br.com.terranexo.owner.domain.OwnerRepository;
import br.com.terranexo.owner.infrastructure.OwnerSeed;
import br.com.terranexo.partner.domain.PartnerRepository;
import br.com.terranexo.partner.infrastructure.PartnerSeed;
import br.com.terranexo.property.domain.PropertyRepository;
import br.com.terranexo.property.infrastructure.PropertySeed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Carga inicial do banco e sincronização das sequences.
 *
 * <p>Roda depois das migrations Flyway e antes do servidor HTTP aceitar
 * requisições ({@link SmartInitializingSingleton}). Cada módulo é carregado
 * <b>uma única vez</b> — registrado na tabela {@code carga_inicial} —, então
 * excluir registros de exemplo pelo painel não faz com que reapareçam no
 * próximo reinício. Um advisory lock impede carga dupla se duas instâncias
 * subirem ao mesmo tempo.</p>
 *
 * <p>Ordem respeita as chaves estrangeiras: corretores → imóveis →
 * proprietários → parceiros.</p>
 */
@Component
public class CargaInicialBanco implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(CargaInicialBanco.class);
    private static final long CHAVE_LOCK = 7_406_202_601L;

    /**
     * Para cada sequence: tabela, coluna e regex que extrai o número do
     * identificador. A sequence é posicionada após o maior número existente.
     */
    private static final List<String[]> SEQUENCES = List.of(
            new String[]{"seq_corretor_id", "corretor", "id", "^cor-([0-9]+)$"},
            new String[]{"seq_proprietario_id", "proprietario", "id", "^prop-([0-9]+)$"},
            new String[]{"seq_parceiro_id", "parceiro", "id", "^prt-([0-9]+)$"},
            new String[]{"seq_imovel_codigo_urbano", "imovel", "codigo", "^URB-([0-9]+)$"},
            new String[]{"seq_imovel_codigo_rural", "imovel", "codigo", "^RUR-([0-9]+)$"},
            new String[]{"seq_lead_protocolo", "lead", "protocolo", "^TN-[0-9]+-([0-9]+)$"});

    private final JdbcClient jdbc;
    private final TransactionTemplate transacao;
    private final BrokerRepository corretores;
    private final PropertyRepository imoveis;
    private final OwnerRepository proprietarios;
    private final PartnerRepository parceiros;
    private final boolean habilitada;

    public CargaInicialBanco(JdbcClient jdbc, TransactionTemplate transacao, BrokerRepository corretores,
                             PropertyRepository imoveis, OwnerRepository proprietarios, PartnerRepository parceiros,
                             @Value("${terranexo.carga-inicial.habilitada:true}") boolean habilitada) {
        this.jdbc = jdbc;
        this.transacao = transacao;
        this.corretores = corretores;
        this.imoveis = imoveis;
        this.proprietarios = proprietarios;
        this.parceiros = parceiros;
        this.habilitada = habilitada;
    }

    @Override
    public void afterSingletonsInstantiated() {
        transacao.executeWithoutResult(status -> {
            jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(:k)) bloqueio").param("k", CHAVE_LOCK)
                    .query(Integer.class).single();
            if (habilitada) {
                carregar("corretores", () -> BrokerSeed.carregar().forEach(corretores::save));
                carregar("imoveis", () -> PropertySeed.carregar().forEach(imoveis::save));
                carregar("proprietarios", () -> OwnerSeed.carregar().forEach(proprietarios::save));
                carregar("parceiros", () -> PartnerSeed.carregar().forEach(parceiros::save));
            }
            sincronizarSequences();
        });
    }

    private void carregar(String modulo, Runnable carga) {
        boolean executada = jdbc.sql("SELECT count(*) FROM carga_inicial WHERE modulo = :m")
                .param("m", modulo).query(Long.class).single() > 0;
        if (executada) {
            return;
        }
        carga.run();
        jdbc.sql("INSERT INTO carga_inicial (modulo) VALUES (:m)").param("m", modulo).update();
        log.info("Carga inicial executada: {}", modulo);
    }

    /**
     * Garante que o próximo valor de cada sequence fique acima de todos os
     * identificadores já gravados (inclusive os da carga inicial, que têm id
     * explícito) — elimina colisão de chave primária/única.
     */
    private void sincronizarSequences() {
        for (String[] s : SEQUENCES) {
            String sequence = s[0];
            String sql = """
                    SELECT setval('%1$s', GREATEST(
                        COALESCE((SELECT max((substring(%3$s FROM '%4$s'))::bigint) FROM %2$s), 0),
                        (SELECT CASE WHEN is_called THEN last_value ELSE last_value - 1 END FROM %1$s)
                    ) + 1, false)
                    """.formatted(sequence, s[1], s[2], s[3]);
            jdbc.sql(sql).query(Long.class).single();
        }
    }
}
