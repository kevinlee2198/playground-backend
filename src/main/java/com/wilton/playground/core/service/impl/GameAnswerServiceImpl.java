package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameAnswerService;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameGroupMembers;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideAction;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.AnswerCount;
import com.wilton.playground.core.service.dto.AnswersOfGame;
import com.wilton.playground.core.service.dto.GivenAnswer;
import com.wilton.playground.core.service.impl.AnswerReaders.ReadableAnswers;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameAnswerServiceImpl implements GameAnswerService {

    private static final Set<GameInvitationStatus> STANDING =
            Set.of(GameInvitationStatus.PENDING, GameInvitationStatus.ACCEPTED);

    private final GameRepository gameRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameInvitationRepository gameInvitationRepository;
    private final GameWriteGate gameWriteGate;
    private final GameActions gameActions;
    private final GameAnswers gameAnswers;
    private final AnswerReaders answerReaders;
    private final GameGroupMembers gameGroupMembers;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    GameAnswerServiceImpl(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            GameInvitationRepository gameInvitationRepository,
            GameWriteGate gameWriteGate,
            GameActions gameActions,
            GameAnswers gameAnswers,
            AnswerReaders answerReaders,
            GameGroupMembers gameGroupMembers,
            GameEventPublisher gameEventPublisher) {
        this.gameRepository = gameRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameInvitationRepository = gameInvitationRepository;
        this.gameWriteGate = gameWriteGate;
        this.gameActions = gameActions;
        this.gameAnswers = gameAnswers;
        this.answerReaders = answerReaders;
        this.gameGroupMembers = gameGroupMembers;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional
    public Game answer(Long gameId, GameAnswer answer, Long sideId, PlaygroundPrincipal principal) {
        if (answer == GameAnswer.WAITING || answer == GameAnswer.OUT && sideId != null) {
            throw new InvalidRequestException();
        }
        LockedGame locked = gameWriteGate
                .lockForWrite(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        if (isAlreadySo(gameId, answer, sideId, principal)) {
            return locked.game();
        }
        gameActions.require(questionsFor(gameId, answer, sideId), locked, principal);
        boolean placeChanged = true;
        if (answer == GameAnswer.IN) {
            gameAnswers.sayIn(locked, principal.id(), sideId);
        } else {
            placeChanged = gameAnswers.sayCannot(locked, principal.id());
        }
        boolean invitationAnswered = answerInvitation(gameId, answer, principal);
        if (placeChanged || invitationAnswered) {
            gameEventPublisher.pushGameChanged(gameId);
        }
        return locked.game();
    }

    private boolean isAlreadySo(Long gameId, GameAnswer answer, Long sideId, PlaygroundPrincipal principal) {
        return gameAthleteRepository
                .findByGame_IdAndPerson_UserId(gameId, principal.id())
                .filter(athlete -> athlete.getAnswer() == answer)
                .filter(athlete -> sideId == null || athlete.isOn(sideId))
                .isPresent();
    }

    private static Set<GameQuestion> questionsFor(Long gameId, GameAnswer answer, Long sideId) {
        if (answer == GameAnswer.OUT) {
            return Set.of(GameQuestion.declining(gameId));
        }
        GameQuestion game = GameQuestion.ofGame(gameId, GameAction.ANSWER);
        return sideId == null ? Set.of(game) : Set.of(game, GameQuestion.ofSide(gameId, sideId, GameSideAction.ANSWER));
    }

    private boolean answerInvitation(Long gameId, GameAnswer answer, PlaygroundPrincipal principal) {
        GameInvitation invitation = gameInvitationRepository
                .findWithLockByGame_IdAndInvitee_IdAndStatusIn(gameId, principal.id(), STANDING)
                .orElse(null);
        if (invitation == null) {
            return false;
        }
        if (answer == GameAnswer.OUT) {
            gameInvitationRepository.delete(invitation);
        } else if (invitation.getStatus() == GameInvitationStatus.PENDING) {
            invitation.setStatus(GameInvitationStatus.ACCEPTED);
            invitation.setAcceptedDate(Instant.now());
        }
        return true;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, AnswersOfGame> answersByGameId(Set<Long> gameIds, PlaygroundPrincipal viewer) {
        List<Game> games = gameRepository.findAllById(gameIds);
        if (games.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<GameAthlete>> athletes = gameAthleteRepository.findByGame_IdInOrderByIdAsc(gameIds).stream()
                .collect(Collectors.groupingBy(athlete -> athlete.getGame().getId()));
        Set<Long> leagueGameIds = games.stream()
                .filter(game -> game.getLeagueId() != null)
                .map(Game::getId)
                .collect(Collectors.toSet());
        ReadableAnswers readable = answerReaders.readableBy(viewer, gameIds, leagueGameIds);
        Instant now = Instant.now();
        Set<Long> groupIds = games.stream()
                .filter(game -> readable.wholeGameIds().contains(game.getId()) && ComingGames.isComing(game, now))
                .map(Game::getGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Set<Long>> members = groupIds.isEmpty() ? Map.of() : gameGroupMembers.accountIdsByGroupId(groupIds);
        return games.stream()
                .collect(Collectors.toMap(
                        Game::getId,
                        game -> answersOf(
                                game,
                                athletes.getOrDefault(game.getId(), List.of()),
                                readable,
                                ComingGames.isComing(game, now),
                                members)));
    }

    private static AnswersOfGame answersOf(
            Game game,
            List<GameAthlete> athletes,
            ReadableAnswers readable,
            boolean coming,
            Map<Long, Set<Long>> members) {
        boolean known = readable.wholeGameIds().contains(game.getId());
        Set<Long> placeUserIds = athletes.stream()
                .map(athlete -> athlete.getPerson().getUserId())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> withoutAPlace = new HashSet<>();
        if (game.getGroupId() != null) {
            withoutAPlace.addAll(members.getOrDefault(game.getGroupId(), Set.of()));
            withoutAPlace.removeAll(placeUserIds);
        }
        Map<Long, List<GameAthlete>> bySideId = athletes.stream()
                .filter(athlete -> athlete.getSide() != null)
                .collect(Collectors.groupingBy(athlete -> athlete.getSide().getId()));
        Map<Long, AnswerCount> countBySideId = new HashMap<>();
        bySideId.forEach((sideId, onSide) -> countBySideId.put(sideId, countOf(onSide, 0, known, coming)));
        Map<Long, List<GameAthlete>> cannotBySideId = new HashMap<>();
        for (Long sideId : readable.ownSidesOf(game.getId())) {
            List<GameAthlete> onSide = bySideId.getOrDefault(sideId, List.of());
            countBySideId.put(sideId, countOf(onSide, 0, true, coming));
            cannotBySideId.put(sideId, withAnswer(onSide, GameAnswer.OUT));
        }
        List<GameAthlete> waiting = withAnswer(athletes, GameAnswer.WAITING).stream()
                .sorted(GameAnswers.LONGEST_WAITING_FIRST)
                .toList();
        return new AnswersOfGame(
                game.getId(),
                game.getGroupId(),
                countOf(athletes, withoutAPlace.size(), known, coming),
                countBySideId,
                cannotBySideId,
                waiting.size(),
                athletes.stream()
                        .filter(athlete -> athlete.isPlays() && athlete.getSide() == null)
                        .toList(),
                known ? waiting : null,
                known ? withAnswer(athletes, GameAnswer.OUT) : null,
                placeUserIds);
    }

    private static AnswerCount countOf(List<GameAthlete> athletes, int withoutAPlace, boolean known, boolean coming) {
        int silent = withAnswer(athletes, null).size() + withoutAPlace;
        return new AnswerCount(
                withAnswer(athletes, GameAnswer.IN).size(),
                known && coming ? silent : null,
                known ? withAnswer(athletes, GameAnswer.OUT).size() : null);
    }

    private static List<GameAthlete> withAnswer(Collection<GameAthlete> athletes, GameAnswer answer) {
        return athletes.stream()
                .filter(athlete -> athlete.getAnswer() == answer)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GameAthlete> ownPlacesByGameId(Set<Long> gameIds, PlaygroundPrincipal viewer) {
        return viewer == null
                ? Map.of()
                : gameAthleteRepository.findByGame_IdInAndPerson_UserId(gameIds, viewer.id()).stream()
                        .collect(Collectors.toMap(athlete -> athlete.getGame().getId(), Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<GivenAnswer> findKnownAnswers(Collection<GivenAnswer> answers, PlaygroundPrincipal viewer) {
        Predicate<GivenAnswer> isOwn = given -> viewer != null && viewer.id().equals(given.userId());
        List<GivenAnswer> ofOthers = answers.stream()
                .filter(given -> given.answer() != null && !isOwn.test(given))
                .toList();
        Set<Long> outsideALeague =
                findGamesOutsideALeague(gameIdsOf(ofOthers.stream().filter(given -> given.answer() == GameAnswer.IN)));
        Predicate<GivenAnswer> isForEverybody =
                given -> given.answer() == GameAnswer.IN && outsideALeague.contains(given.gameId());
        List<GivenAnswer> notForEverybody =
                ofOthers.stream().filter(Predicate.not(isForEverybody)).toList();
        ReadableAnswers readable = answerReaders.readableBy(
                viewer,
                gameIdsOf(notForEverybody.stream()),
                gameIdsOf(notForEverybody.stream().filter(given -> given.sideId() != null)));
        return answers.stream()
                .filter(given -> given.answer() != null)
                .filter(isOwn.or(isForEverybody).or(given -> readable.includes(given.gameId(), given.sideId())))
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findOwnPlacesAmong(Set<Long> athleteIds, PlaygroundPrincipal viewer) {
        return viewer == null || athleteIds.isEmpty()
                ? Set.of()
                : gameAthleteRepository.findIdsOfUserAmong(athleteIds, viewer.id());
    }

    private static Set<Long> gameIdsOf(Stream<GivenAnswer> answers) {
        return answers.map(GivenAnswer::gameId).collect(Collectors.toSet());
    }

    private Set<Long> findGamesOutsideALeague(Set<Long> gameIds) {
        return gameIds.isEmpty()
                ? Set.of()
                : gameRepository.findAuthRowsByIdIn(gameIds).stream()
                        .filter(game -> game.getLeagueId() == null)
                        .map(GameAuthRow::getId)
                        .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Integer> waitingPositions(Collection<GivenAnswer> answers, PlaygroundPrincipal viewer) {
        Set<GivenAnswer> known = findKnownAnswers(
                answers.stream()
                        .filter(given -> given.answer() == GameAnswer.WAITING)
                        .toList(),
                viewer);
        if (known.isEmpty()) {
            return Map.of();
        }
        Set<Long> knownIds = known.stream().map(GivenAnswer::athleteId).collect(Collectors.toSet());
        Map<Long, Integer> waitingInGame = new HashMap<>();
        Map<Long, Integer> positions = new HashMap<>();
        List<GameAthlete> inLine =
                gameAthleteRepository.findByGame_IdInAndAnswer(gameIdsOf(known.stream()), GameAnswer.WAITING).stream()
                        .sorted(GameAnswers.LONGEST_WAITING_FIRST)
                        .toList();
        for (GameAthlete athlete : inLine) {
            int position = waitingInGame.merge(athlete.getGame().getId(), 1, Integer::sum);
            if (knownIds.contains(athlete.getId())) {
                positions.put(athlete.getId(), position);
            }
        }
        return positions;
    }
}
