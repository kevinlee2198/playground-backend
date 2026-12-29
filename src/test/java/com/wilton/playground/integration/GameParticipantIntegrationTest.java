package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameParticipantIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String REFUSED = "RefusedError";

    @Test
    void aTeam_takesAPersonAndGivesThemUp_andIsRemoved() {
        Account owner = account("integ-participant-team");
        String gameId = basketballGame(owner);
        String teamId = addTeam(owner, gameId, "Team Alpha");
        assertThat(rosters.teamNamesOf(Long.valueOf(gameId))).containsExactly("Team Alpha");

        assertThat(mutationTypename(owner, rosters.addToTeam(teamId, owner.id())))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        assertThat(rosterOf(teamId)).containsExactly(owner.id());

        assertThat(mutationTypename(owner, rosters.takeOff(teamId, owner.id())))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);
        assertThat(rosterOf(teamId)).isEmpty();

        Map<String, Object> removed =
                mutation(owner, RosterMutations.removeSide(teamId), "... on RemoveSideResponse { gameId }");
        assertThat(removed)
                .containsEntry("__typename", RosterMutations.SIDE_REMOVED)
                .containsEntry("gameId", gameId);
        assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
    }

    @Nested
    class WhoMayRemove {

        @Test
        void aPlayer_canNeitherAddATeam_norRemoveTheirOwn_andTheOwnerCan() {
            Account owner = account("integ-participant-team-owner");
            Account player = account("integ-participant-team-player");
            String gameId = basketballGame(owner);
            String teamId = addTeam(owner, gameId, "Home", player.id());
            String addTeam = RosterMutations.addSide(gameId, "Away");
            String removeTeam = RosterMutations.removeSide(teamId);

            assertThat(mutationTypename(player, addTeam)).isEqualTo(REFUSED);
            assertThat(mutationTypename(player, removeTeam)).isEqualTo(REFUSED);
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).containsExactly(Long.valueOf(teamId));

            assertThat(mutationTypename(owner, addTeam)).isEqualTo(RosterMutations.SIDE_ADDED);
            assertThat(mutationTypename(owner, removeTeam)).isEqualTo(RosterMutations.SIDE_REMOVED);
        }

        @Test
        void aSinglesPlayer_canNeitherRemoveTheOther_norTheSideTheyLeft_andTheOwnerCan() {
            Account owner = account("integ-participant-singles-owner");
            Account opponent = account("integ-participant-singles-opponent");
            Long gameId = Long.valueOf(logTennisSingles(owner, me(), player(opponent), true));
            Long ownersSide = rosters.sideOrNull(owner.id(), gameId);
            String takeOwnerOff = rosters.takeOff(ownersSide, owner.id());
            String removeOwnersSide = RosterMutations.removeSide(ownersSide);

            assertThat(mutationTypename(opponent, takeOwnerOff)).isEqualTo(REFUSED);
            assertThat(mutationTypename(opponent, removeOwnersSide)).isEqualTo(REFUSED);
            assertThat(rosters.singlesSideHasNoPlayer(ownersSide)).isFalse();

            assertThat(mutationTypename(owner, takeOwnerOff)).isEqualTo(RosterMutations.ATHLETES_REMOVED);
            assertThat(rosters.singlesSideHasNoPlayer(ownersSide)).isTrue();
            assertThat(mutationTypename(opponent, removeOwnersSide)).isEqualTo(REFUSED);
            assertThat(rosters.sidesOf(gameId)).hasSize(2);

            assertThat(mutationTypename(owner, removeOwnersSide)).isEqualTo(RosterMutations.SIDE_REMOVED);
            assertThat(rosters.sidesOf(gameId)).hasSize(1);
        }

        @Test
        void aGuestInASinglesGame_isRemovedByTheOwner_notBySomebodyElse() {
            Account owner = account("integ-participant-guest-owner");
            Account outsider = account("integ-participant-guest-outsider");
            Long gameId = Long.valueOf(logTennisSingles(owner, me(), guest("Cy"), true));
            Long guestsSide = rosters.sidesOf(gameId).getLast();
            String takeGuestOff = RosterMutations.removeAthletes(
                    gameId, rosters.placesOn(guestsSide).getFirst());

            assertThat(mutationTypename(outsider, takeGuestOff)).isEqualTo(REFUSED);
            assertThat(rosters.sidesOf(gameId)).hasSize(2);

            assertThat(mutationTypename(owner, takeGuestOff)).isEqualTo(RosterMutations.ATHLETES_REMOVED);
            assertThat(rosters.sidesOf(gameId)).containsExactly(rosters.sideOrNull(owner.id(), gameId));
        }
    }

    @Test
    void aTeamInASinglesGame_andAPlayerWithoutATeamInATeamGame_areRefused() {
        Account owner = account("integ-participant-type-enforce");
        String singlesId = createTennisSinglesGameAndGetId(owner.tester());

        assertRefused(owner, RosterMutations.addSide(singlesId, "Team X"));
        assertRefused(owner, RosterMutations.addToSingles(basketballGame(owner), owner.id()));

        assertThat(rosters.countSides()).isZero();
    }

    @Nested
    class Places {

        private Account owner;
        private Account partner;
        private Account late;
        private String teamId;

        @BeforeEach
        void aDoublesTeamWithOnePlaceLeft() {
            owner = account("integ-places-owner");
            partner = account("integ-places-partner");
            late = account("integ-places-late");
            teamId = addTeam(owner, createGameAndGetId(owner, "tennis", "format: DOUBLES"), "Aces", owner.id());
        }

        @Test
        void joiningAFullTeam_isRefused() {
            assertJoins(partner);

            assertRefused(late, rosters.addToTeam(teamId, late.id()));

            assertThat(rosterOf(teamId)).containsExactlyInAnyOrder(owner.id(), partner.id());
        }

        @Test
        void joiningTheSameTeamAgain_works() {
            assertJoins(partner);
            assertJoins(partner);

            assertThat(rosterOf(teamId)).containsExactlyInAnyOrder(owner.id(), partner.id());
        }

        private void assertJoins(Account account) {
            assertThat(mutationTypename(account, rosters.addToTeam(teamId, account.id())))
                    .isEqualTo(RosterMutations.ATHLETE_ADDED);
        }
    }

    @Test
    void aGuestName_thatIsTooLong_isInput_andTheLongestOneIsSaved() {
        Account owner = account("integ-guest-name-owner");
        String teamId = addTeam(owner, basketballGame(owner), "Aces");
        String longest = "a".repeat(50);

        assertThat(mutationTypename(owner, rosters.addGuestToTeam(teamId, longest + "a")))
                .isEqualTo("InputError");
        assertThat(rosters.guestNames()).isEmpty();

        assertThat(mutationTypename(owner, rosters.addGuestToTeam(teamId, longest)))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        assertThat(rosters.guestNames()).containsExactly(longest);
    }

    private static String addTeam(Account owner, String gameId, String name, Object... userIds) {
        return RosterMutations.sideFrom(owner.tester(), RosterMutations.addSide(gameId, name, userIds));
    }

    private static String basketballGame(Account owner) {
        return createGameAndGetId(owner, "basketball", "format: FIVE_ON_FIVE");
    }

    private static String createGameAndGetId(Account owner, String sport, String metadata) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { sport: { %s: { %s } }, requestId: \"%s\", localStart: \"2036-04-01T18:00\", timeZone: \"UTC\", visibility: PUBLIC })"
                        .formatted(sport, metadata, UUID.randomUUID()),
                "... on CreateGameResponse { game { id } }");
        assertThat(created).containsEntry("__typename", "CreateGameResponse");
        return (String) map(created.get("game")).get("id");
    }
}
