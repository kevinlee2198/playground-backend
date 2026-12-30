package com.wilton.playground.report.controller.dto;

import com.wilton.playground.report.domain.ReportDecision;

public record DecideReportInputGraphQLDto(Long caseId, int lastReportNumber, ReportDecision decision) {}
