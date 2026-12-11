package com.mediconnect.analytics;

import java.time.LocalDate;

/**
 * Aggregate counts for one UTC day. When the day is below the suppression threshold the breakdown is null and
 * {@code suppressed} is true. Contains no identifiers of any kind.
 */
public record DailyNoShowItem(LocalDate date, long noShows, Long outreached, Long rebooked, Long recovered,
        Long expired, Double recoveryRate, boolean suppressed) {
}
