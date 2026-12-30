package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ReportPart;
import com.wilton.playground.common.shared.ReportedLine;
import com.wilton.playground.common.shared.ReportedThing;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.ReportablePeople;
import com.wilton.playground.user.service.UserPreferencesService;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReportablePeopleImpl implements ReportablePeople {

    private final PlaygroundUserRepository playgroundUserRepository;
    private final UserPreferencesService userPreferencesService;

    @Autowired
    ReportablePeopleImpl(
            PlaygroundUserRepository playgroundUserRepository, UserPreferencesService userPreferencesService) {
        this.playgroundUserRepository = playgroundUserRepository;
        this.userPreferencesService = userPreferencesService;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ReportedThing> lockForReport(
            Long userId, PlaygroundPrincipal reader, BlockedUserContext readersBlocks) {
        return playgroundUserRepository
                .findWithShareLockById(userId)
                .filter(user -> !PersonDisplay.hides(user.getId(), readersBlocks))
                .map(user -> new ReportedThing(user.getId(), linesOf(user, reader), null));
    }

    private List<ReportedLine> linesOf(PlaygroundUser user, PlaygroundPrincipal reader) {
        boolean profileVisible = !userPreferencesService
                .filterProfileVisible(List.of(user.getId()), reader)
                .isEmpty();
        return Stream.concat(
                        ReportedLine.of(ReportPart.DISPLAY_NAME, user.getDisplayName()),
                        ReportedLine.of(ReportPart.BIOGRAPHY, profileVisible ? user.getBiography() : null))
                .toList();
    }
}
