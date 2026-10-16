package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.controller.dto.ReportGameIssueInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.ReportGameIssueResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.error.RateLimitError;
import com.wilton.playground.league.shared.service.GameIssueReportService;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameIssueController {

    private final GameIssueReportService gameIssueReportService;
    private final ConversionService conversionService;

    @Autowired
    public GameIssueController(GameIssueReportService gameIssueReportService, ConversionService conversionService) {
        this.gameIssueReportService = gameIssueReportService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object reportGameIssue(
            @Argument @Valid ReportGameIssueInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ReportGameIssueRequest request = conversionService.convert(input, ReportGameIssueRequest.class);
            gameIssueReportService.reportGameIssue(request, principal);
            return new ReportGameIssueResponseGraphQLDto(input.gameId());
        } catch (ResourceNotFoundException | AccessDeniedException e) {
            // An unreadable game is reported as not found so the caller cannot probe for private games.
            return new GameNotFoundError("Game not found", input.gameId());
        } catch (RateLimitException e) {
            return RateLimitError.from(e);
        }
    }
}
