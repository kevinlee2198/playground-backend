package com.wilton.playground.report.service.dto;

import com.wilton.playground.report.domain.ReportDecision;

public record DecideReportRequest(Long caseId, int lastReportNumber, ReportDecision decision) {}
