package br.com.terranexo.partner.domain;

import java.util.List;
import java.util.Optional;

/**
 * Porta de acesso à base de prospecção. Implementação: PostgreSQL
 * ({@code JdbcPartnerRepository}, schema em
 * {@code src/main/resources/db/migration}) — os pacotes {@code application} e
 * {@code api} não dependem da tecnologia de persistência.
 */
public interface PartnerRepository {

    List<Partner> findAll();

    Optional<Partner> findById(String id);

    /** Busca pelo CNPJ comparando só os dígitos (ignora a máscara). */
    Optional<Partner> findByCnpj(String cnpj);

    List<Partner> findByMunicipio(String municipio);

    /** Insere ou substitui um parceiro, devolvendo a versão persistida. */
    Partner save(Partner partner);

    /** Remove o parceiro. Não faz nada se o id não existir. */
    void deleteById(String id);

    /** Próximo id sequencial (prt-078, prt-079…). */
    String proximoId();
}
