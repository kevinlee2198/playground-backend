package com.wilton.playground.report.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ReportedThing;
import com.wilton.playground.core.service.ReportableGames;
import com.wilton.playground.notification.service.ReportableMessages;
import com.wilton.playground.report.domain.Report;
import com.wilton.playground.report.domain.ReportKind;
import com.wilton.playground.report.repository.ReportRepository;
import com.wilton.playground.report.service.ReportService;
import com.wilton.playground.report.service.dto.ReportRequest;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.service.ReportablePeople;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
class ReportServiceImpl implements ReportService {

    private final ReportRepository reportRepository;
    private final ReportablePeople reportablePeople;
    private final ReportableGames reportableGames;
    private final ReportableMessages reportableMessages;
    private final ResourceService resourceService;
    private final AdvisoryLock advisoryLock;
    private final ReportRateLimiter reportRateLimiter;

    @Autowired
    ReportServiceImpl(
            ReportRepository reportRepository,
            ReportablePeople reportablePeople,
            ReportableGames reportableGames,
            ReportableMessages reportableMessages,
            ResourceService resourceService,
            AdvisoryLock advisoryLock,
            ReportRateLimiter reportRateLimiter) {
        this.reportRepository = reportRepository;
        this.reportablePeople = reportablePeople;
        this.reportableGames = reportableGames;
        this.reportableMessages = reportableMessages;
        this.resourceService = resourceService;
        this.advisoryLock = advisoryLock;
        this.reportRateLimiter = reportRateLimiter;
    }

    @Override
    @Transactional
    public void report(ReportRequest request, PlaygroundPrincipal reporter, BlockedUserContext reportersBlocks) {
        String note = noteOf(request);
        advisoryLock.lock(List.of("report:" + reporter.id()));
        if (reportRepository.existsByReporterIdAndRequestId(reporter.id(), request.requestId())) {
            return;
        }

        ReportedThing thing = lock(request, reporter, reportersBlocks)
                .filter(found -> mayReport(reporter, request.kind(), found))
                .orElseThrow(() -> new ResourceNotFoundException(request.kind().name(), "id", request.subjectId()));
        reportRateLimiter.consume(reporter.id());

        String kind = request.kind().name();
        reportRepository.openCase(kind, request.subjectId(), thing.responsibleId());
        Long caseId = reportRepository.lockCase(kind, request.subjectId());
        reportRepository.save(new Report(
                caseId,
                reportRepository.nextNumber(caseId),
                reporter.id(),
                request.requestId(),
                request.reason(),
                note,
                thing));
    }

    private static String noteOf(ReportRequest request) {
        if (!StringUtils.hasText(request.note())) {
            return null;
        }
        String note = request.note().strip();
        if (note.length() > Report.MAX_NOTE_LENGTH) {
            throw new SizeException();
        }
        return note;
    }

    private Optional<ReportedThing> lock(
            ReportRequest request, PlaygroundPrincipal reporter, BlockedUserContext reportersBlocks) {
        Long id = request.subjectId();
        return switch (request.kind()) {
            case PERSON ->
                reportablePeople.lockForReport(id, reporter, reportersBlocks).map(this::withPicture);
            case GAME -> reportableGames.lockGameForReport(id, request.shareToken(), reporter);
            case CHAT_MESSAGE -> reportableMessages.lockForReport(id, reporter);
            case GAME_MEDIA -> reportableGames.lockMediaForReport(id, request.shareToken(), reporter, reportersBlocks);
        };
    }

    private ReportedThing withPicture(ReportedThing person) {
        return new ReportedThing(
                person.responsibleId(),
                person.lines(),
                resourceService
                        .lockCurrent(UploadPurpose.USER_PROFILE_PICTURE, person.responsibleId())
                        .map(picture -> new ReportedThing.File(
                                picture.getKey(), picture.getFormat().mimeType()))
                        .orElse(null));
    }

    private static boolean mayReport(PlaygroundPrincipal reporter, ReportKind kind, ReportedThing thing) {
        return kind == ReportKind.GAME || !reporter.id().equals(thing.responsibleId());
    }
}
