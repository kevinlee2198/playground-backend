package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PersonService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameInvitationServiceImpl implements GameInvitationService {

    private static final Logger log = LoggerFactory.getLogger(GameInvitationServiceImpl.class);

    private final GameAthleteRepository gameAthleteRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PersonService personService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final FollowService followService;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final GameWriteGate gameWriteGate;
    private final GameEventPublisher gameEventPublisher;
    private final GameActions gameActions;
    private final GameAnswers gameAnswers;

    @Autowired
    GameInvitationServiceImpl(
            GameAthleteRepository gameAthleteRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PersonService personService,
            GameOwnershipResolver gameOwnershipResolver,
            FollowService followService,
            ApplicationEventPublisher applicationEventPublisher,
            GameWriteGate gameWriteGate,
            GameEventPublisher gameEventPublisher,
            GameActions gameActions,
            GameAnswers gameAnswers) {
        this.gameAthleteRepository = gameAthleteRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.personService = personService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.followService = followService;
        this.applicationEventPublisher = applicationEventPublisher;
        this.gameWriteGate = gameWriteGate;
        this.gameEventPublisher = gameEventPublisher;
        this.gameActions = gameActions;
        this.gameAnswers = gameAnswers;
    }

    @Override
    @Transactional
    public List<Long> sendInvitations(Long gameId, List<Long> userIds, PlaygroundPrincipal principal) {
        LockedGame locked = lockForInviting(gameId, principal);
        Set<Long> organizerIds = gameOwnershipResolver.resolve(gameId).ownerAndEditorIds();
        Map<Long, GameAthlete> places = new HashMap<>();
        for (GameAthlete place : gameAthleteRepository.findByGame_IdOrderByIdAsc(gameId)) {
            places.put(place.getPerson().getUserId(), place);
        }

        List<Long> invited = new ArrayList<>();
        List<Long> notInvited = new ArrayList<>();
        for (Long userId : new LinkedHashSet<>(userIds)) {
            GameAthlete place = places.get(userId);
            if (isAsked(place)) {
                continue;
            }
            if (place == null && !organizerIds.contains(userId) && mayBeInvitedBy(principal.id(), userId)) {
                invited.add(userId);
            } else {
                notInvited.add(userId);
            }
        }
        if (!invited.isEmpty()) {
            PlaygroundUser inviter = playgroundUserRepository.getReferenceById(principal.id());
            gameAthleteRepository.saveAll(personService.getOwnPersons(invited).stream()
                    .map(person -> GameAthlete.invited(locked.game(), person, inviter))
                    .toList());
            invited.forEach(userId -> applicationEventPublisher.publishEvent(
                    new GameInvitationNotificationEvent(userId, gameId, principal.id())));
            gameEventPublisher.pushGameChanged(gameId);
            log.debug("Invited {} people to game {}", invited.size(), gameId);
        }
        return notInvited;
    }

    private boolean mayBeInvitedBy(Long inviterId, Long userId) {
        return !userId.equals(inviterId)
                && playgroundUserRepository.existsById(userId)
                && !followService.isEitherUserBlocked(inviterId, userId);
    }

    @Override
    @Transactional
    public void withdrawInvitations(Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal) {
        LockedGame locked = lockForInviting(gameId, principal);
        List<GameAthlete> places = gameAthleteRepository.findByGame_IdAndIdIn(gameId, athleteIds);
        if (places.isEmpty()) {
            return;
        }
        if (!places.stream().allMatch(place -> isAsked(place) || isTheAnswerOfAGuest(place, locked))) {
            throw new WrongStateException();
        }
        gameAthleteRepository.deleteAll(places);
        gameEventPublisher.pushGameChanged(gameId);
        log.debug("Withdrew {} invitations to game {}", places.size(), gameId);
    }

    private LockedGame lockForInviting(Long gameId, PlaygroundPrincipal principal) {
        LockedGame locked = gameWriteGate
                .lockForWrite(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        gameActions.require(Set.of(GameQuestion.ofGame(gameId, GameAction.INVITE)), locked, principal);
        return locked;
    }

    private static boolean isAsked(GameAthlete place) {
        return place != null && place.getAnswer() == null && !place.isPlays();
    }

    private boolean isTheAnswerOfAGuest(GameAthlete place, LockedGame locked) {
        return place.getAnswer() == GameAnswer.OUT
                && !gameAnswers.isExpectedIn(locked.game(), place.getPerson().getUserId());
    }
}
