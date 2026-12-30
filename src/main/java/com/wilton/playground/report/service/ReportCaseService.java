package com.wilton.playground.report.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.report.domain.Report;
import com.wilton.playground.report.domain.ReportAction;
import com.wilton.playground.report.domain.ReportCase;
import com.wilton.playground.report.domain.ReportDecision;
import com.wilton.playground.report.service.dto.WaitingReports;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Window;

/**
 * What the staff see and decide. The methods that take the caller throw {@link ResourceNotFoundException} for
 * everybody else, as for a case that does not exist. The others are for what belongs to cases already read that way.
 */
public interface ReportCaseService {

    boolean mayDecide(PlaygroundPrincipal caller);

    List<ReportCase> getWaitingCases(PlaygroundPrincipal caller);

    Window<ReportAction> getDecisions(Scrollable scrollable, PlaygroundPrincipal caller);

    ReportCase getCase(Long id, PlaygroundPrincipal caller);

    ReportCase decide(Long caseId, int lastReportNumber, ReportDecision decision, PlaygroundPrincipal caller);

    Map<Long, ReportCase> casesById(Collection<Long> ids);

    Map<Long, WaitingReports> waitingByCase(Collection<Long> caseIds);

    Map<Long, List<Report>> reportsByCase(Collection<Long> caseIds);

    Map<Long, List<ReportAction>> decisionsByCase(Collection<Long> caseIds);
}
