package br.com.terranexo.property.application;

import br.com.terranexo.broker.domain.Broker;
import br.com.terranexo.broker.domain.BrokerRepository;
import br.com.terranexo.lead.application.LeadService;
import br.com.terranexo.lead.domain.Lead;
import br.com.terranexo.municipio.domain.Municipio;
import br.com.terranexo.municipio.domain.MunicipioRepository;
import br.com.terranexo.owner.domain.Owner;
import br.com.terranexo.owner.domain.OwnerRepository;
import br.com.terranexo.property.domain.Property;
import br.com.terranexo.property.domain.PropertyRepository;
import br.com.terranexo.shared.api.RecursoNaoEncontradoException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Visão de um imóvel com todas as entidades ligadas a ele no banco: corretor
 * responsável, município, proprietários (N:N) e leads interessados.
 */
@Service
public class PropertyRelacionamentosService {

    private final PropertyRepository imoveis;
    private final BrokerRepository corretores;
    private final MunicipioRepository municipios;
    private final OwnerRepository proprietarios;
    private final LeadService leads;

    public PropertyRelacionamentosService(PropertyRepository imoveis, BrokerRepository corretores,
                                          MunicipioRepository municipios, OwnerRepository proprietarios,
                                          LeadService leads) {
        this.imoveis = imoveis;
        this.corretores = corretores;
        this.municipios = municipios;
        this.proprietarios = proprietarios;
        this.leads = leads;
    }

    /** Aceita o id interno ou o código público (URB-000101). */
    public Property buscar(String idOuCodigo) {
        return imoveis.findById(idOuCodigo)
                .or(() -> imoveis.findByCodeOrSlug(idOuCodigo))
                .orElseThrow(() -> new RecursoNaoEncontradoException("Imóvel não encontrado: " + idOuCodigo));
    }

    public List<String> proprietarioIds(Property imovel) {
        return proprietarios.findByImovelId(imovel.id()).stream().map(Owner::id).toList();
    }

    public Relacionamentos relacionamentos(String idOuCodigo) {
        Property imovel = buscar(idOuCodigo);
        Optional<Broker> corretor = imovel.corretorSlug() == null
                ? Optional.empty() : corretores.findBySlug(imovel.corretorSlug());
        Optional<Municipio> municipio = municipios.findByNomeEUf(imovel.endereco().municipio(), imovel.endereco().uf());
        List<Lead> interessados = leads.listar(null, null, null).stream()
                .filter(l -> imovel.codigo().equalsIgnoreCase(l.imovelCodigo()))
                .toList();
        return new Relacionamentos(imovel, corretor, municipio, proprietarios.findByImovelId(imovel.id()), interessados);
    }

    public record Relacionamentos(Property imovel, Optional<Broker> corretor, Optional<Municipio> municipio,
                                  List<Owner> proprietarios, List<Lead> leads) {
    }
}
