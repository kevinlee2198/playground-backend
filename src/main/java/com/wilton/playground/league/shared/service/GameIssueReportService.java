package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;

public interface GameIssueReportService {

    void reportGameIssue(ReportGameIssueRequest request, PlaygroundPrincipal principal);
}
