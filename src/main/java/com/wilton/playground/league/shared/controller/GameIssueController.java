package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.controller.dto.ReportGameIssueInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.ReportGameIssueResponseGraphQLDto;
import com.wilton.playground.league.shared.service.GameIssueReportService;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameIssueController {

    private final GameIssueReportService gameIssueReportService;
    private final ConversionService conversionService;

    @Autowired
    GameIssueController(GameIssueReportService gameIssueReportService, ConversionService conversionService) {
        this.gameIssueReportService = gameIssueReportService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object reportGameIssue(
            @Argument @Valid ReportGameIssueInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        gameIssueReportService.reportGameIssue(
                conversionService.convert(input, ReportGameIssueRequest.class), principal);
        return new ReportGameIssueResponseGraphQLDto(input.gameId());
    }
}
