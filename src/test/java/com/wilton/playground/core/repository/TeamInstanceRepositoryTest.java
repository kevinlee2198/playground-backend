package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TeamInstanceRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private TeamInstanceRepository teamInstanceRepository;

    @Autowired
    private IndividualParticipantRepository individualParticipantRepository;

    @Autowired
    private EntityManager entityManager;

    private Long user1Id;
    private Long user2Id;
    private Long user3Id;
    private Long gameId;
    private Long teamId;

    @BeforeEach
    void setUp() {
        user1Id = insertUser(1L, "alice", "Alice", "Smith");
        user2Id = insertUser(2L, "bob", "Bob", "Jones");
        user3Id = insertUser(3L, "charlie", "Charlie", "Brown");

        gameId = insertGame();
        teamId = insertTeam(gameId, "Team A");

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class AddUserToTeamInstance {

        @Test
        void addUserToEmptyTeam_returnsOne() {
            int result = teamInstanceRepository.addUserToTeamInstance(teamId, user1Id, 5);

            assertThat(result).isEqualTo(1);
        }

        @Test
        void addUserWhenTeamAtCapacity_returnsZero() {
            teamInstanceRepository.addUserToTeamInstance(teamId, user1Id, 1);
            entityManager.flush();
            entityManager.clear();

            int result = teamInstanceRepository.addUserToTeamInstance(teamId, user2Id, 1);

            assertThat(result).isEqualTo(0);
        }

        @Test
        void addDuplicateUser_onConflictReturnsZero() {
            teamInstanceRepository.addUserToTeamInstance(teamId, user1Id, 5);
            entityManager.flush();
            entityManager.clear();

            int result = teamInstanceRepository.addUserToTeamInstance(teamId, user1Id, 5);

            assertThat(result).isEqualTo(0);
        }
    }

    @Nested
    class AddUsersToTeamInstance {

        @Test
        void addUsersWithinCapacity_addsAll() {
            Set<Long> userIds = Set.of(user1Id, user2Id, user3Id);

            int result = teamInstanceRepository.addUsersToTeamInstance(teamId, userIds, 3);

            assertThat(result).isEqualTo(3);

            Number count = (Number) entityManager
                    .createNativeQuery("SELECT COUNT(*) FROM team_instance_members WHERE team_instance_id = :teamId")
                    .setParameter("teamId", teamId)
                    .getSingleResult();
            assertThat(count.intValue()).isEqualTo(3);
        }

        @Test
        void addUsersExceedingCapacity_addsNone() {
            Set<Long> userIds = Set.of(user1Id, user2Id, user3Id);

            int result = teamInstanceRepository.addUsersToTeamInstance(teamId, userIds, 2);

            assertThat(result).isEqualTo(0);

            Number count = (Number) entityManager
                    .createNativeQuery("SELECT COUNT(*) FROM team_instance_members WHERE team_instance_id = :teamId")
                    .setParameter("teamId", teamId)
                    .getSingleResult();
            assertThat(count.intValue()).isEqualTo(0);
        }
    }

    @Nested
    class RemoveUserFromTeamInstance {

        @BeforeEach
        void addUsers() {
            insertTeamMember(teamId, user1Id);
            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void removeUserThatExists_returnsOne() {
            int result = teamInstanceRepository.removeUserFromTeamInstance(teamId, user1Id);

            assertThat(result).isEqualTo(1);
        }

        @Test
        void removeUserNotOnTeam_returnsZero() {
            int result = teamInstanceRepository.removeUserFromTeamInstance(teamId, user2Id);

            assertThat(result).isEqualTo(0);
        }
    }

    @Nested
    class RemoveUsersFromTeamInstance {

        @BeforeEach
        void addUsers() {
            insertTeamMember(teamId, user1Id);
            insertTeamMember(teamId, user2Id);
            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void removeUsersAllExist_returnsCount() {
            Set<Long> userIds = Set.of(user1Id, user2Id);

            int result = teamInstanceRepository.removeUsersFromTeamInstance(teamId, userIds);

            assertThat(result).isEqualTo(2);
        }

        @Test
        void removeUsersSomeExist_returnsPartialCount() {
            Set<Long> userIds = Set.of(user1Id, user3Id);

            int result = teamInstanceRepository.removeUsersFromTeamInstance(teamId, userIds);

            assertThat(result).isEqualTo(1);
        }
    }

    @Nested
    class FindUserIdsInGame {

        @BeforeEach
        void addUser1ToTeam() {
            insertTeamMember(teamId, user1Id);
            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void usersOnTeam_returnsMatchingIds() {
            Set<Long> queryIds = Set.of(user1Id, user2Id);

            Set<Long> result = teamInstanceRepository.findUserIdsInGame(gameId, queryIds);

            assertThat(result).containsExactly(user1Id);
        }

        @Test
        void noUsersOnTeamMatchQuery_returnsEmpty() {
            Set<Long> queryIds = Set.of(user2Id, user3Id);

            Set<Long> result = teamInstanceRepository.findUserIdsInGame(gameId, queryIds);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindUserIdsByGameId {

        @BeforeEach
        void addUsersToTeam() {
            insertTeamMember(teamId, user1Id);
            insertTeamMember(teamId, user2Id);
            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void usersOnTeam_returnsUserIds() {
            Set<Long> result = teamInstanceRepository.findUserIdsByGameId(gameId);

            assertThat(result).containsExactlyInAnyOrder(1L, 2L);
        }

        @Test
        void noUsersOnTeam_returnsEmpty() {
            entityManager
                    .createNativeQuery("DELETE FROM team_instance_members WHERE team_instance_id = :teamId")
                    .setParameter("teamId", teamId)
                    .executeUpdate();
            entityManager.flush();
            entityManager.clear();

            Set<Long> result = teamInstanceRepository.findUserIdsByGameId(gameId);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class RosterRows {

        @Test
        void findRosterRowsByIdIn_oneRowPerMember_andOneNullUserRowForAnEmptyTeam() {
            insertTeamMember(teamId, user1Id);
            insertTeamMember(teamId, user2Id);
            Long otherGameId = insertGame();
            Long emptyTeamId = insertTeam(otherGameId, "Team B");
            entityManager.flush();
            entityManager.clear();

            List<TeamRosterRow> rows =
                    teamInstanceRepository.findRosterRowsByIdIn(List.of(teamId, emptyTeamId, 999_999L));

            assertThat(rows)
                    .extracting(TeamRosterRow::getTeamInstanceId, TeamRosterRow::getGameId, TeamRosterRow::getUserId)
                    .containsExactlyInAnyOrder(
                            tuple(teamId, gameId, user1Id),
                            tuple(teamId, gameId, user2Id),
                            tuple(emptyTeamId, otherGameId, null));
        }

        @Test
        void findRosterRowsByGameId_everyTeamOfTheGame_emptyTeamsWithANullUser() {
            insertTeamMember(teamId, user1Id);
            insertTeamMember(teamId, user2Id);
            Long emptyTeamId = insertTeam(gameId, "Team B");
            Long otherGameId = insertGame();
            Long otherGameTeamId = insertTeam(otherGameId, "Team C");
            insertTeamMember(otherGameTeamId, user3Id);
            entityManager.flush();
            entityManager.clear();

            List<TeamRosterRow> rows = teamInstanceRepository.findRosterRowsByGameId(gameId);

            assertThat(rows)
                    .extracting(TeamRosterRow::getTeamInstanceId, TeamRosterRow::getGameId, TeamRosterRow::getUserId)
                    .containsExactlyInAnyOrder(
                            tuple(teamId, gameId, user1Id),
                            tuple(teamId, gameId, user2Id),
                            tuple(emptyTeamId, gameId, null));
        }
    }

    @Nested
    class GuestCounts {

        @Test
        void findGuestCountsByGameId_countsPerTeam_teamsWithoutGuestsAbsent() {
            Long twoGuestsTeamId = insertTeam(gameId, "Team B");
            Long otherGameId = insertGame();
            Long otherGameTeamId = insertTeam(otherGameId, "Team C");
            insertTeamGuest(teamId, insertGuest("Ann"));
            insertTeamGuest(twoGuestsTeamId, insertGuest("Bo"));
            insertTeamGuest(twoGuestsTeamId, insertGuest("Cy"));
            insertTeamGuest(otherGameTeamId, insertGuest("Di"));
            insertTeam(gameId, "No guests");
            entityManager.flush();
            entityManager.clear();

            List<TeamGuestCount> counts = teamInstanceRepository.findGuestCountsByGameId(gameId);

            assertThat(counts)
                    .extracting(TeamGuestCount::getTeamInstanceId, TeamGuestCount::getGuestCount)
                    .containsExactlyInAnyOrder(tuple(teamId, 1L), tuple(twoGuestsTeamId, 2L));
        }
    }

    @Nested
    class IndividualParticipantGameIds {

        @Test
        void individualParticipant_findGameIdsByIdIn_distinctGames_missingIdsIgnored() {
            Long otherGameId = insertGame();
            Long first = insertIndividualParticipant(gameId, user1Id);
            Long second = insertIndividualParticipant(gameId, user2Id);
            Long third = insertIndividualParticipant(otherGameId, user3Id);
            entityManager.flush();
            entityManager.clear();

            Set<Long> result =
                    individualParticipantRepository.findGameIdsByIdIn(Set.of(first, second, third, 999_999L));

            assertThat(result).containsExactlyInAnyOrder(gameId, otherGameId);
        }

        @Test
        void individualParticipant_findGameIdsByIdIn_emptyInput_returnsEmpty() {
            insertIndividualParticipant(gameId, user1Id);
            entityManager.flush();
            entityManager.clear();

            Set<Long> result = individualParticipantRepository.findGameIdsByIdIn(Set.of());

            assertThat(result).isEmpty();
        }
    }

    private long insertIndividualParticipant(long gameId, long userId) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO individual_participant (game_id, user_id) VALUES (:gameId, :userId)"
                                        + " RETURNING id")
                        .setParameter("gameId", gameId)
                        .setParameter("userId", userId)
                        .getSingleResult())
                .longValue();
    }

    private long insertUser(Long id, String username, String firstName, String lastName) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :keycloakSub, :username, :firstName, :lastName, 'en')")
                .setParameter("id", id)
                .setParameter("keycloakSub", "test-sub-" + id)
                .setParameter("username", username)
                .setParameter("firstName", firstName)
                .setParameter("lastName", lastName)
                .executeUpdate();
        return id;
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private long insertTeam(long gameId, String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO team_instance (game_id, name) VALUES (:gameId, :name) RETURNING id")
                        .setParameter("gameId", gameId)
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }

    private long insertGuest(String displayName) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO guest_participant (display_name, added_by_user_id)"
                                + " VALUES (:displayName, :addedBy) RETURNING id")
                        .setParameter("displayName", displayName)
                        .setParameter("addedBy", user1Id)
                        .getSingleResult())
                .longValue();
    }

    private void insertTeamGuest(long teamId, long guestId) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO team_instance_guests (team_instance_id, guest_participant_id) VALUES (:teamId, :guestId)")
                .setParameter("teamId", teamId)
                .setParameter("guestId", guestId)
                .executeUpdate();
    }

    private void insertTeamMember(long teamId, long userId) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO team_instance_members (team_instance_id, user_id) VALUES (:teamId, :userId)")
                .setParameter("teamId", teamId)
                .setParameter("userId", userId)
                .executeUpdate();
    }
}
