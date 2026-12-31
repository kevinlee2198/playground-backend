package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.repository.AthletePlaceRow;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

record GameState(
        GameStatus status,
        boolean recorded,
        boolean ofSeries,
        boolean inLeague,
        boolean closedByItsLeague,
        boolean begun,
        boolean startAhead,
        boolean placeOpen,
        ParticipationRule rule,
        Attendance attendance,
        Set<Long> sideIds,
        Map<Long, Long> leagueTeamIdBySideId,
        List<AthletePlaceRow> athletes,
        GameResult result,
        Long viewerId) {

    private static final int GUESTS_OF_ONE_PERSON = 2;

    enum ResultState {
        NONE,
        WAITING,
        CONFIRMED,
        FORFEIT
    }

    ResultState resultState() {
        if (result == null) {
            return ResultState.NONE;
        }
        if (result.isForfeit()) {
            return ResultState.FORFEIT;
        }
        if (result.isConfirmed()) {
            return ResultState.CONFIRMED;
        }
        return result.isWaiting() ? ResultState.WAITING : ResultState.NONE;
    }

    boolean hasASettledLeagueResult() {
        return inLeague && isSettled();
    }

    private boolean isSettled() {
        return resultState() == ResultState.CONFIRMED || resultState() == ResultState.FORFEIT;
    }

    boolean takesAScore() {
        return hasBeenPlayed() && (!inLeague || status == GameStatus.IN_PROGRESS);
    }

    boolean takesAWinnerWithoutAScore() {
        return hasBeenPlayed() && !inLeague;
    }

    boolean takesAReport() {
        return hasBeenPlayed() && inLeague && resultState() != ResultState.FORFEIT;
    }

    boolean hasAWaitingResult() {
        return inLeague && resultState() == ResultState.WAITING;
    }

    boolean hasAResultToReopen() {
        return inLeague && resultState() != ResultState.NONE;
    }

    boolean canBeForfeited() {
        return inLeague && status != GameStatus.CANCELLED && !isSettled();
    }

    private boolean hasBeenPlayed() {
        return begun && status != GameStatus.CANCELLED;
    }

    boolean isSingles() {
        return rule.isSingles();
    }

    boolean viewerPlays() {
        return viewerIs(AthletePlaceRow::plays);
    }

    boolean viewerPlaysOnASide() {
        return viewerIs(AthletePlaceRow::playsOnASide);
    }

    AthletePlaceRow athleteOnASide(Long athleteId) {
        return athletes.stream()
                .filter(athlete -> athlete.playsOnASide() && athlete.id().equals(athleteId))
                .findFirst()
                .orElse(null);
    }

    boolean viewerPlaysOn(Long sideId) {
        return viewerIs(athlete -> athlete.playsOn(sideId));
    }

    boolean viewerSaidIn() {
        return viewerIs(athlete -> athlete.answer() == GameAnswer.IN);
    }

    boolean viewerIsOnASideInALeague() {
        return inLeague && viewerIs(athlete -> athlete.sideId() != null);
    }

    private boolean viewerIs(Predicate<AthletePlaceRow> athlete) {
        return viewerId != null
                && athletes.stream()
                        .filter(each -> viewerId.equals(each.userId()))
                        .anyMatch(athlete);
    }

    boolean viewerMayHaveAnotherGuest() {
        return viewerId != null
                && athletes.stream()
                                .filter(athlete -> viewerId.equals(athlete.broughtByUserId()))
                                .count()
                        < GUESTS_OF_ONE_PERSON;
    }

    boolean hasRoomForSingles() {
        return isSingles() && (!rule.addsASideEach(attendance.places()) || hasRoomForASide());
    }

    boolean hasRoomForATeam() {
        return !isSingles() && hasRoomForASide();
    }

    boolean hasRoomOn(Long sideId) {
        long playing =
                athletes.stream().filter(athlete -> athlete.playsOn(sideId)).count();
        return !isSingles() && sideIds.contains(sideId) && rule.allowsTeamOf(playing + 1);
    }

    boolean letsTheViewerIn() {
        return viewerPlays() || attendance.letsTheNextOneIn();
    }

    List<Long> athleteUserIds() {
        return userIdsOf(athletes.stream().filter(AthletePlaceRow::plays));
    }

    List<Long> placeUserIds() {
        return userIdsOf(athletes.stream());
    }

    private static List<Long> userIdsOf(Stream<AthletePlaceRow> athletes) {
        return athletes.map(AthletePlaceRow::userId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private boolean hasRoomForASide() {
        return ParticipationRule.allowsSidesOf(sideIds.size() + 1);
    }
}
