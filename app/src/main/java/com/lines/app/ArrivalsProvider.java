package com.lines.app;

/**
 * Source of upcoming arrivals for a sign. The UI depends only on this
 * interface, so the data source can be swapped (curlbus today, an official
 * SIRI-backed server tomorrow) without touching the UI.
 *
 * Implementations perform network I/O and must be called off the main thread.
 */
public interface ArrivalsProvider {

    /**
     * Fetches the next arrivals of {@code lineNumber} at the stop with the
     * public {@code stopCode}, soonest first.
     *
     * @throws ProviderException on network/parse failure, or with
     *                           {@code invalidStop=true} when the stop code
     *                           definitively does not exist
     */
    ProviderResult fetch(String stopCode, String lineNumber) throws ProviderException;

    /**
     * Checks that the stop exists and that the line actually stops there.
     *
     * @return null when valid, otherwise a user-facing error message.
     *         Network failures are reported as a message starting with
     *         {@link #NETWORK_ERROR_PREFIX} so callers may still allow adding.
     */
    String validate(String stopCode, String lineNumber);

    String NETWORK_ERROR_PREFIX = "network:";
}
