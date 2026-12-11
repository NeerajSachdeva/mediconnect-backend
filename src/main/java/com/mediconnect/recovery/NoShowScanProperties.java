package com.mediconnect.recovery;

import jakarta.validation.constraints.Min;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration of the no-show scan ({@code mediconnect.scan.*}). Clinical values are NOT approved policy: the grace
 * period, chronic threshold/window, recovery window and recovered-counting rule are SPEC.md open questions 2, 3, 6 and
 * 7 and the defaults below are the spec's [PROPOSED] placeholders that a human must confirm. The cancellation cut-off
 * (open question 1) is deliberately not modelled.
 *
 * @param batchSize default rows per batch
 * @param maxBatchSize upper bound a caller may request
 * @param maxBatches upper bound on batches per run
 * @param gracePeriod time after the scheduled end before an appointment may be a no-show
 * @param leaseDuration how long a scan lease is valid without a heartbeat; each committed batch renews it
 * @param maxConsecutiveBatchFailures batch failures in a row before the run is stopped as FAILED
 * @param chronicThreshold no-shows (including the current one) that make a patient chronic
 * @param chronicWindow rolling history window, ending at the current appointment's scheduled start
 * @param recoveryWindow length of the recovery window that starts when the no-show is marked
 * @param countRecoveredAsNoShow whether RECOVERED appointments count towards the chronic threshold
 */
@Validated
@ConfigurationProperties(prefix = "mediconnect.scan")
public record NoShowScanProperties(
        @DefaultValue("100") @Min(1) int batchSize,
        @DefaultValue("500") @Min(1) int maxBatchSize,
        @DefaultValue("1000") @Min(1) int maxBatches,
        @DefaultValue("PT0S") Duration gracePeriod,
        @DefaultValue("PT5M") Duration leaseDuration,
        @DefaultValue("3") @Min(1) int maxConsecutiveBatchFailures,
        @DefaultValue("3") @Min(1) int chronicThreshold,
        @DefaultValue("P90D") Duration chronicWindow,
        @DefaultValue("P7D") Duration recoveryWindow,
        @DefaultValue("true") boolean countRecoveredAsNoShow) {

    public NoShowScanProperties {
        if (batchSize > maxBatchSize) {
            throw new IllegalArgumentException("mediconnect.scan.batch-size must not exceed max-batch-size");
        }
        if (gracePeriod.isNegative()) {
            throw new IllegalArgumentException("mediconnect.scan.grace-period must not be negative");
        }
        if (leaseDuration.isZero() || leaseDuration.isNegative()) {
            throw new IllegalArgumentException("mediconnect.scan.lease-duration must be positive");
        }
        if (chronicWindow.isZero() || chronicWindow.isNegative()
                || recoveryWindow.isZero() || recoveryWindow.isNegative()) {
            throw new IllegalArgumentException("mediconnect.scan windows must be positive");
        }
    }
}
