package com.mediconnect.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Whitelisted scan request. The clinic and any cursor are NOT accepted: the clinic comes from the token, and the restart
 * point is the server's durable checkpoint, so a caller cannot skip eligible appointments. An omitted field uses the
 * configured default; unknown fields are rejected.
 *
 * @param batchSize rows per batch, 1..500 (the server enforces its configured maximum as well)
 * @param maxBatches batches this call may run, 1..1000; a stopped run resumes after its last committed batch
 */
public record ScanRequest(@Min(1) @Max(500) Integer batchSize, @Min(1) @Max(1000) Integer maxBatches) {
}
