package br.com.terranexo.property.api.dto;

import java.time.OffsetDateTime;
import java.util.List;

/** Imóvel e as entidades relacionadas a ele — alimenta a tela de detalhe do painel. */
public record PropertyRelacionamentosResponse(
        Imovel imovel,
        Corretor corretor,
        Municipio municipio,
        List<Proprietario> proprietarios,
        List<LeadResumo> leads,
        int fotos,
        int videos) {

    public record Imovel(String id, String codigo, String titulo, String categoria, String tipo,
                         String situacao, String situacaoRotulo, boolean visivelNoPortal, String url) {
    }

    public record Corretor(String id, String slug, String nome, String creci, String telefone, String email,
                           boolean ativo) {
    }

    public record Municipio(Long id, String nome, String uf) {
    }

    public record Proprietario(String id, String nome, String tipoPessoa, String documento, String telefone,
                               String email) {
    }

    public record LeadResumo(String id, String protocolo, String nome, String etapa, String etapaRotulo,
                             String origemRotulo, OffsetDateTime criadoEm) {
    }
}
