package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.security.ShareTokens;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class GameRecordingSchemaTest extends AbstractDataJpaTest {

    private static final OffsetDateTime START_DATE = OffsetDateTime.parse("2026-04-19T10:00:00Z");
    private static final LocalDate START_DAY = LocalDate.parse("2026-04-19");
    private static final OffsetDateTime RECORDED_AT = OffsetDateTime.parse("2026-04-19T20:00:00Z");
    private static final UUID REQUEST_ID = UUID.fromString("7d0f3c2e-5b1a-4c8e-9f6d-2a4b6c8e0f12");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private GameRepository gameRepository;

    private long recorderId;

    @BeforeEach
    void seedRecorder() {
        recorderId = insertUser(70L, "recorder");
    }

    @Test
    void loggedGame_notRecorded_violates_game_logged_is_recorded() {
        Map<String, Object> row = loggedRow();
        row.remove("result_recorded_at");

        assertViolates(row, "game_logged_is_recorded");
    }

    @Test
    void recordedAt_withoutRequestId_violates_game_recording_atomic() {
        Map<String, Object> row = loggedRow();
        row.remove("record_request_id");

        assertViolates(row, "game_recording_atomic");
    }

    @Test
    void recordedBy_withoutRecordedAt_violates_game_recording_atomic() {
        Map<String, Object> row = plannedRow();
        row.put("result_recorded_by_id", recorderId);

        assertViolates(row, "game_recording_atomic");
    }

    @Test
    void recorded_withoutRecorder_accepted() {
        Map<String, Object> row = loggedRow();
        row.remove("result_recorded_by_id");

        assertThat(insertGame(row)).isEqualTo(1);
    }

    @Test
    void recorded_inProgress_violates_game_recorded_is_complete() {
        Map<String, Object> row = loggedRow();
        row.put("game_status", "IN_PROGRESS");

        assertViolates(row, "game_recorded_is_complete");
    }

    @Test
    void recorded_openStats_violates_game_recorded_self_report() {
        Map<String, Object> row = loggedRow();
        row.put("stat_entry_mode", "OPEN");

        assertViolates(row, "game_recorded_self_report");
    }

    @Test
    void startDay_onPlannedGame_violates_game_start_day_recorded() {
        Map<String, Object> row = plannedRow();
        row.put("start_day", START_DAY);

        assertViolates(row, "game_start_day_recorded");
    }

    @Test
    void startDay_15hBeforeUtcMidnight_violates_game_start_day_matches_date() {
        Map<String, Object> row = loggedRow();
        row.put("start_date", OffsetDateTime.parse("2026-04-18T09:00:00Z"));

        assertViolates(row, "game_start_day_matches_date");
    }

    @Test
    void startDay_13hAfterUtcMidnight_violates_game_start_day_matches_date() {
        Map<String, Object> row = loggedRow();
        row.put("start_date", OffsetDateTime.parse("2026-04-19T13:00:00Z"));

        assertViolates(row, "game_start_day_matches_date");
    }

    @Test
    void startDay_14hBefore_accepted() {
        Map<String, Object> row = loggedRow();
        row.put("start_date", OffsetDateTime.parse("2026-04-18T10:00:00Z"));

        assertThat(insertGame(row)).isEqualTo(1);
    }

    @Test
    void startDay_12hAfter_accepted() {
        Map<String, Object> row = loggedRow();
        row.put("start_date", OffsetDateTime.parse("2026-04-19T12:00:00Z"));

        assertThat(insertGame(row)).isEqualTo(1);
    }

    @Test
    void loggedPublic_isAccepted_loggedProtected_violatesShape() {
        Map<String, Object> publicRow = loggedRow();
        publicRow.put("visibility", "PUBLIC");
        Map<String, Object> protectedRow = loggedRow();
        protectedRow.put("visibility", "PROTECTED");
        protectedRow.put("record_request_id", UUID.randomUUID());

        assertThat(insertGame(publicRow)).isEqualTo(1);
        assertViolates(protectedRow, "game_logged_shape");
    }

    @Test
    void loggedWithoutToken_violates_game_share_token_iff_logged() {
        Map<String, Object> row = loggedRow();
        row.remove("share_token");

        assertViolates(row, "game_share_token_iff_logged");
    }

    @Test
    void plannedWithToken_violates_game_share_token_iff_logged() {
        Map<String, Object> row = plannedRow();
        row.put("share_token", ShareTokens.newToken());

        assertViolates(row, "game_share_token_iff_logged");
    }

    @Test
    void token21Chars_violates_game_share_token_format() {
        Map<String, Object> row = loggedRow();
        row.put("share_token", ShareTokens.newToken().substring(1));

        assertViolates(row, "game_share_token_format");
    }

    @Test
    void token23Chars_violates_game_share_token_format() {
        Map<String, Object> row = loggedRow();
        row.put("share_token", ShareTokens.newToken() + "A");

        assertViolates(row, "game_share_token_format");
    }

    @Test
    void tokenWithAPlus_violates_game_share_token_format() {
        Map<String, Object> row = loggedRow();
        row.put("share_token", "+" + ShareTokens.newToken().substring(1));

        assertViolates(row, "game_share_token_format");
    }

    @Test
    void duplicateToken_violates_game_share_token_uidx() {
        Map<String, Object> first = loggedRow();
        Map<String, Object> second = loggedRow();
        second.put("record_request_id", UUID.randomUUID());
        second.put("share_token", first.get("share_token"));

        insertGame(first);

        assertViolates(second, "game_share_token_uidx");
    }

    @Test
    void loggedWithGroup_violates_game_logged_shape() {
        Map<String, Object> row = loggedRow();
        row.put("group_id", seedCasualGroup());

        assertViolates(row, "game_logged_shape");
    }

    @Test
    void recordedPlannedGroupGame_violates_game_recorded_standalone() {
        Map<String, Object> row = recordedPlannedRow();
        row.put("group_id", seedCasualGroup());

        assertViolates(row, "game_recorded_standalone");
    }

    @Test
    void recordedPlannedLeagueGame_violates_game_recorded_standalone() {
        Map<String, Object> row = recordedPlannedRow();
        row.put("league_id", seedLeague());

        assertViolates(row, "game_recorded_standalone");
    }

    @Test
    void origin_other_violates_game_origin_chk() {
        Map<String, Object> row = loggedRow();
        row.put("origin", "OTHER");

        assertViolates(row, "game_origin_chk");
    }

    @Test
    void duplicateRecorderAndRequestId_violates_game_record_request_uidx() {
        insertGame(loggedRow());

        assertViolates(loggedRow(), "game_record_request_uidx");
    }

    @Test
    void sameRequestId_twoRecorders_accepted() {
        Map<String, Object> other = loggedRow();
        other.put("result_recorded_by_id", insertUser(71L, "other-recorder"));

        insertGame(loggedRow());

        assertThat(insertGame(other)).isEqualTo(1);
    }

    @Test
    void guestName_51CodePoints_violates_guest_participant_display_name_len() {
        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO guest_participant (display_name, added_by_user_id) VALUES (?, ?)",
                        "a".repeat(51),
                        recorderId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("guest_participant_display_name_len");
    }

    @Test
    void guestName_50MultiByteCodePoints_accepted() {
        assertThat(jdbc.update(
                        "INSERT INTO guest_participant (display_name, added_by_user_id) VALUES (?, ?)",
                        "é".repeat(50),
                        recorderId))
                .isEqualTo(1);
    }

    @Test
    void guestSource_other_violates_guest_participant_source_chk() {
        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO guest_participant (display_name, added_by_user_id, source) VALUES (?, ?, ?)",
                        "Dave",
                        recorderId,
                        "OTHER"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("guest_participant_source_chk");
    }

    @Test
    void ownerNameIndex_replacesTheOwnerIndex() {
        List<String> indexNames = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE tablename = 'guest_participant'", String.class);
        List<String> ownerNameDefs = jdbc.queryForList(
                "SELECT indexdef FROM pg_indexes WHERE indexname = 'guest_participant_owner_name_idx'", String.class);

        assertThat(ownerNameDefs)
                .singleElement(InstanceOfAssertFactories.STRING)
                .contains("(added_by_user_id, source, lower(display_name), id)");
        assertThat(indexNames).doesNotContain("guest_participant_added_by_idx");
    }

    @Test
    void guestParticipantForeignKey_hasALeadingIndex() {
        List<String> unindexed = jdbc.queryForList("""
                select c.conrelid::regclass || '.' || a.attname
                from pg_constraint c
                join pg_attribute a on a.attrelid = c.conrelid and a.attnum = c.conkey[1]
                where c.contype = 'f'
                  and array_length(c.conkey, 1) = 1
                  and c.conrelid = 'guest_participant'::regclass
                  and not exists (
                    select 1 from pg_index i
                    where i.indrelid = c.conrelid
                      and i.indkey[0] = c.conkey[1]
                      and (i.indpred is null
                           or pg_get_expr(i.indpred, i.indrelid) in (
                               '(' || a.attname || ' IS NOT NULL)', a.attname || ' IS NOT NULL')))
                order by 1
                """, String.class);

        assertThat(unindexed).as("foreign key columns without a leading index").isEmpty();
    }

    @Test
    void participant_userAndVacated_violates_individual_participant_identity() {
        Map<String, Object> row = participantRow();
        row.put("user_id", recorderId);
        row.put("vacated_at", RECORDED_AT);

        assertViolates(() -> insertParticipant(row), "individual_participant_identity");
    }

    @Test
    void participant_guestAndVacated_violates_individual_participant_identity() {
        Map<String, Object> row = participantRow();
        row.put("guest_participant_id", insertGuest());
        row.put("vacated_at", RECORDED_AT);

        assertViolates(() -> insertParticipant(row), "individual_participant_identity");
    }

    @Test
    void participant_noneAndNotVacated_violates_individual_participant_identity() {
        Map<String, Object> row = participantRow();

        assertViolates(() -> insertParticipant(row), "individual_participant_identity");
    }

    @Test
    void participant_vacatedOnly_accepted() {
        Map<String, Object> row = participantRow();
        row.put("vacated_at", RECORDED_AT);

        assertThat(insertParticipant(row)).isEqualTo(1);
    }

    @Test
    void participant_onATakenSide_violates_individual_participant_game_side_number_uq() {
        Map<String, Object> row = participantRow();
        row.put("vacated_at", RECORDED_AT);
        insertParticipant(row);

        assertViolates(() -> insertParticipant(row), "individual_participant_game_side_number_uq");
    }

    @Test
    void team_onATakenSide_violates_team_instance_game_side_number_uq() {
        Map<String, Object> row = participantRow();
        jdbc.update(insertSql("team_instance", row), row.values().toArray());

        assertViolates(
                () -> jdbc.update(insertSql("team_instance", row), row.values().toArray()),
                "team_instance_game_side_number_uq");
    }

    @Test
    void tag_selfTagged_violates_game_tag_not_self() {
        long gameId = insertLoggedGame();
        long taggedId = insertUser(74L, "tagged");

        assertViolates(() -> insertTag(gameId, taggedId, taggedId), "game_tag_not_self");
    }

    @Test
    void tag_taggerDeleted_setsTaggedByNull_tagStays() {
        long gameId = insertLoggedGame();
        long taggedId = insertUser(74L, "tagged");
        long taggerId = insertUser(75L, "tagger");
        insertTag(gameId, taggedId, taggerId);

        jdbc.update("DELETE FROM playground_user WHERE id = ?", taggerId);

        assertThat(jdbc.queryForList(
                        "SELECT tagged_by_id FROM game_tag WHERE game_id = ? AND user_id = ?",
                        Long.class,
                        gameId,
                        taggedId))
                .containsExactly((Long) null);
    }

    @Test
    void tag_taggedAccountDeleted_tagGone() {
        long gameId = insertLoggedGame();
        long taggedId = insertUser(74L, "tagged");
        insertTag(gameId, taggedId, recorderId);

        jdbc.update("DELETE FROM playground_user WHERE id = ?", taggedId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_tag WHERE game_id = ?", Long.class, gameId))
                .isZero();
    }

    @Test
    void tag_gameDeleted_tagGone() {
        long gameId = insertLoggedGame();
        long taggedId = insertUser(74L, "tagged");
        insertTag(gameId, taggedId, recorderId);

        jdbc.update("DELETE FROM game WHERE id = ?", gameId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_tag WHERE user_id = ?", Long.class, taggedId))
                .isZero();
    }

    @Test
    void selfRemoval_accountDeleted_rowGone() {
        long gameId = insertLoggedGame();
        long leaverId = insertUser(74L, "leaver");
        jdbc.update("INSERT INTO game_self_removal (game_id, user_id) VALUES (?, ?)", gameId, leaverId);

        jdbc.update("DELETE FROM playground_user WHERE id = ?", leaverId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_self_removal WHERE game_id = ?", Long.class, gameId))
                .isZero();
    }

    @Test
    void selfRemoval_gameDeleted_rowGone() {
        long gameId = insertLoggedGame();
        long leaverId = insertUser(74L, "leaver");
        jdbc.update("INSERT INTO game_self_removal (game_id, user_id) VALUES (?, ?)", gameId, leaverId);

        jdbc.update("DELETE FROM game WHERE id = ?", gameId);

        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM game_self_removal WHERE user_id = ?", Long.class, leaverId))
                .isZero();
    }

    @Test
    void addNotice_gameDeleted_rowGone() {
        long gameId = insertLoggedGame();
        long addedId = insertUser(75L, "added");
        jdbc.update("INSERT INTO game_add_notice (game_id, user_id) VALUES (?, ?)", gameId, addedId);

        jdbc.update("DELETE FROM game WHERE id = ?", gameId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_add_notice WHERE user_id = ?", Long.class, addedId))
                .isZero();
    }

    @Test
    void plannedGameInsertedByTheEntity_getsPlannedOrigin() {
        Game game = new Game();
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-04-19T18:00:00Z"));
        game.setTimeZone("UTC");
        Long id = gameRepository.saveAndFlush(game).getId();

        assertThat(jdbc.queryForObject("SELECT origin FROM game WHERE id = ?", String.class, id))
                .isEqualTo("PLANNED");
    }

    private Map<String, Object> plannedRow() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("sport_type", "TENNIS");
        row.put("game_status", "SCHEDULED");
        row.put("start_date", START_DATE);
        row.put("time_zone", "UTC");
        row.put("origin", "PLANNED");
        return row;
    }

    private Map<String, Object> loggedRow() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("sport_type", "TENNIS");
        row.put("game_status", "COMPLETE");
        row.put("start_date", START_DATE);
        row.put("time_zone", "UTC");
        row.put("start_day", START_DAY);
        row.put("visibility", "PRIVATE");
        row.put("stat_entry_mode", "SELF_REPORT");
        row.put("origin", "LOGGED");
        row.put("result_recorded_at", RECORDED_AT);
        row.put("result_recorded_by_id", recorderId);
        row.put("record_request_id", REQUEST_ID);
        row.put("share_token", ShareTokens.newToken());
        return row;
    }

    private Map<String, Object> recordedPlannedRow() {
        Map<String, Object> row = loggedRow();
        row.put("origin", "PLANNED");
        row.remove("share_token");
        return row;
    }

    private Map<String, Object> participantRow() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("game_id", insertLoggedGame());
        row.put("side_number", 1);
        return row;
    }

    private int insertGame(Map<String, Object> cols) {
        return jdbc.update(insertSql("game", cols), cols.values().toArray());
    }

    private long insertLoggedGame() {
        Map<String, Object> cols = loggedRow();
        return jdbc.queryForObject(
                insertSql("game", cols) + " RETURNING id",
                Long.class,
                cols.values().toArray());
    }

    private int insertParticipant(Map<String, Object> cols) {
        return jdbc.update(
                insertSql("individual_participant", cols), cols.values().toArray());
    }

    private void insertTag(long gameId, long userId, long taggedById) {
        jdbc.update(
                "INSERT INTO game_tag (game_id, user_id, tagged_by_id) VALUES (?, ?, ?)", gameId, userId, taggedById);
    }

    private long insertGuest() {
        return jdbc.queryForObject(
                "INSERT INTO guest_participant (display_name, added_by_user_id) VALUES ('Dave', ?) RETURNING id",
                Long.class,
                recorderId);
    }

    private static String insertSql(String table, Map<String, Object> cols) {
        String columns = String.join(", ", cols.keySet());
        String placeholders = String.join(", ", Collections.nCopies(cols.size(), "?"));
        return "INSERT INTO " + table + " (" + columns + ") VALUES (" + placeholders + ")";
    }

    private void assertViolates(Map<String, Object> row, String constraint) {
        assertViolates(() -> insertGame(row), constraint);
    }

    private void assertViolates(ThrowingCallable insert, String constraint) {
        assertThatThrownBy(insert)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private long insertUser(long id, String username) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, locale) VALUES (?, ?, ?, 'en')",
                id,
                "recording-sub-" + id,
                username);
        return id;
    }

    private long seedCasualGroup() {
        long creatorId = insertUser(72L, "recording-group-creator");
        return jdbc.queryForObject(
                "INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                        + "VALUES ('recording-grp', 'Group', 'America/Los_Angeles', ?, ?) RETURNING id",
                Long.class,
                insertChatRoom("recording-grp-chat"),
                creatorId);
    }

    private long seedLeague() {
        long creatorId = insertUser(73L, "recording-league-creator");
        Long orgId = jdbc.queryForObject(
                "INSERT INTO organization (slug, name, created_by_id) VALUES ('recording-org', 'Org', ?) RETURNING id",
                Long.class,
                creatorId);
        return jdbc.queryForObject(
                "INSERT INTO league (organization_id, slug, name, sport_type, timezone, chat_room_id, created_by_id) "
                        + "VALUES (?, 'recording-lg', 'League', 'TENNIS', 'America/Los_Angeles', ?, ?) RETURNING id",
                Long.class,
                orgId,
                insertChatRoom("recording-lg-chat"),
                creatorId);
    }

    private long insertChatRoom(String name) {
        return jdbc.queryForObject(
                "INSERT INTO chat_room (name, room_type, last_message_date) VALUES (?, 'GROUP', now()) RETURNING id",
                Long.class,
                name);
    }
}
