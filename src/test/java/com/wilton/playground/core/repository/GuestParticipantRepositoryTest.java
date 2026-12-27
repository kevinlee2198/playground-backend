package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.GuestSource;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class GuestParticipantRepositoryTest extends AbstractDataJpaTest {

    private static final OffsetDateTime START_DATE = OffsetDateTime.parse("2026-04-19T10:00:00Z");
    private static final int LIMIT = 10;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private GuestParticipantRepository guestParticipantRepository;

    private long ownerId;
    private long otherOwnerId;

    @BeforeEach
    void seedOwners() {
        ownerId = insertUser(80L, "guest-owner");
        otherOwnerId = insertUser(81L, "other-guest-owner");
    }

    @Test
    void findOwnedGuests_onlyTheOwnersGuests_sortedByLowerNameThenId() {
        guestOnATeamGame(ownerId, "bob");
        guestOnASinglesGame(ownerId, "Alice");
        guestOnATeamGame(ownerId, "alice");
        guestOnATeamGame(otherOwnerId, "Al");

        assertThat(names(guestParticipantRepository.findOwnedGuests(ownerId, "", LIMIT)))
                .containsExactly("Alice", "alice", "bob");
    }

    @Test
    void findOwnedGuests_rsvpGuestExcluded() {
        long rsvpGuestId = insertRsvpGuest(ownerId, "Ann");
        attachToSingles(insertGame(), rsvpGuestId);
        guestOnATeamGame(ownerId, "Anna");

        assertThat(names(guestParticipantRepository.findOwnedGuests(ownerId, "", LIMIT)))
                .containsExactly("Anna");
    }

    @Test
    void findOwnedGuests_guestOnNoGame_excluded() {
        insertGuest(ownerId, "Sma");
        guestOnATeamGame(ownerId, "Sam");

        assertThat(names(guestParticipantRepository.findOwnedGuests(ownerId, "", LIMIT)))
                .containsExactly("Sam");
    }

    @Test
    void findOwnedGuests_searchIsAPrefix_ignoringCase() {
        guestOnATeamGame(ownerId, "Sam");
        guestOnASinglesGame(ownerId, "SALLY");
        guestOnATeamGame(ownerId, "Isa");

        assertThat(names(guestParticipantRepository.findOwnedGuests(ownerId, "sa", LIMIT)))
                .containsExactly("SALLY", "Sam");
        assertThat(names(guestParticipantRepository.findOwnedGuests(ownerId, "SA", LIMIT)))
                .containsExactly("SALLY", "Sam");
    }

    @Test
    void findOwnedGuests_searchWithPercentOrUnderscore_isLiteral() {
        guestOnATeamGame(ownerId, "50% Steve");
        guestOnATeamGame(ownerId, "500 Club");
        guestOnASinglesGame(ownerId, "5_ Kim");
        guestOnASinglesGame(ownerId, "57 Lee");

        assertThat(names(guestParticipantRepository.findOwnedGuests(ownerId, "50%", LIMIT)))
                .containsExactly("50% Steve");
        assertThat(names(guestParticipantRepository.findOwnedGuests(ownerId, "5_", LIMIT)))
                .containsExactly("5_ Kim");
    }

    @Test
    void findOwnedGuests_emptySearch_matchesAll() {
        guestOnATeamGame(ownerId, "Cat");
        guestOnASinglesGame(ownerId, "Abe");
        guestOnATeamGame(ownerId, "Bea");

        assertThat(names(guestParticipantRepository.findOwnedGuests(ownerId, "", LIMIT)))
                .containsExactly("Abe", "Bea", "Cat");
    }

    @Test
    void findOwnedGuests_countsTeamAndSinglesGames_eachGameOnce() {
        long guestId = guestOnATeamGame(ownerId, "Dana");
        attachToSingles(insertGame(), guestId);
        long sharedGameId = insertGame();
        attachToTeam(insertTeam(sharedGameId), guestId);
        attachToTeam(insertTeam(sharedGameId), guestId);

        assertThat(guestParticipantRepository.findOwnedGuests(ownerId, "", LIMIT))
                .extracting(OwnedGuestRow::getGameCount)
                .containsExactly(3L);
    }

    @Test
    void findOwnedGuests_limitHonoured_eachRowWithItsCount() {
        guestOnATeamGame(ownerId, "Amy");
        long benId = guestOnATeamGame(ownerId, "Ben");
        attachToSingles(insertGame(), benId);
        guestOnASinglesGame(ownerId, "Cal");

        assertThat(guestParticipantRepository.findOwnedGuests(ownerId, "", 2))
                .extracting(OwnedGuestRow::getDisplayName, OwnedGuestRow::getGameCount)
                .containsExactly(tuple("Amy", 1L), tuple("Ben", 2L));
    }

    @Test
    void findOwnedGuests_projectionReadsEveryField() {
        long guestId = guestOnATeamGame(ownerId, "MiXed Case");

        assertThat(guestParticipantRepository.findOwnedGuests(ownerId, "", LIMIT))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.getId()).isEqualTo(guestId);
                    assertThat(row.getDisplayName()).isEqualTo("MiXed Case");
                    assertThat(row.getAddedByUserId()).isEqualTo(ownerId);
                    assertThat(row.getSortName()).isEqualTo("mixed case");
                    assertThat(row.getGameCount()).isEqualTo(1L);
                });
    }

    @Test
    void findOwnedGuestsAfter_tiedNames_nextPageStartsAfterTheId() {
        long firstId = guestOnATeamGame(ownerId, "Sam");
        long secondId = guestOnASinglesGame(ownerId, "sam");
        long thirdId = guestOnATeamGame(ownerId, "SAM");

        assertThat(guestParticipantRepository.findOwnedGuestsAfter(ownerId, "", "sam", firstId, LIMIT))
                .extracting(OwnedGuestRow::getId)
                .containsExactly(secondId, thirdId);
    }

    @Test
    void findOwnedGuestsAfter_continuesFromTheCursor_noRepeatNoSkip() {
        List<Long> expected = List.of(
                guestOnATeamGame(ownerId, "Ada"),
                guestOnASinglesGame(ownerId, "Bo"),
                guestOnATeamGame(ownerId, "bo"),
                guestOnASinglesGame(ownerId, "Cy"),
                guestOnATeamGame(ownerId, "Di"));

        List<OwnedGuestRow> first = guestParticipantRepository.findOwnedGuests(ownerId, "", 2);
        List<OwnedGuestRow> second = nextPage(first);
        List<OwnedGuestRow> third = nextPage(second);

        List<OwnedGuestRow> seen = new ArrayList<>(first);
        seen.addAll(second);
        seen.addAll(third);
        assertThat(seen).extracting(OwnedGuestRow::getId).containsExactlyElementsOf(expected);
    }

    @Test
    void findByIdInAndAddedByUserIdAndSource_onlyOwnersOrganizerRows() {
        long ownGuestId = insertGuest(ownerId, "Kim");
        long ownRsvpGuestId = insertRsvpGuest(ownerId, "Lee");
        long otherOwnersGuestId = insertGuest(otherOwnerId, "Max");
        long missingId = otherOwnersGuestId + 1000;

        assertThat(guestParticipantRepository.findByIdInAndAddedByUserIdAndSource(
                        List.of(ownGuestId, ownRsvpGuestId, otherOwnersGuestId, missingId),
                        ownerId,
                        GuestSource.ORGANIZER))
                .extracting(GuestParticipant::getId)
                .containsExactly(ownGuestId);
    }

    private List<OwnedGuestRow> nextPage(List<OwnedGuestRow> previous) {
        OwnedGuestRow last = previous.getLast();
        return guestParticipantRepository.findOwnedGuestsAfter(ownerId, "", last.getSortName(), last.getId(), 2);
    }

    @Test
    void ownedGuests_genericPlan_walksTheOwnerNameIndex() {
        jdbc.execute("SET LOCAL enable_seqscan = off");
        jdbc.execute("SET LOCAL enable_bitmapscan = off");
        jdbc.execute("SET LOCAL plan_cache_mode = force_generic_plan");

        List<String> firstPage = genericPlan(GuestParticipantRepository.OWNED_GUESTS_FIRST_PAGE);
        List<String> nextPage = genericPlan(GuestParticipantRepository.OWNED_GUESTS_NEXT_PAGE);

        for (List<String> plan : List.of(firstPage, nextPage)) {
            assertThat(plan).anyMatch(line -> line.contains("Index Scan using guest_participant_owner_name_idx"));
            assertThat(plan).anyMatch(line -> line.contains("Index Cond") && line.contains("added_by_user_id = $1"));
            assertThat(plan)
                    .noneMatch(line ->
                            line.contains("Sort Key:") && (line.contains("lower(") || line.contains("sort_name")));
            assertThat(depthOfFirst(plan, "->  Aggregate"))
                    .as(String.join("\n", plan))
                    .isEqualTo(depthOfFirst(plan, "->  Limit"));
        }
        assertThat(nextPage)
                .anyMatch(line -> line.contains("Index Cond") && line.contains("ROW(lower(display_name), id) >"));
    }

    private static int depthOfFirst(List<String> plan, String node) {
        return plan.stream()
                .filter(line -> line.contains(node))
                .findFirst()
                .orElseThrow()
                .indexOf(node);
    }

    private List<String> genericPlan(String sql) {
        String numbered = sql;
        List<String> arguments = new ArrayList<>();
        for (String[] parameter : List.of(
                new String[] {":ownerId", "1"},
                new String[] {":search", "''"},
                new String[] {":afterName", "''"},
                new String[] {":afterId", "1"},
                new String[] {":limit", "20"})) {
            if (numbered.contains(parameter[0])) {
                arguments.add(parameter[1]);
                numbered = numbered.replace(parameter[0], "$" + arguments.size());
            }
        }
        jdbc.execute("PREPARE owned_guests_plan AS " + numbered);
        List<String> plan = jdbc.queryForList(
                "EXPLAIN (COSTS OFF) EXECUTE owned_guests_plan(" + String.join(", ", arguments) + ")", String.class);
        jdbc.execute("DEALLOCATE owned_guests_plan");
        return plan;
    }

    private static List<String> names(List<OwnedGuestRow> rows) {
        return rows.stream().map(OwnedGuestRow::getDisplayName).toList();
    }

    private long guestOnATeamGame(long addedBy, String name) {
        long guestId = insertGuest(addedBy, name);
        attachToTeam(insertTeam(insertGame()), guestId);
        return guestId;
    }

    private long guestOnASinglesGame(long addedBy, String name) {
        long guestId = insertGuest(addedBy, name);
        attachToSingles(insertGame(), guestId);
        return guestId;
    }

    private long insertGuest(long addedBy, String name) {
        return jdbc.queryForObject(
                "INSERT INTO guest_participant (display_name, added_by_user_id) VALUES (?, ?) RETURNING id",
                Long.class,
                name,
                addedBy);
    }

    private long insertRsvpGuest(long addedBy, String name) {
        return jdbc.queryForObject(
                "INSERT INTO guest_participant (display_name, added_by_user_id, source) VALUES (?, ?, 'RSVP') "
                        + "RETURNING id",
                Long.class,
                name,
                addedBy);
    }

    private long insertGame() {
        return jdbc.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date, time_zone)"
                        + " VALUES ('TENNIS', 'SCHEDULED', ?, 'UTC') RETURNING id",
                Long.class,
                START_DATE);
    }

    private long insertTeam(long gameId) {
        return jdbc.queryForObject(
                "INSERT INTO team_instance (game_id, side_number)"
                        + " VALUES (?, 1 + (SELECT count(*) FROM team_instance WHERE game_id = ?)) RETURNING id",
                Long.class,
                gameId,
                gameId);
    }

    private void attachToTeam(long teamInstanceId, long guestId) {
        jdbc.update(
                "INSERT INTO team_instance_guests (team_instance_id, guest_participant_id) VALUES (?, ?)",
                teamInstanceId,
                guestId);
    }

    private void attachToSingles(long gameId, long guestId) {
        jdbc.update(
                "INSERT INTO individual_participant (game_id, side_number, guest_participant_id)"
                        + " VALUES (?, 1 + (SELECT count(*) FROM individual_participant WHERE game_id = ?), ?)",
                gameId,
                gameId,
                guestId);
    }

    private long insertUser(long id, String username) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, locale) VALUES (?, ?, ?, 'en')",
                id,
                "guest-owner-sub-" + id,
                username);
        return id;
    }
}
