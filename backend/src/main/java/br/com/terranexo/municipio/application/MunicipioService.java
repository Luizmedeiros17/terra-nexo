package br.com.terranexo.municipio.application;

import br.com.terranexo.municipio.domain.Municipio;
import br.com.terranexo.municipio.domain.MunicipioRepository;
import br.com.terranexo.shared.api.ConflitoException;
import br.com.terranexo.shared.api.RecursoNaoEncontradoException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** CRUD da tabela de referência de municípios. */
@Service
public class MunicipioService {

    private final MunicipioRepository repository;

    public MunicipioService(MunicipioRepository repository) {
        this.repository = repository;
    }

    public List<Municipio> listar() {
        return repository.findAll();
    }

    public Municipio buscar(long id) {
        return repository.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Município não encontrado: " + id));
    }

    @Transactional
    public Municipio criar(String nome, String uf) {
        if (repository.findByNomeEUf(nome, uf).isPresent()) {
            throw new ConflitoException("Município já cadastrado: " + nome.trim() + "/" + uf.trim().toUpperCase());
        }
        return repository.save(new Municipio(null, nome, uf));
    }

    @Transactional
    public Municipio atualizar(long id, String nome, String uf) {
        buscar(id);
        repository.findByNomeEUf(nome, uf)
                .filter(outro -> outro.id() != id)
                .ifPresent(outro -> {
                    throw new ConflitoException("Já existe o município " + outro.nome() + "/" + outro.uf());
                });
        return repository.save(new Municipio(id, nome, uf));
    }

    @Transactional
    public void excluir(long id) {
        buscar(id);
        long referencias = repository.contarReferencias(id);
        if (referencias > 0) {
            throw new ConflitoException("Município em uso por " + referencias
                    + " cadastro(s) (imóveis, proprietários ou parceiros) — não pode ser excluído.");
        }
        repository.deleteById(id);
    }
}
