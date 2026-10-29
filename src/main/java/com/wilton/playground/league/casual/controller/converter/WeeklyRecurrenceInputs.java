package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.RecurrenceEndInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.WeeklyRecurrenceInputGraphQLDto;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import java.util.Set;

/** GraphQL {@code WeeklyRecurrenceInput} → {@link WeeklyRecurrence}. Caps are checked by the service. */
public final class WeeklyRecurrenceInputs {

    private WeeklyRecurrenceInputs() {}

    public static WeeklyRecurrence toWeeklyRecurrence(WeeklyRecurrenceInputGraphQLDto source) {
        RecurrenceEndInputGraphQLDto end = source.end();
        return new WeeklyRecurrence(
                source.intervalWeeks(),
                source.byDay() == null ? Set.of() : Set.copyOf(source.byDay()),
                end == null ? null : end.untilDate(),
                end == null ? null : end.count());
    }
}
