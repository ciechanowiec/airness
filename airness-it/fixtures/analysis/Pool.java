package org.sample;

import eu.ciechanowiec.airness.Justification;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Asks for a platform pool behind a justified suppression. */
final class Pool {

    private Pool() {
    }

    @SuppressWarnings("AirnessThreadIsVirtual")
    @Justification("a bounded pool is wanted here")
    static ExecutorService create() {
        return Executors.newFixedThreadPool(2);
    }
}
