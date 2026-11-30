package br.com.terranexo.shared.api;

/**
 * Operação que violaria a integridade dos dados (registro duplicado, exclusão de
 * algo ainda referenciado...). Respondida como 409 pelo {@link ApiExceptionHandler}.
 */
public class ConflitoException extends RuntimeException {

    public ConflitoException(String mensagem) {
        super(mensagem);
    }
}
