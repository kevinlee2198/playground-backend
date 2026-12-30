package com.wilton.playground.report.repository;

import java.time.Instant;

public interface WaitingReportsRow {

    Long getCaseId();

    int getReportCount();

    int getUrgentCount();

    Instant getSince();
}
