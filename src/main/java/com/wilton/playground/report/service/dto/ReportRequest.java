package com.wilton.playground.report.service.dto;

import com.wilton.playground.report.domain.ReportKind;
import com.wilton.playground.report.domain.ReportReason;
import java.util.UUID;

public record ReportRequest(
        UUID requestId, ReportKind kind, Long subjectId, String shareToken, ReportReason reason, String note) {}
