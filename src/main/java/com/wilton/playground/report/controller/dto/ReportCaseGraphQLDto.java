package com.wilton.playground.report.controller.dto;

import com.wilton.playground.report.domain.ReportCase;
import com.wilton.playground.report.domain.ReportKind;

public record ReportCaseGraphQLDto(Long id, ReportKind kind, Long responsibleId) {

    public static ReportCaseGraphQLDto of(ReportCase reportCase) {
        return new ReportCaseGraphQLDto(reportCase.getId(), reportCase.getKind(), reportCase.getResponsibleId());
    }
}
