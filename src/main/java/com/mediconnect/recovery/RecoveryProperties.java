package com.mediconnect.recovery;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration of recovery outreach, outbox delivery and inbound event handling ({@code mediconnect.recovery.*}).
 * Defaults are technical placeholders, not approved clinical policy. The template ids are references to templates that
 * a human must approve (SPEC.md open question 4); no message wording lives in code.
 *
 * @param maxDeliveryAttempts outbox deliveries (including the first) before an event is failed
 * @param retryBaseDelay delay before the first retry; doubles per attempt
 * @param retryMaxDelay cap for the retry delay
 * @param claimTimeout how long a claimed outbox event stays invisible; a crashed worker's event is retried after it
 * @param smsTemplateId approved SMS template reference
 * @param pushTemplateId approved push template reference
 * @param sendWithoutPrioritySlot assumption for SPEC.md open question 5: send outreach even if no priority slot exists
 * @param maxParkedAttempts attempts for an out-of-order inbound event before it is abandoned
 * @param parkedRetryDelay base delay between parked-event attempts (multiplied by the attempt number)
 * @param clockSkew tolerated difference between a producer's clock and ours for attendance timestamps
 */
@Validated
@ConfigurationProperties(prefix = "mediconnect.recovery")
public record RecoveryProperties(
        @DefaultValue("5") @Min(1) int maxDeliveryAttempts,
        @DefaultValue("PT30S") Duration retryBaseDelay,
        @DefaultValue("PT15M") Duration retryMaxDelay,
        @DefaultValue("PT5M") Duration claimTimeout,
        @DefaultValue("UNAPPROVED_SMS_TEMPLATE") @NotBlank String smsTemplateId,
        @DefaultValue("UNAPPROVED_PUSH_TEMPLATE") @NotBlank String pushTemplateId,
        @DefaultValue("true") boolean sendWithoutPrioritySlot,
        @DefaultValue("5") @Min(1) int maxParkedAttempts,
        @DefaultValue("PT5M") Duration parkedRetryDelay,
        @DefaultValue("PT5M") Duration clockSkew) {

    public RecoveryProperties {
        if (retryBaseDelay.isNegative() || retryBaseDelay.isZero() || retryMaxDelay.compareTo(retryBaseDelay) < 0
                || claimTimeout.isNegative() || claimTimeout.isZero() || parkedRetryDelay.isNegative()
                || clockSkew.isNegative()) {
            throw new IllegalArgumentException("Invalid mediconnect.recovery durations");
        }
    }
}
