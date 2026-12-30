package com.wilton.playground.report.controller.dto;

import com.wilton.playground.report.domain.Report;
import com.wilton.playground.resource.domain.FileFormat;

public record ReportedFileGraphQLDto(String key, FileFormat format) {

    static ReportedFileGraphQLDto of(Report report) {
        return report.getFileKey() == null
                ? null
                : new ReportedFileGraphQLDto(
                        report.getFileKey(),
                        FileFormat.fromMime(report.getFileType()).orElseThrow());
    }

    public boolean isVideo() {
        return format.category() == FileFormat.Category.VIDEO;
    }
}
