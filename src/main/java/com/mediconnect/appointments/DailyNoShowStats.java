package com.mediconnect.appointments;

/**
 * One UTC day of aggregate counts. Stage counts are cumulative funnel stages reached by that day's no-show cohort, not
 * exclusive buckets: a recovered appointment is also counted as outreached/rebooked if those happened.
 */
public interface DailyNoShowStats {

    /** ISO date, UTC. */
    String getDay();

    Long getNoShows();

    Long getOutreached();

    Long getRebooked();

    Long getRecovered();

    Long getExpired();
}
