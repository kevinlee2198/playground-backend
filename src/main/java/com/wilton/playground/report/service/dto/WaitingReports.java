package com.wilton.playground.report.service.dto;

import java.time.Instant;

public record WaitingReports(boolean urgent, int count, Instant since) {}
