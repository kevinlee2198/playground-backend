package com.wilton.playground.statistic.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.StatIncrementGraphQLDto;
import com.wilton.playground.statistic.controller.dto.StatsChangeGraphQLDto;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SaveStatsInputGraphQLDtoToStatsSaveRequestTest {

    private final SaveStatsInputGraphQLDtoToStatsSaveRequest converter =
            new SaveStatsInputGraphQLDtoToStatsSaveRequest();

    @Test
    void namesEveryFieldAsTheInputDoes_andKeepsNulls() {
        UUID requestId = UUID.randomUUID();
        Map<String, Object> cleared = Collections.singletonMap("hits", null);

        assertThat(converter.convert(new SaveStatsInputGraphQLDto(
                        1L,
                        requestId,
                        List.of(new StatsChangeGraphQLDto(
                                10L,
                                cleared,
                                List.of(
                                        new StatIncrementGraphQLDto("TWO_POINTERS_MADE", 1),
                                        new StatIncrementGraphQLDto("RUNS", -1)),
                                Map.of("hits", 2))))))
                .isEqualTo(new StatsSaveRequest(
                        1L,
                        requestId,
                        List.of(new StatsChange(
                                10L,
                                cleared,
                                List.of(new StatIncrement("twoPointersMade", 1), new StatIncrement("runs", -1)),
                                Map.of("hits", 2)))));
    }

    @Test
    void partsThatWereNotSent_areEmpty() {
        StatsSaveRequest request = converter.convert(new SaveStatsInputGraphQLDto(
                1L, UUID.randomUUID(), List.of(new StatsChangeGraphQLDto(10L, null, null, null))));

        assertThat(request.changes()).containsExactly(new StatsChange(10L, Map.of(), List.of(), Map.of()));
    }
}
