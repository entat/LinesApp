package com.lines.app;

/** Failure to fetch arrivals, classified so the UI can say what happened. */
public class ProviderException extends Exception {

    public enum Kind {
        /** No connectivity / timeout: the user's internet is the problem. */
        NETWORK,
        /** The data source answered badly or not at all (HTTP, bad JSON). */
        SOURCE,
        /** Definitive: no such stop. */
        INVALID_STOP,
        UNKNOWN
    }

    public final boolean invalidStop;
    public final Kind kind;

    public ProviderException(String message) {
        this(message, false, null);
    }

    public ProviderException(String message, boolean invalidStop) {
        this(message, invalidStop, null);
    }

    public ProviderException(String message, Throwable cause) {
        this(message, false, cause);
    }

    private ProviderException(String message, boolean invalidStop, Throwable cause) {
        super(message, cause);
        this.invalidStop = invalidStop;
        this.kind = classify(message, invalidStop, cause);
    }

    static Kind classify(String message, boolean invalidStop, Throwable cause) {
        if (invalidStop) {
            return Kind.INVALID_STOP;
        }
        if (cause instanceof java.io.IOException
                || (message != null && message.startsWith("Network error"))) {
            return Kind.NETWORK;
        }
        if (message != null && (message.startsWith("HTTP ")
                || message.startsWith("Bad response"))) {
            return Kind.SOURCE;
        }
        return Kind.UNKNOWN;
    }
}
