package com.wilton.playground.league.casual.rrule;

import com.wilton.playground.league.casual.domain.GameSeries;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Principal-free occurrence math for a {@link GameSeries} in its group's timezone (PR 9 spec
 * §2.2, §3.5) — injectable so PR 12's upcoming-occurrence job can reuse it outside a request.
 *
 * <p>Occurrences keep DTSTART's wall-clock time in the group timezone across DST transitions:
 * {@code startInstant(date) = ZonedDateTime.of(date, dtstartLocalTime, zone)}, so spring-forward
 * gaps and fall-back overlaps follow {@link ZonedDateTime#of} rules.
 */
@Component
public class SeriesOccurrenceCalculator {

    private final RruleValidator rruleValidator;
    private final WeeklyRruleExpander expander;

    @Autowired
    public SeriesOccurrenceCalculator(RruleValidator rruleValidator, WeeklyRruleExpander expander) {
        this.rruleValidator = rruleValidator;
        this.expander = expander;
    }

    /** Occurrence dates within {@code [from, to]}, ascending, capped per {@link WeeklyRruleExpander}. */
    public List<LocalDate> occurrenceDates(GameSeries series, String timezone, LocalDate from, LocalDate to) {
        RruleSubset rule = rruleValidator.validate(series.getRrule(), series.getDtstart());
        return expander.expand(rule, anchor(series, timezone), from, to);
    }

    /**
     * Whether {@code date} is a genuine occurrence of the whole rule. Correct only because the
     * expander anchors COUNT/UNTIL at DTSTART, never at the probe window.
     */
    public boolean isOccurrence(GameSeries series, String timezone, LocalDate date) {
        return !occurrenceDates(series, timezone, date, date).isEmpty();
    }

    public Instant startInstant(GameSeries series, String timezone, LocalDate date) {
        ZonedDateTime anchor = anchor(series, timezone);
        return ZonedDateTime.of(date, anchor.toLocalTime(), anchor.getZone()).toInstant();
    }

    public Instant endInstant(GameSeries series, String timezone, LocalDate date) {
        return startInstant(series, timezone, date).plus(Duration.ofMinutes(series.getDurationMinutes()));
    }

    private static ZonedDateTime anchor(GameSeries series, String timezone) {
        return series.getDtstart().atZone(ZoneId.of(timezone));
    }
}
