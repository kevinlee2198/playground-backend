package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.league.shared.controller.dto.ReportGameIssueInputGraphQLDto;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ReportGameIssueInputGraphQLDtoToReportGameIssueRequest
        implements Converter<ReportGameIssueInputGraphQLDto, ReportGameIssueRequest> {

    @Override
    public @Nullable ReportGameIssueRequest convert(ReportGameIssueInputGraphQLDto source) {
        return new ReportGameIssueRequest(source.gameId(), source.concernType(), source.note());
    }
}
