package com.wilton.playground.report.controller.dto;

import com.wilton.playground.report.domain.Report;
import com.wilton.playground.report.domain.ReportLine;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record ReportCopyGraphQLDto(
        int number, Instant createdDate, List<ReportLine> lines, ReportedFileGraphQLDto file) {

    public static ReportCopyGraphQLDto of(Report report) {
        return new ReportCopyGraphQLDto(
                report.getNumber(), report.getCreatedDate(), report.getLines(), ReportedFileGraphQLDto.of(report));
    }

    public boolean showsTheSameAs(ReportCopyGraphQLDto other) {
        return lines.equals(other.lines) && Objects.equals(file, other.file);
    }
}
