package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.shared.ReportPart;
import com.wilton.playground.common.shared.ReportedLine;
import com.wilton.playground.common.shared.ReportedThing;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.ReportablePeople;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReportablePeopleImpl implements ReportablePeople {

    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    ReportablePeopleImpl(PlaygroundUserRepository playgroundUserRepository) {
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ReportedThing> lockForReport(Long userId, BlockedUserContext readersBlocks) {
        return playgroundUserRepository
                .findWithShareLockById(userId)
                .filter(user -> !PersonDisplay.hides(user.getId(), readersBlocks))
                .map(user -> new ReportedThing(
                        user.getId(),
                        Stream.concat(
                                        ReportedLine.of(ReportPart.DISPLAY_NAME, user.getDisplayName()),
                                        ReportedLine.of(ReportPart.BIOGRAPHY, user.getBiography()))
                                .toList(),
                        null));
    }
}
