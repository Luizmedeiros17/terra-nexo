package br.com.terranexo.municipio.api;

import br.com.terranexo.municipio.application.MunicipioService;
import br.com.terranexo.municipio.domain.Municipio;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * CRUD da tabela de referência de municípios. Os cadastros de imóvel,
 * proprietário e parceiro criam o município automaticamente quando necessário;
 * estas rotas permitem corrigir grafia e remover municípios sem uso.
 */
@RestController
@RequestMapping("/api/v1/admin/municipios")
@Tag(name = "Municípios", description = "Tabela de referência de municípios")
public class AdminMunicipioController {

    private final MunicipioService service;

    public AdminMunicipioController(MunicipioService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Listar municípios")
    public List<Municipio> listar() {
        return service.listar();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalhe de um município")
    public Municipio detalhe(@PathVariable long id) {
        return service.buscar(id);
    }

    @PostMapping
    @Operation(summary = "Cadastrar um município")
    public ResponseEntity<Municipio> criar(@Valid @RequestBody MunicipioRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.criar(req.nome(), req.uf()));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Corrigir nome/UF de um município")
    public Municipio atualizar(@PathVariable long id, @Valid @RequestBody MunicipioRequest req) {
        return service.atualizar(id, req.nome(), req.uf());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Excluir um município sem uso")
    public void excluir(@PathVariable long id) {
        service.excluir(id);
    }

    public record MunicipioRequest(
            @NotBlank(message = "Informe o nome") @Size(max = 120) String nome,
            @NotBlank(message = "Informe a UF") @Pattern(regexp = "^[A-Za-z]{2}$", message = "UF inválida") String uf) {
    }
}
