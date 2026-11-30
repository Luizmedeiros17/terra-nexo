package br.com.terranexo.shared.infrastructure.jdbc;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Utilitários comuns dos repositórios JDBC.
 *
 * <p>Nomes de tabela/coluna passados aqui são sempre constantes do código — nunca
 * vêm de entrada do usuário — por isso podem ser concatenados ao SQL. Valores
 * são sempre parâmetros nomeados.</p>
 */
public final class Jdbc {

    private Jdbc() {
    }

    // ------------------------------------------------------------------
    // Leitura de colunas anuláveis
    // ------------------------------------------------------------------

    public static Double dbl(ResultSet rs, String coluna) throws SQLException {
        double v = rs.getDouble(coluna);
        return rs.wasNull() ? null : v;
    }

    public static Integer inteiro(ResultSet rs, String coluna) throws SQLException {
        int v = rs.getInt(coluna);
        return rs.wasNull() ? null : v;
    }

    public static Boolean bool(ResultSet rs, String coluna) throws SQLException {
        boolean v = rs.getBoolean(coluna);
        return rs.wasNull() ? null : v;
    }

    public static OffsetDateTime instante(ResultSet rs, String coluna) throws SQLException {
        return rs.getObject(coluna, OffsetDateTime.class);
    }

    public static LocalDate data(ResultSet rs, String coluna) throws SQLException {
        return rs.getObject(coluna, LocalDate.class);
    }

    public static <E extends Enum<E>> E enumOuNulo(Class<E> tipo, String valor) {
        return valor == null ? null : Enum.valueOf(tipo, valor);
    }

    public static String nome(Enum<?> valor) {
        return valor == null ? null : valor.name();
    }

    // ------------------------------------------------------------------
    // Sequences
    // ------------------------------------------------------------------

    /** Próximo valor de uma SEQUENCE — atômico mesmo com requisições simultâneas. */
    public static long proximoValor(JdbcClient jdbc, String sequence) {
        return jdbc.sql("SELECT nextval('" + sequence + "')").query(Long.class).single();
    }

    // ------------------------------------------------------------------
    // Tabelas filhas de valores simples (1FN: um valor por linha)
    // ------------------------------------------------------------------

    /**
     * Substitui todos os valores de uma tabela filha {@code (fk, posicao, coluna)}
     * pelos da coleção, preservando a ordem em {@code posicao}.
     */
    public static void substituirValores(JdbcClient jdbc, String tabela, String fk, String coluna,
                                         String id, Collection<String> valores) {
        jdbc.sql("DELETE FROM " + tabela + " WHERE " + fk + " = :id").param("id", id).update();
        inserirValores(jdbc, tabela, fk, coluna, id, valores);
    }

    public static void inserirValores(JdbcClient jdbc, String tabela, String fk, String coluna,
                                      String id, Collection<String> valores) {
        if (valores == null) {
            return;
        }
        int posicao = 0;
        for (String valor : valores) {
            jdbc.sql("INSERT INTO " + tabela + " (" + fk + ", posicao, " + coluna + ") VALUES (:id, :posicao, :valor)")
                    .param("id", id)
                    .param("posicao", posicao++)
                    .param("valor", valor)
                    .update();
        }
    }

    /**
     * Carrega os valores de uma tabela filha agrupados pelo id do pai, em ordem de posição.
     * Com {@code ids == null} carrega todos.
     */
    public static Map<String, List<String>> carregarValores(JdbcClient jdbc, String tabela, String fk, String coluna,
                                                            Collection<String> ids) {
        return carregarFilhos(jdbc, "SELECT " + fk + " AS pai, " + coluna + " AS valor FROM " + tabela,
                fk, ids, (rs, n) -> rs.getString("valor"));
    }

    /**
     * Executa {@code select} (que deve expor a coluna {@code pai}) filtrando por
     * {@code fk IN (:ids)} quando há ids, ordena por pai e posição e agrupa por pai.
     */
    public static <T> Map<String, List<T>> carregarFilhos(JdbcClient jdbc, String select, String fk,
                                                          Collection<String> ids,
                                                          org.springframework.jdbc.core.RowMapper<T> mapper) {
        if (ids != null && ids.isEmpty()) {
            return Map.of();
        }
        String sql = select + (ids == null ? "" : " WHERE " + fk + " IN (:ids)") + " ORDER BY " + fk + ", posicao";
        JdbcClient.StatementSpec spec = jdbc.sql(sql);
        if (ids != null) {
            spec = spec.param("ids", ids);
        }
        Map<String, List<T>> porPai = new HashMap<>();
        spec.query((rs, n) -> {
            porPai.computeIfAbsent(rs.getString("pai"), k -> new ArrayList<>()).add(mapper.mapRow(rs, n));
            return null;
        }).list();
        return porPai;
    }

    /** Indexa uma lista por chave mantendo a ordem original. */
    public static <K, T> Map<K, T> indexar(List<T> itens, Function<T, K> chave) {
        Map<K, T> mapa = new LinkedHashMap<>();
        itens.forEach(i -> mapa.put(chave.apply(i), i));
        return mapa;
    }
}
