package de.kalypzo.pantheon.core;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

public final class Futures {
    private Futures() {
    }

    /** Strips {@link CompletionException} and {@link ExecutionException} wrappers down to the real cause. */
    public static Throwable unwrap(Throwable e) {
        Throwable t = e;
        while ((t instanceof CompletionException || t instanceof ExecutionException) && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }
}
