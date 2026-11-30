package br.com.terranexo.property.domain;

import java.util.List;
import java.util.Optional;

/**
 * Porta de acesso aos imóveis. Implementação: PostgreSQL
 * ({@code JdbcPropertyRepository}) — os pacotes {@code application} e
 * {@code api} não dependem da tecnologia de persistência.
 */
public interface PropertyRepository {

    List<Property> findAll();

    Optional<Property> findByCodeOrSlug(String codeOrSlug);

    Optional<Property> findById(String id);

    /**
     * Insere ou substitui um imóvel, devolvendo a versão persistida. O corretor é
     * resolvido por {@link Property#corretorSlug()} e precisa existir.
     */
    Property save(Property property);

    /** Remove o imóvel. Não faz nada se o id não existir. */
    void deleteById(String id);

    /** Próximo código sequencial da categoria (URB-000113, RUR-000212…). */
    String proximoCodigo(Category categoria);

    /** {@code true} se outro imóvel (id diferente de {@code idIgnorado}) já usa o slug. */
    boolean slugEmUso(String slug, String idIgnorado);
}
