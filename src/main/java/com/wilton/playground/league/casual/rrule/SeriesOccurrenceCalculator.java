package com.wilton.playground.league.casual.rrule;

import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.league.casual.domain.GameSeries;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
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

    public List<LocalDate> occurrenceDates(GameSeries series, LocalDate from, LocalDate to) {
        WeeklyRecurrence rule = rruleValidator.parse(series.getRrule());
        return expander.expand(rule, series.getDtstart().toLocalDate(), from, to);
    }

    public boolean isOccurrence(GameSeries series, LocalDate date) {
        return !occurrenceDates(series, date, date).isEmpty();
    }

    public LocalDateTime localStart(GameSeries series, LocalDate date) {
        return date.atTime(series.getDtstart().toLocalTime());
    }

    public Instant startInstant(GameSeries series, String timezone, LocalDate date) {
        return TimeZones.momentOf(localStart(series, date), timezone);
    }

    public Instant endInstant(GameSeries series, String timezone, LocalDate date) {
        return startInstant(series, timezone, date).plus(Duration.ofMinutes(series.getDurationMinutes()));
    }
}
