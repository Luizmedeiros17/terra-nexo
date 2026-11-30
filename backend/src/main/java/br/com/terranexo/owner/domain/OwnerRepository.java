package br.com.terranexo.owner.domain;

import java.util.List;
import java.util.Optional;

/** Porta de acesso à base de proprietários. Implementação: PostgreSQL. */
public interface OwnerRepository {

    List<Owner> findAll();

    Optional<Owner> findById(String id);

    /** Busca pelo CPF/CNPJ comparando só os dígitos (ignora a máscara). */
    Optional<Owner> findByDocumento(String documento);

    /**
     * Insere ou substitui um proprietário, devolvendo a versão persistida.
     * Os códigos de {@link Owner#imoveisVinculados()} precisam existir.
     */
    Owner save(Owner owner);

    /** Remove o proprietário. Não faz nada se o id não existir. */
    void deleteById(String id);

    /** Próximo id sequencial (prop-001, prop-002…). */
    String proximoId();
}
