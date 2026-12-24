package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.StatIncrementGraphQLDto;
import com.wilton.playground.statistic.controller.dto.StatsChangeGraphQLDto;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.core.convert.converter.Converter;
import org.springframework.util.StringUtils;

public class SaveStatsInputGraphQLDtoToStatsSaveRequest
        implements Converter<SaveStatsInputGraphQLDto, StatsSaveRequest> {

    @Override
    public StatsSaveRequest convert(SaveStatsInputGraphQLDto source) {
        return new StatsSaveRequest(
                source.gameId(),
                source.requestId(),
                source.stats().stream()
                        .map(SaveStatsInputGraphQLDtoToStatsSaveRequest::change)
                        .toList());
    }

    private static StatsChange change(StatsChangeGraphQLDto source) {
        return new StatsChange(source.userId(), source.set(), increments(source.increments()), source.expect());
    }

    private static List<StatIncrement> increments(List<StatIncrementGraphQLDto> source) {
        return source == null
                ? List.of()
                : source.stream()
                        .map(increment -> new StatIncrement(inputFieldName(increment.field()), increment.by()))
                        .toList();
    }

    private static String inputFieldName(String enumValue) {
        return StringUtils.uncapitalize(
                Arrays.stream(enumValue.toLowerCase(Locale.ROOT).split("_"))
                        .map(StringUtils::capitalize)
                        .collect(Collectors.joining()));
    }
}
