package com.mediconnect.analytics;

import com.mediconnect.recovery.ScanContext;
import java.time.LocalDate;

/** Clinic-scoped, privacy-safe no-show analytics (SPEC.md 7 getNoShowAnalytics). */
public interface NoShowAnalyticsService {

    /**
     * @param context clinic, actor and role taken from the validated token; role must be ADMIN
     * @param from first UTC day, inclusive
     * @param to last UTC day, exclusive; {@code from < to} and at most {@code maxRangeDays} apart
     * @param limit 1..100 days per page, null for 25
     * @param cursor opaque cursor from the previous page, or null
     * @throws AnalyticsException ACCESS_DENIED, INVALID_LIMIT, INVALID_DATE_RANGE, INVALID_CURSOR
     */
    NoShowAnalyticsPage getNoShowAnalytics(ScanContext context, LocalDate from, LocalDate to, Integer limit,
            String cursor);
}
