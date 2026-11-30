package br.com.terranexo.persistencia;

import br.com.terranexo.broker.domain.Broker;
import br.com.terranexo.broker.domain.BrokerRepository;
import br.com.terranexo.broker.infrastructure.BrokerSeed;
import br.com.terranexo.owner.domain.OwnerRepository;
import br.com.terranexo.owner.infrastructure.OwnerSeed;
import br.com.terranexo.partner.domain.Partner;
import br.com.terranexo.partner.domain.PartnerRepository;
import br.com.terranexo.partner.infrastructure.PartnerSeed;
import br.com.terranexo.property.domain.Property;
import br.com.terranexo.property.domain.PropertyRepository;
import br.com.terranexo.property.infrastructure.PropertySeed;
import org.assertj.core.api.recursive.comparison.RecursiveComparisonConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Certifica que cada agregado sai do banco exatamente igual ao que entrou:
 * a carga inicial (gravada no PostgreSQL na subida) é relida e comparada campo a
 * campo, recursivamente, com os objetos originais — inclusive listas filhas,
 * ordem das mídias, documentação rural, contatos e histórico de status.
 */
@SpringBootTest
@ActiveProfiles("teste")
class RoundTripRepositoriosTest {

    /** Instantes comparados pelo momento (o banco devolve em UTC) e valores pelo número. */
    static final RecursiveComparisonConfiguration COMPARACAO = RecursiveComparisonConfiguration.builder()
            .withComparatorForType(Comparator.comparing(OffsetDateTime::toInstant), OffsetDateTime.class)
            .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
            .build();

    @Autowired BrokerRepository corretores;
    @Autowired PropertyRepository imoveis;
    @Autowired OwnerRepository proprietarios;
    @Autowired PartnerRepository parceiros;

    @Test
    void imoveisDaCargaInicialVoltamIdenticos() {
        for (Property original : PropertySeed.carregar()) {
            Property doBanco = imoveis.findById(original.id()).orElseThrow();
            assertThat(doBanco).as(original.codigo())
                    .usingRecursiveComparison(COMPARACAO).isEqualTo(original);
        }
    }

    @Test
    void corretoresDaCargaInicialVoltamIdenticos() {
        for (Broker original : BrokerSeed.carregar()) {
            Broker doBanco = corretores.findById(original.id()).orElseThrow();
            assertThat(doBanco).usingRecursiveComparison(COMPARACAO)
                    .ignoringFields("criadoEm", "atualizadoEm") // seed usa now()
                    .isEqualTo(original);
        }
    }

    @Test
    void proprietariosDaCargaInicialVoltamIdenticos() {
        OwnerSeed.carregar().forEach(original -> assertThat(proprietarios.findById(original.id()).orElseThrow())
                .usingRecursiveComparison(COMPARACAO).ignoringFields("criadoEm", "atualizadoEm")
                .isEqualTo(original));
    }

    @Test
    void parceirosDaCargaInicialVoltamIdenticos() {
        var seed = PartnerSeed.carregar();
        assertThat(seed).hasSize(77);
        for (Partner original : seed) {
            assertThat(parceiros.findById(original.id()).orElseThrow()).as(original.id())
                    .usingRecursiveComparison(COMPARACAO).isEqualTo(original);
        }
    }

    @Test
    void buscaPorCodigoSlugOuUrlPublica() {
        Property p = imoveis.findAll().get(0);
        assertThat(imoveis.findByCodeOrSlug(p.codigo())).map(Property::id).contains(p.id());
        assertThat(imoveis.findByCodeOrSlug(p.slug())).map(Property::id).contains(p.id());
        assertThat(imoveis.findByCodeOrSlug("titulo-antigo-" + p.codigo().toLowerCase()))
                .map(Property::id).contains(p.id());
        assertThat(imoveis.findByCodeOrSlug("nao-existe")).isEmpty();
    }
}
