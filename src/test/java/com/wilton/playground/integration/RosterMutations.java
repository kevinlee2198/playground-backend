package com.wilton.playground.integration;

import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class RosterMutations {

    static final String SIDE_ADDED = "AddSideResponse";
    static final String ATHLETE_ADDED = "AddAthleteResponse";
    static final String ANSWERED = "AnswerGameResponse";
    static final String ATHLETE_MOVED = "MoveAthleteResponse";
    static final String ATHLETES_REMOVED = "RemoveAthletesResponse";
    static final String SIDE_REMOVED = "RemoveSideResponse";

    private RosterMutations() {}

    static String addSide(Object gameId, String name, Object... userIds) {
        return addSideWith(UUID.randomUUID(), gameId, name, userIds);
    }

    static String addSideWith(UUID requestId, Object gameId, String name, Object... userIds) {
        return "addSide(input: { requestId: \"%s\", gameId: %s, name: \"%s\", userIds: [%s] })"
                .formatted(requestId, gameId, name, listed(userIds));
    }

    static String addToTeam(Object gameId, Object sideId, Object userId) {
        return addAthlete(UUID.randomUUID(), gameId, sideId, userId(userId));
    }

    static String addGuestToTeam(Object gameId, Object sideId, String name) {
        return addAthlete(UUID.randomUUID(), gameId, sideId, guestName(name));
    }

    static String addToSingles(Object gameId, Object userId) {
        return addAthlete(UUID.randomUUID(), gameId, null, userId(userId));
    }

    static String addGuestToSingles(Object gameId, String name) {
        return addAthlete(UUID.randomUUID(), gameId, null, guestName(name));
    }

    static String addAthlete(UUID requestId, Object gameId, Object sideId, String athlete) {
        return "addAthlete(input: { requestId: \"%s\", gameId: %s, sideId: %s, athlete: { %s } })"
                .formatted(requestId, gameId, sideId, athlete);
    }

    static String userId(Object userId) {
        return "userId: %s".formatted(userId);
    }

    static String guestName(String name) {
        return "guestName: \"%s\"".formatted(name);
    }

    static String guestUsedBefore(Object guestId) {
        return "guestId: %s".formatted(guestId);
    }

    static String sayIn(Object gameId) {
        return "answerGame(input: { gameId: %s, answer: IN })".formatted(gameId);
    }

    static String sayIn(Object gameId, Object sideId) {
        return "answerGame(input: { gameId: %s, answer: IN, sideId: %s })".formatted(gameId, sideId);
    }

    static String sayCannot(Object gameId) {
        return "answerGame(input: { gameId: %s, answer: OUT })".formatted(gameId);
    }

    static String moveAthlete(Object athleteId, Object sideId) {
        return "moveAthlete(input: { athleteId: %s, sideId: %s })".formatted(athleteId, sideId);
    }

    static String removeAthletes(Object gameId, Object... athleteIds) {
        return "removeAthletes(input: { gameId: %s, athleteIds: [%s] })".formatted(gameId, listed(athleteIds));
    }

    static String withdrawInvitations(Object gameId, Object... athleteIds) {
        return "withdrawGameInvitations(input: { gameId: %s, athleteIds: [%s] })".formatted(gameId, listed(athleteIds));
    }

    static String removeSide(Object sideId) {
        return "removeSide(input: { id: %s })".formatted(sideId);
    }

    static String refreshSide(Object sideId) {
        return "refreshSideFromTeam(input: { sideId: %s })".formatted(sideId);
    }

    static String sideFrom(HttpGraphQlTester caller, String call) {
        String field = call.substring(0, call.indexOf('('));
        String response = field.equals("addSide") ? SIDE_ADDED : ATHLETE_ADDED;
        return caller.document("mutation { %s { ... on %s { side { id } } } }".formatted(call, response))
                .execute()
                .path(field + ".side.id")
                .entity(String.class)
                .get();
    }

    private static String listed(Object... ids) {
        return Arrays.stream(ids).map(String::valueOf).collect(Collectors.joining(", "));
    }
}
