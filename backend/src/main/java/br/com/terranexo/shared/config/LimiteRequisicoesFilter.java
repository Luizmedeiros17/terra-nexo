package br.com.terranexo.shared.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limite de envios por IP nos formulários públicos (ex.: captação de leads),
 * contra spam e robôs. Janela fixa: no máximo {@code maximo} POSTs por
 * {@code janelaSegundos} para {@code /api/v1/public/**}; excedeu → 429.
 *
 * <p>Ligado só em produção ({@code terranexo.limite-requisicoes.habilitado}),
 * onde o Caddy repassa o IP real do visitante. Leituras (GET) nunca são limitadas.</p>
 */
@Component
public class LimiteRequisicoesFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(LimiteRequisicoesFilter.class);

    private final boolean habilitado;
    private final int maximo;
    private final long janelaMillis;
    private final Clock relogio;
    private final Map<String, long[]> contadores = new ConcurrentHashMap<>();

    public LimiteRequisicoesFilter(
            @Value("${terranexo.limite-requisicoes.habilitado:false}") boolean habilitado,
            @Value("${terranexo.limite-requisicoes.maximo:10}") int maximo,
            @Value("${terranexo.limite-requisicoes.janela-segundos:600}") long janelaSegundos) {
        this.habilitado = habilitado;
        this.maximo = maximo;
        this.janelaMillis = janelaSegundos * 1000;
        this.relogio = Clock.systemUTC();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !habilitado
                || !"POST".equalsIgnoreCase(request.getMethod())
                || !request.getRequestURI().startsWith("/api/v1/public/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long agora = relogio.millis();
        String ip = request.getRemoteAddr();
        long[] janela = contadores.compute(ip, (chave, atual) ->
                atual == null || agora - atual[0] >= janelaMillis ? new long[]{agora, 1} : new long[]{atual[0], atual[1] + 1});

        if (janela[1] > maximo) {
            long esperaSegundos = Math.max(1, (janela[0] + janelaMillis - agora) / 1000);
            log.warn("Limite de envios excedido ip={} uri={}", ip, request.getRequestURI());
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(esperaSegundos));
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"status\":429,\"erro\":\"Muitos envios em pouco tempo. Tente novamente em alguns minutos.\"}");
            return;
        }
        if (contadores.size() > 50_000) {
            contadores.entrySet().removeIf(e -> agora - e.getValue()[0] >= janelaMillis);
        }
        chain.doFilter(request, response);
    }
}
