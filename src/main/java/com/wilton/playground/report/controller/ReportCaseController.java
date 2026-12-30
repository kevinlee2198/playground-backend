package com.wilton.playground.report.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.report.controller.dto.DecideReportInputGraphQLDto;
import com.wilton.playground.report.controller.dto.DecideReportResponseGraphQLDto;
import com.wilton.playground.report.controller.dto.ReportActionGraphQLDto;
import com.wilton.playground.report.controller.dto.ReportCaseGraphQLDto;
import com.wilton.playground.report.controller.dto.ReportCopyGraphQLDto;
import com.wilton.playground.report.controller.dto.ReportGraphQLDto;
import com.wilton.playground.report.controller.dto.ReportedFileGraphQLDto;
import com.wilton.playground.report.domain.Report;
import com.wilton.playground.report.domain.ReportAction;
import com.wilton.playground.report.domain.ReportCase;
import com.wilton.playground.report.domain.ReportLine;
import com.wilton.playground.report.service.ReportCaseService;
import com.wilton.playground.report.service.dto.DecideReportRequest;
import com.wilton.playground.report.service.dto.WaitingReports;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.service.AccountNames;
import com.wilton.playground.user.service.ReportablePeople;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ReportCaseController {

    private static final Sort NEWEST_FIRST =
            Sort.by("createdDate").descending().and(Sort.by("id").descending());

    private final ReportCaseService reportCaseService;
    private final ReportablePeople reportablePeople;
    private final ResourceService resourceService;

    @Autowired
    ReportCaseController(
            ReportCaseService reportCaseService, ReportablePeople reportablePeople, ResourceService resourceService) {
        this.reportCaseService = reportCaseService;
        this.reportablePeople = reportablePeople;
        this.resourceService = resourceService;
    }

    @SchemaMapping(typeName = "CurrentUser", field = "decidesReports")
    public boolean decidesReports(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        return reportCaseService.mayDecide(principal);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public List<ReportCaseGraphQLDto> waitingReportCases(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        return reportCaseService.getWaitingCases(principal).stream()
                .map(ReportCaseGraphQLDto::of)
                .toList();
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<ReportActionGraphQLDto> reportDecisions(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Scrollable newest = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                NEWEST_FIRST);
        return reportCaseService.getDecisions(newest, principal).map(ReportActionGraphQLDto::of);
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public ReportCaseGraphQLDto reportCase(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return ReportCaseGraphQLDto.of(reportCaseService.getCase(id, principal));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object decideReport(
            @Argument DecideReportInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new DecideReportResponseGraphQLDto(ReportCaseGraphQLDto.of(reportCaseService.decide(
                new DecideReportRequest(input.caseId(), input.lastReportNumber(), input.decision()), principal)));
    }

    @BatchMapping(typeName = "ReportCase", field = "waiting")
    public Map<ReportCaseGraphQLDto, WaitingReports> waiting(List<ReportCaseGraphQLDto> cases) {
        Map<Long, WaitingReports> waiting = reportCaseService.waitingByCase(idsOf(cases));
        return resolve(cases, reportCase -> waiting.get(reportCase.id()));
    }

    @BatchMapping(typeName = "ReportCase", field = "reports")
    public Map<ReportCaseGraphQLDto, List<ReportGraphQLDto>> reports(List<ReportCaseGraphQLDto> cases) {
        Map<Long, List<Report>> reports = reportCaseService.reportsByCase(idsOf(cases));
        return resolve(
                cases,
                reportCase -> reports.getOrDefault(reportCase.id(), List.of()).stream()
                        .map(ReportGraphQLDto::of)
                        .toList());
    }

    @BatchMapping(typeName = "ReportCase", field = "copies")
    public Map<ReportCaseGraphQLDto, List<ReportCopyGraphQLDto>> copies(List<ReportCaseGraphQLDto> cases) {
        Map<Long, List<Report>> reports = reportCaseService.reportsByCase(idsOf(cases));
        return resolve(cases, reportCase -> distinctCopies(reports.getOrDefault(reportCase.id(), List.of())));
    }

    @BatchMapping(typeName = "ReportCase", field = "actions")
    public Map<ReportCaseGraphQLDto, List<ReportActionGraphQLDto>> actions(List<ReportCaseGraphQLDto> cases) {
        Map<Long, List<ReportAction>> actions = reportCaseService.decisionsByCase(idsOf(cases));
        return resolve(
                cases,
                reportCase -> actions.getOrDefault(reportCase.id(), List.of()).stream()
                        .map(ReportActionGraphQLDto::of)
                        .toList());
    }

    @BatchMapping(typeName = "ReportAction", field = "reportCase")
    public Map<ReportActionGraphQLDto, ReportCaseGraphQLDto> reportCase(List<ReportActionGraphQLDto> actions) {
        Map<Long, ReportCase> cases = reportCaseService.casesById(
                actions.stream().map(ReportActionGraphQLDto::caseId).distinct().toList());
        return resolve(actions, action -> ReportCaseGraphQLDto.of(cases.get(action.caseId())));
    }

    @BatchMapping(typeName = "ReportCase", field = "responsible")
    public Map<ReportCaseGraphQLDto, AccountNames> responsible(List<ReportCaseGraphQLDto> cases) {
        return people(cases, ReportCaseGraphQLDto::responsibleId);
    }

    @BatchMapping(typeName = "Report", field = "reporter")
    public Map<ReportGraphQLDto, AccountNames> reporter(List<ReportGraphQLDto> reports) {
        return people(reports, ReportGraphQLDto::reporterId);
    }

    @BatchMapping(typeName = "ReportLine", field = "author")
    public Map<ReportLine, AccountNames> author(List<ReportLine> lines) {
        return people(lines, ReportLine::authorId);
    }

    @BatchMapping(typeName = "ReportAction", field = "decidedBy")
    public Map<ReportActionGraphQLDto, AccountNames> decidedBy(List<ReportActionGraphQLDto> actions) {
        return people(actions, ReportActionGraphQLDto::decidedById);
    }

    @SchemaMapping(typeName = "ReportedFile", field = "url")
    public String url(ReportedFileGraphQLDto file) {
        return resourceService.heldFileUrl(file.key(), file.format());
    }

    private <T> Map<T, AccountNames> people(List<T> sources, Function<T, Long> personId) {
        Map<Long, AccountNames> people = reportablePeople.namesForStaff(sources.stream()
                .map(personId)
                .filter(Objects::nonNull)
                .distinct()
                .toList());
        return resolve(sources, source -> people.get(personId.apply(source)));
    }

    private static List<ReportCopyGraphQLDto> distinctCopies(List<Report> reports) {
        List<ReportCopyGraphQLDto> copies = new ArrayList<>();
        for (Report report : reports) {
            ReportCopyGraphQLDto copy = ReportCopyGraphQLDto.of(report);
            if (copies.stream().noneMatch(copy::showsTheSameAs)) {
                copies.add(copy);
            }
        }
        return copies;
    }

    private static Collection<Long> idsOf(List<ReportCaseGraphQLDto> cases) {
        return cases.stream().map(ReportCaseGraphQLDto::id).toList();
    }

    private static <S, T> Map<S, T> resolve(List<S> sources, Function<S, T> value) {
        Map<S, T> resolved = new HashMap<>();
        sources.forEach(source -> resolved.put(source, value.apply(source)));
        return resolved;
    }
}
