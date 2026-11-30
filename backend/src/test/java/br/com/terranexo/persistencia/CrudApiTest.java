package br.com.terranexo.persistencia;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CRUD completo (Create, Read, Update, Delete) de cada recurso pela API real,
 * gravando no PostgreSQL, e verificação direta nas tabelas. Cada teste roda numa
 * transação desfeita ao final — o banco de testes não acumula lixo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("teste")
@Transactional
class CrudApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient jdbc;

    // ------------------------------------------------------------------ utilitários

    JsonNode chamar(org.springframework.test.web.servlet.RequestBuilder req, ResultMatcher esperado) throws Exception {
        String corpo = mvc.perform(req).andExpect(esperado).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return corpo.isBlank() ? null : json.readTree(corpo);
    }

    JsonNode postar(String url, String corpo, ResultMatcher esperado) throws Exception {
        return chamar(post(url).contentType(MediaType.APPLICATION_JSON).content(corpo), esperado);
    }

    JsonNode alterar(String url, String corpo, ResultMatcher esperado) throws Exception {
        return chamar(put(url).contentType(MediaType.APPLICATION_JSON).content(corpo), esperado);
    }

    long linhas(String sql, Object... params) {
        var spec = jdbc.sql(sql);
        for (int i = 0; i < params.length; i++) {
            spec = spec.param(i + 1, params[i]);
        }
        return spec.query(Long.class).single();
    }

    static String imovelRural(String titulo, String corretorSlug) {
        return """
                {"categoria":"RURAL","tipo":"Fazenda","finalidade":"VENDA","situacao":"RASCUNHO",
                 "titulo":"%s","descricao":"Teste de persistência",
                 "valores":{"preco":1500000.50,"exibirPreco":true},
                 "areas":{"valor":120.5,"unidade":"ha"},
                 "ambientes":{"dormitorios":3,"suites":1,"banheiros":2,"vagas":4},
                 "endereco":{"uf":"MG","municipio":"Unaí","exposicao":"SOMENTE_MUNICIPIO"},
                 "caracteristicas":["Curral","Represa"],
                 "corretorSlug":"%s","aceitaFinanciamento":true,
                 "rural":{"areaProdutivaHa":100,"areaPastagemHa":50,"areaCultivadaHa":40,"areaMataHa":20,
                   "terreno":["Plano"],"atividades":["Pecuária"],"recursosHidricos":["Rio","Represa"],
                   "culturas":[{"nome":"Soja","areaHa":40}],
                   "pecuaria":{"tipoCriacao":"Corte","capacidadeCabecas":300,"divisoesPasto":6,"estruturas":["Curral"]},
                   "benfeitorias":[{"tipo":"Casa sede","quantidade":1,"areaM2":200}],
                   "acesso":{"tipoAcesso":"Asfalto","distanciaAsfaltoKm":2,"distanciaCidadeKm":20,"acessoAnoTodo":true},
                   "documentacao":{"carInformado":true,"matriculaNumero":"12.345"}}}
                """.formatted(titulo, corretorSlug);
    }

    // ------------------------------------------------------------------ imóveis

    @Test
    void crudImovelComTodasAsTabelasFilhas() throws Exception {
        JsonNode criado = postar("/api/v1/admin/properties", imovelRural("Fazenda CRUD", "luiz-medeiros"),
                status().isCreated());
        String id = criado.get("id").asText();
        String codigo = criado.get("codigo").asText();
        assertThat(codigo).matches("RUR-\\d{6}");

        assertThat(linhas("SELECT count(*) FROM imovel WHERE id = ?", id)).isEqualTo(1);
        assertThat(linhas("SELECT area_total_m2::bigint FROM imovel WHERE id = ?", id)).isEqualTo(1_205_000);
        assertThat(linhas("SELECT count(*) FROM imovel_caracteristica WHERE imovel_id = ?", id)).isEqualTo(2);
        assertThat(linhas("SELECT count(*) FROM imovel_rural_cultura WHERE imovel_id = ?", id)).isEqualTo(1);
        assertThat(linhas("SELECT count(*) FROM imovel_rural_pecuaria_estrutura WHERE imovel_id = ?", id)).isEqualTo(1);
        assertThat(linhas("SELECT count(*) FROM imovel_rural_recurso_hidrico WHERE imovel_id = ?", id)).isEqualTo(2);

        JsonNode lido = chamar(get("/api/v1/admin/properties/" + id), status().isOk());
        assertThat(lido.toString()).contains("Fazenda CRUD", "Luiz Medeiros");

        alterar("/api/v1/admin/properties/" + id,
                imovelRural("Fazenda CRUD alterada", "eduardo-salles").replace("\"Curral\",\"Represa\"", "\"Curral\""),
                status().isOk());
        assertThat(linhas("SELECT count(*) FROM imovel_caracteristica WHERE imovel_id = ?", id)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT c.slug FROM imovel i JOIN corretor c ON c.id = i.corretor_id WHERE i.id = ?")
                .param(1, id).query(String.class).single()).isEqualTo("eduardo-salles");

        chamar(delete("/api/v1/admin/properties/" + id), status().isNoContent());
        chamar(get("/api/v1/admin/properties/" + id), status().isNotFound());
        assertThat(linhas("SELECT count(*) FROM imovel_rural WHERE imovel_id = ?", id))
                .as("filhas removidas em cascata").isZero();
    }

    @Test
    void imovelVinculaProprietariosERetornaTodosOsRelacionamentos() throws Exception {
        String corpo = imovelRural("Fazenda com Donos", "luiz-medeiros")
                .replace("\"aceitaFinanciamento\":true", "\"aceitaFinanciamento\":true,\"proprietarioIds\":[\"prop-001\",\"prop-002\"]");
        JsonNode criado = postar("/api/v1/admin/properties", corpo, status().isCreated());
        String id = criado.get("id").asText();
        String codigo = criado.get("codigo").asText();
        assertThat(linhas("SELECT count(*) FROM proprietario_imovel WHERE imovel_id = ?", id)).isEqualTo(2);

        postar("/api/v1/admin/leads", """
                {"nome":"Interessado","email":"i@t.com","telefone":"38999990000","imovelCodigo":"%s"}"""
                .formatted(codigo), status().isCreated());

        // Detalhe e relacionamentos aceitam o código público no lugar do id.
        JsonNode edicao = chamar(get("/api/v1/admin/properties/" + codigo), status().isOk());
        assertThat(edicao.get("proprietarioIds").toString()).contains("prop-001", "prop-002");

        JsonNode rel = chamar(get("/api/v1/admin/properties/" + codigo + "/relacionamentos"), status().isOk());
        assertThat(rel.at("/imovel/id").asText()).isEqualTo(id);
        assertThat(rel.at("/corretor/slug").asText()).isEqualTo("luiz-medeiros");
        assertThat(rel.at("/municipio/nome").asText()).isEqualTo("Unaí");
        assertThat(rel.get("proprietarios")).hasSize(2);
        assertThat(rel.get("leads")).hasSize(1);

        // Edição troca o conjunto de proprietários; o proprietário passa a listar o imóvel.
        alterar("/api/v1/admin/properties/" + id, corpo.replace("[\"prop-001\",\"prop-002\"]", "[\"prop-003\"]"),
                status().isOk());
        assertThat(jdbc.sql("SELECT proprietario_id FROM proprietario_imovel WHERE imovel_id = ?")
                .param(1, id).query(String.class).list()).containsExactly("prop-003");
        assertThat(chamar(get("/api/v1/admin/owners/prop-003"), status().isOk()).toString()).contains(codigo);

        // Corpo sem proprietarioIds mantém os vínculos.
        alterar("/api/v1/admin/properties/" + id, imovelRural("Fazenda com Donos", "luiz-medeiros"), status().isOk());
        assertThat(linhas("SELECT count(*) FROM proprietario_imovel WHERE imovel_id = ?", id)).isEqualTo(1);

        postar("/api/v1/admin/properties", corpo.replace("prop-001", "prop-999"), status().isBadRequest());
        chamar(get("/api/v1/admin/properties/URB-999999/relacionamentos"), status().isNotFound());
    }

    @Test
    void imovelComCorretorInexistenteEhRecusado() throws Exception {
        postar("/api/v1/admin/properties", imovelRural("Fazenda X", "nao-existe"), status().isBadRequest());
    }

    @Test
    void slugRepetidoRecebeSufixoSemConflitoDeChave() throws Exception {
        JsonNode a = postar("/api/v1/admin/properties", imovelRural("Fazenda Gemea", "luiz-medeiros"), status().isCreated());
        JsonNode b = postar("/api/v1/admin/properties", imovelRural("Fazenda Gemea", "luiz-medeiros"), status().isCreated());
        assertThat(a.get("slug").asText()).isNotEqualTo(b.get("slug").asText());
        assertThat(b.get("slug").asText()).endsWith(b.get("codigo").asText().toLowerCase());
    }

    // ------------------------------------------------------------------ corretores

    @Test
    void crudCorretor() throws Exception {
        String corpo = """
                {"nome":"Corretor de Teste","cargo":"Consultor","creci":"CRECI-MG 1","especialidades":["Rural","Urbano"],
                 "regioes":["Unaí"],"email":"c@t.com","ativo":true}""";
        JsonNode criado = postar("/api/v1/admin/brokers", corpo, status().isCreated());
        String id = criado.get("id").asText();
        assertThat(id).matches("cor-\\d{3}");
        assertThat(linhas("SELECT count(*) FROM corretor_especialidade WHERE corretor_id = ?", id)).isEqualTo(2);

        alterar("/api/v1/admin/brokers/" + id, corpo.replace("\"Rural\",\"Urbano\"", "\"Avaliação\""), status().isOk());
        assertThat(linhas("SELECT count(*) FROM corretor_especialidade WHERE corretor_id = ?", id)).isEqualTo(1);
        assertThat(chamar(get("/api/v1/admin/brokers/" + id), status().isOk()).toString()).contains("Avaliação");

        chamar(delete("/api/v1/admin/brokers/" + id), status().isNoContent());
        chamar(get("/api/v1/admin/brokers/" + id), status().isNotFound());
        assertThat(linhas("SELECT count(*) FROM corretor_regiao WHERE corretor_id = ?", id)).isZero();
    }

    @Test
    void corretorComImoveisNaoPodeSerExcluido() throws Exception {
        // eduardo-salles (cor-005) é responsável por imóveis da carga inicial
        JsonNode erro = chamar(delete("/api/v1/admin/brokers/cor-005"), status().isConflict());
        assertThat(erro.get("erro").asText()).contains("Transfira");
        assertThat(linhas("SELECT count(*) FROM corretor WHERE id = 'cor-005'")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ proprietários

    static String proprietario(String doc, String vinculos) {
        return """
                {"tipoPessoa":"FISICA","nome":"Proprietário Teste","documento":"%s","municipio":"Paracatu","uf":"MG",
                 "imoveisVinculados":%s}""".formatted(doc, vinculos);
    }

    @Test
    void crudProprietarioComVinculoNN() throws Exception {
        JsonNode criado = postar("/api/v1/admin/owners", proprietario("111.222.333-44", "[\"RUR-000210\"]"),
                status().isCreated());
        String id = criado.get("id").asText();
        assertThat(linhas("SELECT count(*) FROM proprietario_imovel WHERE proprietario_id = ?", id)).isEqualTo(1);

        alterar("/api/v1/admin/owners/" + id, proprietario("111.222.333-44", "[\"RUR-000210\",\"URB-000101\"]"),
                status().isOk());
        assertThat(linhas("SELECT count(*) FROM proprietario_imovel WHERE proprietario_id = ?", id)).isEqualTo(2);
        assertThat(chamar(get("/api/v1/admin/owners/" + id), status().isOk()).toString()).contains("URB-000101");

        chamar(delete("/api/v1/admin/owners/" + id), status().isNoContent());
        chamar(get("/api/v1/admin/owners/" + id), status().isNotFound());
        assertThat(linhas("SELECT count(*) FROM proprietario_imovel WHERE proprietario_id = ?", id)).isZero();
        assertThat(linhas("SELECT count(*) FROM imovel WHERE codigo = 'RUR-000210'"))
                .as("imóvel permanece").isEqualTo(1);
    }

    @Test
    void documentoDuplicadoEhConflitoMesmoComMascaraDiferente() throws Exception {
        postar("/api/v1/admin/owners", proprietario("555.666.777-88", "[]"), status().isCreated());
        postar("/api/v1/admin/owners", proprietario("55566677788", "[]"), status().isConflict());
    }

    @Test
    void vinculoComImovelInexistenteEhRecusado() throws Exception {
        postar("/api/v1/admin/owners", proprietario("", "[\"RUR-999999\"]"), status().isBadRequest());
    }

    // ------------------------------------------------------------------ leads

    @Test
    void crudLeadEExclusaoDoImovelPreservaOLead() throws Exception {
        JsonNode imovel = postar("/api/v1/admin/properties", imovelRural("Fazenda do Lead", "luiz-medeiros"),
                status().isCreated());
        String codigo = imovel.get("codigo").asText();

        JsonNode lead = postar("/api/v1/admin/leads", """
                {"nome":"Lead Teste","email":"lead@teste.com","telefone":"38999990000","imovelCodigo":"%s"}"""
                .formatted(codigo), status().isCreated());
        String id = lead.get("id").asText();
        assertThat(lead.get("protocolo").asText()).matches("TN-\\d{4}-\\d{4,}");

        alterar("/api/v1/admin/leads/" + id, """
                {"nome":"Lead Alterado","email":"lead@teste.com","telefone":"38999990000","imovelCodigo":"%s"}"""
                .formatted(codigo), status().isOk());
        chamar(patch("/api/v1/admin/leads/" + id + "/etapa").contentType(MediaType.APPLICATION_JSON)
                .content("{\"etapa\":\"QUALIFICADO\",\"responsavel\":\"Luiz Medeiros\"}"), status().isOk());
        assertThat(jdbc.sql("SELECT etapa FROM lead WHERE id = ?").param(1, id).query(String.class).single())
                .isEqualTo("QUALIFICADO");

        chamar(delete("/api/v1/admin/properties/" + imovel.get("id").asText()), status().isNoContent());
        assertThat(linhas("SELECT count(*) FROM lead WHERE id = ? AND imovel_id IS NULL", id))
                .as("lead mantido, vínculo anulado (ON DELETE SET NULL)").isEqualTo(1);

        chamar(delete("/api/v1/admin/leads/" + id), status().isNoContent());
        chamar(get("/api/v1/admin/leads/" + id), status().isNotFound());
    }

    @Test
    void leadParaImovelInexistenteEhRecusado() throws Exception {
        postar("/api/v1/admin/leads", """
                {"nome":"X","email":"x@x.com","telefone":"38999990000","imovelCodigo":"URB-999999"}""",
                status().isBadRequest());
    }

    // ------------------------------------------------------------------ parceiros

    @Test
    void crudParceiroComTitularesContatosEHistorico() throws Exception {
        String corpo = """
                {"municipio":"Formosa","uf":"GO","setor":"IRRIGACAO","nomeFantasia":"Irriga Teste","cnpj":"11.222.333/0001-81",
                 "titulares":[{"nome":"Fulano","cpfMascarado":"***.111.222-**","principal":true}],
                 "contatos":[{"tipo":"WHATSAPP","valor":"(61) 99999-0000","principal":true},
                             {"tipo":"EMAIL","valor":"a@b.com","principal":false}]}""";
        JsonNode criado = postar("/api/v1/admin/partners", corpo, status().isCreated());
        String id = criado.get("id").asText();
        assertThat(linhas("SELECT count(*) FROM parceiro_contato WHERE parceiro_id = ?", id)).isEqualTo(2);
        assertThat(linhas("SELECT count(*) FROM parceiro_status_historico WHERE parceiro_id = ?", id)).isEqualTo(1);

        chamar(patch("/api/v1/admin/partners/" + id + "/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"CONTATADO\",\"responsavel\":\"Luiz\",\"observacao\":\"ligação\"}"),
                status().isOk());
        assertThat(linhas("SELECT count(*) FROM parceiro_status_historico WHERE parceiro_id = ?", id)).isEqualTo(2);

        alterar("/api/v1/admin/partners/" + id, corpo.replace("Irriga Teste", "Irriga Alterada"), status().isOk());
        assertThat(linhas("SELECT count(*) FROM parceiro_status_historico WHERE parceiro_id = ?", id))
                .as("edição cadastral não apaga o histórico").isEqualTo(2);

        postar("/api/v1/admin/partners", corpo.replace("11.222.333/0001-81", "11222333000181"), status().isConflict());

        chamar(delete("/api/v1/admin/partners/" + id), status().isNoContent());
        chamar(get("/api/v1/admin/partners/" + id), status().isNotFound());
        assertThat(linhas("SELECT count(*) FROM parceiro_titular WHERE parceiro_id = ?", id)).isZero();
    }

    // ------------------------------------------------------------------ municípios

    @Test
    void crudMunicipioEBloqueioQuandoEmUso() throws Exception {
        JsonNode criado = postar("/api/v1/admin/municipios", "{\"nome\":\"Buritis\",\"uf\":\"mg\"}", status().isCreated());
        long id = criado.get("id").asLong();
        assertThat(criado.get("uf").asText()).isEqualTo("MG");
        postar("/api/v1/admin/municipios", "{\"nome\":\"BURITIS\",\"uf\":\"MG\"}", status().isConflict());
        alterar("/api/v1/admin/municipios/" + id, "{\"nome\":\"Buritis de Minas\",\"uf\":\"MG\"}", status().isOk());
        chamar(delete("/api/v1/admin/municipios/" + id), status().isNoContent());
        chamar(get("/api/v1/admin/municipios/" + id), status().isNotFound());

        long unai = jdbc.sql("SELECT id FROM municipio WHERE nome = 'Unaí'").query(Long.class).single();
        chamar(delete("/api/v1/admin/municipios/" + unai), status().isConflict());
    }
}
