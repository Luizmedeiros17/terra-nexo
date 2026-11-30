package br.com.terranexo.municipio.domain;

/**
 * Município (nome + UF) — tabela de referência compartilhada pelos endereços de
 * imóveis, proprietários e parceiros. Evita repetir o par nome/UF em cada
 * registro (3ª forma normal) e garante grafia única por município.
 */
public record Municipio(Long id, String nome, String uf) {
}
