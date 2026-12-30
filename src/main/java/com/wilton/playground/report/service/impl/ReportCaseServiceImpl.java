package com.wilton.playground.report.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.report.domain.Report;
import com.wilton.playground.report.domain.ReportAction;
import com.wilton.playground.report.domain.ReportCase;
import com.wilton.playground.report.domain.ReportReason;
import com.wilton.playground.report.repository.ReportActionRepository;
import com.wilton.playground.report.repository.ReportCaseRepository;
import com.wilton.playground.report.repository.ReportRepository;
import com.wilton.playground.report.repository.WaitingReportsRow;
import com.wilton.playground.report.service.ReportCaseService;
import com.wilton.playground.report.service.dto.DecideReportRequest;
import com.wilton.playground.report.service.dto.WaitingReports;
import com.wilton.playground.report.service.dto.event.ReportDecidedEvent;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReportCaseServiceImpl implements ReportCaseService {

    private static final Logger log = LoggerFactory.getLogger(ReportCaseServiceImpl.class);

    private static final String RESOURCE_NAME = "report_case";
    private static final Limit MOST_WAITING_CASES = Limit.of(100);

    private final ReportCaseRepository reportCaseRepository;
    private final ReportRepository reportRepository;
    private final ReportActionRepository reportActionRepository;
    private final PermissionService permissionService;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    ReportCaseServiceImpl(
            ReportCaseRepository reportCaseRepository,
            ReportRepository reportRepository,
            ReportActionRepository reportActionRepository,
            PermissionService permissionService,
            ApplicationEventPublisher applicationEventPublisher) {
        this.reportCaseRepository = reportCaseRepository;
        this.reportRepository = reportRepository;
        this.reportActionRepository = reportActionRepository;
        this.permissionService = permissionService;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    public boolean mayDecide(PlaygroundPrincipal caller) {
        return SecurityUtil.canUserPerformAction(
                permissionService, caller, RESOURCE_NAME, null, PlaygroundResourceAction.DECIDE, Map::of);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ReportCase> getWaitingCases(PlaygroundPrincipal caller) {
        requireStaff(caller, null);
        return reportCaseRepository.findWaiting(ReportReason.URGENT, MOST_WAITING_CASES);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ReportAction> getDecisions(Scrollable scrollable, PlaygroundPrincipal caller) {
        requireStaff(caller, null);
        return reportActionRepository.findAllBy(scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public ReportCase getCase(Long id, PlaygroundPrincipal caller) {
        requireStaff(caller, id);
        return reportCaseRepository.findById(id).orElseThrow(() -> notFound(id));
    }

    @Override
    @Transactional
    public ReportCase decide(DecideReportRequest request, PlaygroundPrincipal caller) {
        requireStaff(caller, request.caseId());
        ReportCase reportCase =
                reportCaseRepository.findWithLockById(request.caseId()).orElseThrow(() -> notFound(request.caseId()));

        ReportAction action =
                reportActionRepository.save(new ReportAction(reportCase.getId(), request.decision(), caller.id()));
        List<Report> covered = reportRepository.findByCaseIdAndActionIdIsNullAndNumberLessThanEqual(
                reportCase.getId(), request.lastReportNumber());
        covered.forEach(report -> report.decidedBy(action));
        if (!covered.isEmpty()) {
            applicationEventPublisher.publishEvent(new ReportDecidedEvent(
                    covered.stream().map(Report::getReporterId).distinct().toList(),
                    request.decision().takesAction()));
        }
        return reportCase;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ReportCase> casesById(Collection<Long> ids) {
        return reportCaseRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(ReportCase::getId, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, WaitingReports> waitingByCase(Collection<Long> caseIds) {
        return reportRepository.findWaitingReports(caseIds, ReportReason.URGENT).stream()
                .collect(Collectors.toMap(
                        WaitingReportsRow::getCaseId,
                        row -> new WaitingReports(row.getUrgentCount() > 0, row.getReportCount(), row.getSince())));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Report>> reportsByCase(Collection<Long> caseIds) {
        return reportRepository.findByCaseIdInOrderByNumberAsc(caseIds).stream()
                .collect(Collectors.groupingBy(Report::getCaseId));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<ReportAction>> decisionsByCase(Collection<Long> caseIds) {
        return reportActionRepository.findByCaseIdInOrderByCreatedDateAscIdAsc(caseIds).stream()
                .collect(Collectors.groupingBy(ReportAction::getCaseId));
    }

    private void requireStaff(PlaygroundPrincipal caller, Long caseId) {
        if (!mayDecide(caller)) {
            SecurityUtil.logDenied(log, caller, RESOURCE_NAME, caseId, PlaygroundResourceAction.DECIDE, "NOT_FOUND");
            throw notFound(caseId);
        }
    }

    private static ResourceNotFoundException notFound(Long caseId) {
        return new ResourceNotFoundException(RESOURCE_NAME, "id", caseId);
    }
}
