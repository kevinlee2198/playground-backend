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

@Component
public class SeriesOccurrenceCalculator {

    private final RruleValidator rruleValidator;
    private final WeeklyRruleExpander expander;

    @Autowired
    public SeriesOccurrenceCalculator(RruleValidator rruleValidator, WeeklyRruleExpander expander) {
        this.rruleValidator = rruleValidator;
        this.expander = expander;
    }

    public List<LocalDate> occurrenceDates(GameSeries series, String timezone, LocalDate from, LocalDate to) {
        RruleSubset rule = rruleValidator.parse(series.getRrule());
        return expander.expand(rule, anchor(series, timezone), from, to);
    }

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
