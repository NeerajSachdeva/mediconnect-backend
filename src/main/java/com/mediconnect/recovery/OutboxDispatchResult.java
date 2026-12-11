package com.mediconnect.recovery;

/** Totals of one dispatch pass. */
public record OutboxDispatchResult(int published, int retryScheduled, int failed) {
}
