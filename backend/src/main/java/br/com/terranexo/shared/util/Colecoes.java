package br.com.terranexo.shared.util;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Conjuntos imutáveis que preservam a ordem de inserção. {@code Set.of} e
 * {@code Set.copyOf} têm ordem de iteração aleatória a cada execução da JVM,
 * o que fazia listas como "recursos hídricos" mudarem de ordem na tela a cada
 * reinício do backend.
 */
public final class Colecoes {

    private Colecoes() {
    }

    @SafeVarargs
    public static <T> Set<T> conjunto(T... valores) {
        return conjunto(Arrays.asList(valores));
    }

    public static <T> Set<T> conjunto(Collection<? extends T> valores) {
        if (valores == null || valores.isEmpty()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(valores));
    }
}
