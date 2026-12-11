package com.mediconnect.recovery;

/** Totals of an expiry run. {@code recovered} counts self-healed recoveries whose attendance was already on file. */
public record ExpiryResult(int batches, int expired, int recovered) {
}
