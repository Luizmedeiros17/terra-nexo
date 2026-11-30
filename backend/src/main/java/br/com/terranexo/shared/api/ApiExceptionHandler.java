package br.com.terranexo.shared.api;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tratamento centralizado de erros — respostas previsíveis para o frontend (seção 35). */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> validacao(MethodArgumentNotValidException ex) {
        Map<String, String> campos = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(e -> campos.putIfAbsent(e.getField(), e.getDefaultMessage()));

        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("status", HttpStatus.BAD_REQUEST.value());
        corpo.put("erro", "Dados inválidos");
        corpo.put("campos", campos);
        corpo.put("momento", OffsetDateTime.now().toString());
        return ResponseEntity.badRequest().body(corpo);
    }

    @ExceptionHandler(RecursoNaoEncontradoException.class)
    public ResponseEntity<Map<String, Object>> naoEncontrado(RecursoNaoEncontradoException ex) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("status", HttpStatus.NOT_FOUND.value());
        corpo.put("erro", ex.getMessage());
        corpo.put("momento", OffsetDateTime.now().toString());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(corpo);
    }

    @ExceptionHandler(ConflitoException.class)
    public ResponseEntity<Map<String, Object>> conflito(ConflitoException ex) {
        return erro(HttpStatus.CONFLICT, ex.getMessage());
    }

    /**
     * Rede de segurança: violação de restrição do banco que escapou das
     * validações do serviço (corrida entre requisições, por exemplo).
     * CHECK (23514) e NOT NULL (23502) → 400; unicidade/chave estrangeira → 409.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> integridade(DataIntegrityViolationException ex) {
        String sqlState = ex.getMostSpecificCause() instanceof SQLException sql ? sql.getSQLState() : null;
        Matcher m = RESTRICAO.matcher(String.valueOf(ex.getMostSpecificCause().getMessage()));
        String restricao = m.find() ? m.group(1) : "desconhecida";
        if ("23514".equals(sqlState) || "23502".equals(sqlState)) {
            return erro(HttpStatus.BAD_REQUEST, "Dados inválidos (regra do banco: " + restricao + ").");
        }
        String mensagem = switch (sqlState == null ? "" : sqlState) {
            case "23505" -> "Registro duplicado (chave única: " + restricao + ").";
            case "23503" -> "Operação viola vínculo entre cadastros (chave estrangeira: " + restricao + ").";
            default -> "Operação viola a integridade dos dados (" + restricao + ").";
        };
        return erro(HttpStatus.CONFLICT, mensagem);
    }

    private static final Pattern RESTRICAO = Pattern.compile("constraint \"([^\"]+)\"");

    private ResponseEntity<Map<String, Object>> erro(HttpStatus status, String mensagem) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("status", status.value());
        corpo.put("erro", mensagem);
        corpo.put("momento", OffsetDateTime.now().toString());
        return ResponseEntity.status(status).body(corpo);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> argumento(IllegalArgumentException ex) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("status", HttpStatus.BAD_REQUEST.value());
        corpo.put("erro", ex.getMessage());
        corpo.put("momento", OffsetDateTime.now().toString());
        return ResponseEntity.badRequest().body(corpo);
    }
}
