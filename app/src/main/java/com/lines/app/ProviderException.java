package com.lines.app;

/** Failure to fetch arrivals. {@link #invalidStop} marks a definitive "no such stop". */
public class ProviderException extends Exception {
    public final boolean invalidStop;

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
    }
}
