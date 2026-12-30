package com.wilton.playground.report.controller.dto;

import com.wilton.playground.report.domain.Report;
import com.wilton.playground.report.domain.ReportReason;
import java.time.Instant;

public record ReportGraphQLDto(int number, Long reporterId, Instant createdDate, ReportReason reason, String note) {

    public static ReportGraphQLDto of(Report report) {
        return new ReportGraphQLDto(
                report.getNumber(),
                report.getReporterId(),
                report.getCreatedDate(),
                report.getReason(),
                report.getNote());
    }
}
