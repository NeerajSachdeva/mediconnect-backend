package com.mediconnect.analytics;

import java.util.List;

/** One keyset page. {@code nextCursor} is null when {@code hasMore} is false. */
public record NoShowAnalyticsPage(List<DailyNoShowItem> items, String nextCursor, boolean hasMore) {
}
