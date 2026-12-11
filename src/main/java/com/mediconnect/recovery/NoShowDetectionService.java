package com.mediconnect.recovery;

/**
 * No-show detection (SPEC.md sections 4.1, 4.2, 7 and 9).
 *
 * <p>Preconditions: the context identity comes from a validated token; the caller's role is ADMIN, SCHEDULER or
 * SYSTEM. Security: all work is scoped to {@code context.clinicId()}; every state change is audited in the same
 * transaction; no external provider is called (notifications are written to the transactional outbox).
 */
public interface NoShowDetectionService {

    /**
     * Runs a scan for one clinic: takes the clinic lease, resumes after the last durable cursor, processes batches
     * (each in its own transaction) until nothing eligible remains or {@code maxBatches} is reached, then releases
     * the lease. Not transactional itself.
     *
     * @param batchSize rows per batch, or null for the configured default; must be within 1..max-batch-size
     * @param maxBatches batch limit for this run, or null for the configured default
     * @throws ScanAccessDeniedException role not allowed (audited as DENIED)
     * @throws InvalidScanRequestException parameters out of bounds
     * @throws ScanAlreadyRunningException another worker holds the lease
     * @throws ScanLeaseLostException the lease was lost mid-run
     * @throws NoShowScanFailedException repeated batch failures; committed batches are kept
     */
    ScanSummary detectNoShows(ScanContext context, Integer batchSize, Integer maxBatches);

    /**
     * Processes exactly one batch in its own new transaction: selects the next eligible rows after the durable cursor,
     * marks no-shows, creates recovery records, outbox events, care-gap alerts and audit events, and advances the
     * checkpoint, all committed atomically or not at all.
     *
     * @throws ScanLeaseLostException the lease is not held by {@code lease}; nothing was committed
     */
    BatchResult processNoShowBatch(ScanContext context, ScanLease lease, int batchSize);
}
