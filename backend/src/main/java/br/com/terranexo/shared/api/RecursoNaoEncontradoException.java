package br.com.terranexo.shared.api;

/**
 * Recurso inexistente (imóvel, parceiro, lead...). Respondido como 404 pelo
 * {@link ApiExceptionHandler}. Estende {@link IllegalArgumentException} para
 * manter compatível qualquer código que já trate argumentos inválidos.
 */
public class RecursoNaoEncontradoException extends IllegalArgumentException {

    public RecursoNaoEncontradoException(String mensagem) {
        super(mensagem);
    }
}
