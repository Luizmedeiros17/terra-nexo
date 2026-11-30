package br.com.terranexo.persistencia;

import br.com.terranexo.broker.domain.BrokerRepository;
import br.com.terranexo.lead.domain.LeadRepository;
import br.com.terranexo.owner.domain.OwnerRepository;
import br.com.terranexo.partner.domain.PartnerRepository;
import br.com.terranexo.property.domain.Category;
import br.com.terranexo.property.domain.PropertyRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sem conflito de chaves sob concorrência: 200 gerações simultâneas de cada
 * identificador sequencial (antes: maior-existente + 1, sujeito a corrida e a
 * reaproveitar ids excluídos) devem produzir valores todos distintos e acima
 * dos já gravados pela carga inicial.
 */
@SpringBootTest
@ActiveProfiles("teste")
class ConcorrenciaChavesTest {

    @Autowired BrokerRepository corretores;
    @Autowired OwnerRepository proprietarios;
    @Autowired PartnerRepository parceiros;
    @Autowired PropertyRepository imoveis;
    @Autowired LeadRepository leads;

    private List<String> gerarEmParalelo(Callable<String> gerador) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Future<String>> futuros = IntStream.range(0, 200).mapToObj(i -> pool.submit(gerador)).toList();
            List<String> valores = new java.util.ArrayList<>();
            for (Future<String> f : futuros) {
                valores.add(f.get());
            }
            return valores;
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void idsSequenciaisNuncaSeRepetem() throws Exception {
        assertThat(gerarEmParalelo(corretores::proximoId)).doesNotHaveDuplicates()
                .noneMatch(id -> corretores.findById(id).isPresent());
        assertThat(gerarEmParalelo(proprietarios::proximoId)).doesNotHaveDuplicates()
                .noneMatch(id -> proprietarios.findById(id).isPresent());
        assertThat(gerarEmParalelo(parceiros::proximoId)).doesNotHaveDuplicates()
                .noneMatch(id -> parceiros.findById(id).isPresent());
        assertThat(gerarEmParalelo(() -> imoveis.proximoCodigo(Category.RURAL))).doesNotHaveDuplicates()
                .noneMatch(c -> imoveis.findByCodeOrSlug(c).isPresent());
        assertThat(gerarEmParalelo(() -> String.valueOf(leads.proximaSequencia()))).doesNotHaveDuplicates();
    }
}
