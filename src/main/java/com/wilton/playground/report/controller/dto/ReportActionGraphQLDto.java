package com.wilton.playground.report.controller.dto;

import com.wilton.playground.report.domain.ReportAction;
import com.wilton.playground.report.domain.ReportDecision;
import java.time.Instant;

public record ReportActionGraphQLDto(
        Long id, Long caseId, ReportDecision decision, Long decidedById, Instant createdDate) {

    public static ReportActionGraphQLDto of(ReportAction action) {
        return new ReportActionGraphQLDto(
                action.getId(),
                action.getCaseId(),
                action.getDecision(),
                action.getDecidedById(),
                action.getCreatedDate());
    }
}
