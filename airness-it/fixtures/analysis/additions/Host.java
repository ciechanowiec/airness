package org.sample;

import com.dylibso.chicory.wasi.WasiPreview1;
import java.io.Serial;

/**
 * Names the module a guest calls, and keeps the lock the overridden method takes.
 */
final class Host extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public synchronized Throwable fillInStackTrace() {
        return this;
    }

    String m() {
        return WasiPreview1.class.getSimpleName();
    }
}
