package br.com.terranexo.persistencia;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Certifica a estrutura do schema criado pelo Flyway no PostgreSQL real:
 * todas as tabelas esperadas, chave primária em todas, nenhuma coluna
 * multivalorada (1FN), chaves estrangeiras declaradas e indexadas.
 */
@SpringBootTest
@ActiveProfiles("teste")
class SchemaNormalizadoTest {

    static final List<String> TABELAS = List.of(
            "municipio", "corretor", "corretor_especialidade", "corretor_regiao",
            "imovel", "imovel_caracteristica", "imovel_midia", "imovel_urbano", "imovel_urbano_transporte",
            "imovel_rural", "imovel_rural_terreno", "imovel_rural_atividade", "imovel_rural_recurso_hidrico",
            "imovel_rural_cultura", "imovel_rural_benfeitoria", "imovel_rural_pecuaria",
            "imovel_rural_pecuaria_estrutura", "proprietario", "proprietario_imovel", "lead",
            "parceiro", "parceiro_titular", "parceiro_contato", "parceiro_status_historico", "carga_inicial");

    @Autowired
    JdbcClient jdbc;

    @Test
    void migracaoFlywayAplicadaComSucesso() {
        List<String> falhas = jdbc.sql("SELECT version FROM flyway_schema_history WHERE NOT success")
                .query(String.class).list();
        assertThat(falhas).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void todasAsTabelasExistem() {
        List<String> existentes = jdbc.sql("""
                        SELECT table_name FROM information_schema.tables
                        WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
                          AND table_name <> 'flyway_schema_history'
                        """).query(String.class).list();
        assertThat(existentes).containsExactlyInAnyOrderElementsOf(TABELAS);
    }

    @Test
    void todaTabelaTemChavePrimaria() {
        List<String> semPk = jdbc.sql("""
                        SELECT t.table_name FROM information_schema.tables t
                        WHERE t.table_schema = 'public' AND t.table_type = 'BASE TABLE'
                          AND NOT EXISTS (SELECT 1 FROM information_schema.table_constraints c
                                          WHERE c.table_schema = 'public' AND c.table_name = t.table_name
                                            AND c.constraint_type = 'PRIMARY KEY')
                        """).query(String.class).list();
        assertThat(semPk).as("tabelas sem chave primária").isEmpty();
    }

    @Test
    void nenhumaColunaMultivalorada_primeiraFormaNormal() {
        List<String> multivaloradas = jdbc.sql("""
                        SELECT table_name || '.' || column_name FROM information_schema.columns
                        WHERE table_schema = 'public'
                          AND (data_type IN ('ARRAY', 'json', 'jsonb', 'hstore') OR udt_name LIKE '\\_%')
                        """).query(String.class).list();
        assertThat(multivaloradas).as("colunas array/json violariam a 1FN").isEmpty();
    }

    @Test
    void relacionamentosSaoChavesEstrangeirasReais() {
        List<String> fks = jdbc.sql("""
                        SELECT tc.table_name || '.' || kcu.column_name || '->' || ccu.table_name
                        FROM information_schema.table_constraints tc
                        JOIN information_schema.key_column_usage kcu
                          ON kcu.constraint_name = tc.constraint_name AND kcu.table_schema = tc.table_schema
                        JOIN information_schema.constraint_column_usage ccu
                          ON ccu.constraint_name = tc.constraint_name AND ccu.table_schema = tc.table_schema
                        WHERE tc.constraint_type = 'FOREIGN KEY' AND tc.table_schema = 'public'
                        """).query(String.class).list();
        assertThat(fks).contains(
                "imovel.corretor_id->corretor",
                "imovel.municipio_id->municipio",
                "lead.imovel_id->imovel",
                "proprietario_imovel.proprietario_id->proprietario",
                "proprietario_imovel.imovel_id->imovel",
                "proprietario.municipio_id->municipio",
                "parceiro.municipio_id->municipio",
                "imovel_midia.imovel_id->imovel",
                "parceiro_contato.parceiro_id->parceiro");
    }

    @Test
    void todaChaveEstrangeiraEstaIndexada() {
        // Coluna FK que não é a primeira coluna de nenhum índice = varredura completa a cada JOIN/DELETE.
        List<String> semIndice = jdbc.sql("""
                        SELECT c.conrelid::regclass || '.' || a.attname
                        FROM pg_constraint c
                        JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
                        WHERE c.contype = 'f'
                          AND NOT EXISTS (SELECT 1 FROM pg_index i
                                          WHERE i.indrelid = c.conrelid AND i.indkey[0] = c.conkey[1])
                        """).query(String.class).list();
        assertThat(semIndice).as("chaves estrangeiras sem índice").isEmpty();
    }

    @Test
    void identificadoresSequenciaisVemDeSequences() {
        List<String> sequences = jdbc.sql("SELECT sequence_name FROM information_schema.sequences")
                .query(String.class).list();
        assertThat(sequences).contains("seq_corretor_id", "seq_proprietario_id", "seq_parceiro_id",
                "seq_imovel_codigo_urbano", "seq_imovel_codigo_rural", "seq_lead_protocolo");
    }
}
