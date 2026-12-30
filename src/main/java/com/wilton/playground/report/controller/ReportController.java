package com.wilton.playground.report.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.report.controller.dto.ReportInputGraphQLDto;
import com.wilton.playground.report.controller.dto.ReportResponseGraphQLDto;
import com.wilton.playground.report.service.ReportService;
import com.wilton.playground.report.service.dto.ReportRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ReportController {

    private final ReportService reportService;

    @Autowired
    ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object report(
            @Argument @Valid ReportInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        reportService.report(
                new ReportRequest(
                        input.requestId(),
                        input.subject().kind(),
                        input.subject().id(),
                        input.shareToken(),
                        input.reason(),
                        input.note()),
                principal,
                blockedUserContext);
        return new ReportResponseGraphQLDto(input.requestId());
    }
}
