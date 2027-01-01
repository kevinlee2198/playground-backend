package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.league.competition.service.dto.SeasonTable;
import java.util.List;

public record SeasonTableGraphQLDto(DivisionGraphQLDto division, List<StandingRowGraphQLDto> rows) {

    public static SeasonTableGraphQLDto of(SeasonTable table) {
        return new SeasonTableGraphQLDto(
                table.division() == null ? null : DivisionGraphQLDto.of(table.division()),
                table.rows().stream().map(StandingRowGraphQLDto::of).toList());
    }
}
