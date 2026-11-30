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

    /** Proprietários vinculados a um imóvel (tabela N:N {@code proprietario_imovel}). */
    List<Owner> findByImovelId(String imovelId);

    /**
     * Define o conjunto de proprietários de um imóvel (visão a partir do imóvel):
     * remove vínculos que saíram e cria os novos. Ids inexistentes → erro.
     */
    void definirProprietariosDoImovel(String imovelId, java.util.Collection<String> proprietarioIds);

    /** Próximo id sequencial (prop-001, prop-002…). */
    String proximoId();
}
