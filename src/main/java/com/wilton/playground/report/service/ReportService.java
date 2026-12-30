package com.wilton.playground.report.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.report.service.dto.ReportRequest;

public interface ReportService {

    void report(ReportRequest request, PlaygroundPrincipal reporter, BlockedUserContext reportersBlocks);
}
