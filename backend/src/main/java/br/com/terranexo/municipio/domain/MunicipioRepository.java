package br.com.terranexo.municipio.domain;

import java.util.List;
import java.util.Optional;

/** Porta de acesso à tabela de municípios. */
public interface MunicipioRepository {

    List<Municipio> findAll();

    Optional<Municipio> findById(long id);

    Optional<Municipio> findByNomeEUf(String nome, String uf);

    /** Id do município, criando-o se ainda não existir (seguro sob concorrência). */
    long obterOuCriar(String nome, String uf);

    /** Insere (id nulo) ou atualiza o município. */
    Municipio save(Municipio municipio);

    void deleteById(long id);

    /** Quantos imóveis, proprietários e parceiros apontam para o município. */
    long contarReferencias(long id);
}
