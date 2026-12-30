package com.wilton.playground.report.service.dto.event;

import java.util.List;
import java.util.UUID;

public record ReportDecidedEvent(UUID eventId, List<Long> reporterIds, boolean tookAction) {

    public ReportDecidedEvent(List<Long> reporterIds, boolean tookAction) {
        this(UUID.randomUUID(), reporterIds, tookAction);
    }
}
