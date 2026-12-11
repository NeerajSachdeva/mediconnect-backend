package com.mediconnect.analytics;

import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.appointments.DailyNoShowStats;
import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditEvent;
import com.mediconnect.audit.AuditOutcome;
import com.mediconnect.audit.AuditSink;
import com.mediconnect.recovery.ScanContext;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keyset order is the UTC day ascending (unique per clinic, so it is its own tiebreaker). The page is read and its
 * access audit written in one transaction: if the audit cannot be stored the read fails (fail closed). No offset.
 */
@Service
@EnableConfigurationProperties(AnalyticsProperties.class)
class NoShowAnalyticsServiceImpl implements NoShowAnalyticsService {

    static final int DEFAULT_LIMIT = 25;
    static final int MAX_LIMIT = 100;

    private final AppointmentRepository appointments;
    private final AuditSink auditSink;
    private final AnalyticsProperties properties;
    private final AnalyticsCursor cursors;
    private final Clock clock;

    NoShowAnalyticsServiceImpl(AppointmentRepository appointments, AuditSink auditSink,
            AnalyticsProperties properties, Clock clock) {
        this.appointments = appointments;
        this.auditSink = auditSink;
        this.properties = properties;
        this.cursors = new AnalyticsCursor(properties.cursorSecret());
        this.clock = clock;
    }

    @Override
    @Transactional
    public NoShowAnalyticsPage getNoShowAnalytics(ScanContext context, LocalDate from, LocalDate to, Integer limit,
            String cursor) {
        if (!"ADMIN".equals(context.actorRole())) {
            throw new AnalyticsException("ACCESS_DENIED");
        }
        int pageSize = limit == null ? DEFAULT_LIMIT : limit;
        if (pageSize < 1 || pageSize > MAX_LIMIT) {
            throw new AnalyticsException("INVALID_LIMIT");
        }
        if (from == null || to == null || !from.isBefore(to)
                || Duration.between(from.atStartOfDay(), to.atStartOfDay()).toDays() > properties.maxRangeDays()) {
            throw new AnalyticsException("INVALID_DATE_RANGE");
        }
        LocalDate start = from;
        if (cursor != null) {
            LocalDate last = cursors.decode(cursor, context.clinicId(), from, to);
            if (last.isBefore(from) || !last.isBefore(to)) {
                throw new AnalyticsException("INVALID_CURSOR");
            }
            start = last.plusDays(1);
        }

        List<DailyNoShowStats> rows = appointments.findDailyNoShowStats(context.clinicId(),
                start.atStartOfDay().toInstant(ZoneOffset.UTC), to.atStartOfDay().toInstant(ZoneOffset.UTC),
                pageSize + 1);
        boolean hasMore = rows.size() > pageSize;
        List<DailyNoShowItem> items = new ArrayList<>();
        for (DailyNoShowStats row : rows.subList(0, Math.min(pageSize, rows.size()))) {
            items.add(toItem(row));
        }
        String next = hasMore ? cursors.encode(context.clinicId(), items.get(items.size() - 1).date(), from, to)
                : null;

        auditSink.record(new AuditEvent(clock.instant(), context.actorId(), context.actorRole(), context.clinicId(),
                AuditAction.ANALYTICS_READ, "CLINIC", context.clinicId(), AuditOutcome.SUCCESS,
                context.correlationId()));
        return new NoShowAnalyticsPage(List.copyOf(items), next, hasMore);
    }

    private DailyNoShowItem toItem(DailyNoShowStats row) {
        LocalDate day = LocalDate.parse(row.getDay());
        long noShows = row.getNoShows();
        if (noShows < properties.minCellSize()) {
            return new DailyNoShowItem(day, noShows, null, null, null, null, null, true);
        }
        double rate = noShows == 0 ? 0 : Math.round(row.getRecovered() * 1000.0 / noShows) / 1000.0;
        return new DailyNoShowItem(day, noShows, row.getOutreached(), row.getRebooked(), row.getRecovered(),
                row.getExpired(), rate, false);
    }
}
