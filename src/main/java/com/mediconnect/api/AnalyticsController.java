package com.mediconnect.api;

import com.mediconnect.analytics.NoShowAnalyticsPage;
import com.mediconnect.analytics.NoShowAnalyticsService;
import com.mediconnect.security.Caller;
import com.mediconnect.security.CorrelationIdFilter;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN with scope analytics:read. {@code from} inclusive, {@code to} exclusive, UTC dates (yyyy-MM-dd). */
@RestController
class AnalyticsController {

    private final NoShowAnalyticsService analytics;

    AnalyticsController(NoShowAnalyticsService analytics) {
        this.analytics = analytics;
    }

    @GetMapping(path = "/analytics/no-shows", produces = MediaType.APPLICATION_JSON_VALUE)
    NoShowAnalyticsPage analytics(@AuthenticationPrincipal Caller caller,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE) UUID correlationId,
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "cursor", required = false) String cursor) {
        return analytics.getNoShowAnalytics(caller.toContext(correlationId), from, to, limit, cursor);
    }
}
