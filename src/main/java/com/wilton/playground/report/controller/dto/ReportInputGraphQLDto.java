package com.wilton.playground.report.controller.dto;

import com.wilton.playground.report.domain.ReportReason;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ReportInputGraphQLDto(
        @NotNull UUID requestId,
        @NotNull ReportSubjectInputGraphQLDto subject,
        String shareToken,
        @NotNull ReportReason reason,
        String note) {}
