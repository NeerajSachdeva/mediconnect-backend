package com.mediconnect.analytics;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param cursorSecret HMAC key for pagination cursors; no default, minimum 32 characters
 * @param minCellSize days with fewer no-shows have their breakdown suppressed; 0 disables suppression. The privacy
 *        policy is an open question (SPEC.md Q14), so suppression is off until a human decides
 * @param maxRangeDays longest allowed {@code to - from}
 */
@Validated
@ConfigurationProperties(prefix = "mediconnect.analytics")
public record AnalyticsProperties(@NotBlank @Size(min = 32) String cursorSecret,
        @DefaultValue("0") @Min(0) int minCellSize,
        @DefaultValue("366") @Min(1) int maxRangeDays) {
}
