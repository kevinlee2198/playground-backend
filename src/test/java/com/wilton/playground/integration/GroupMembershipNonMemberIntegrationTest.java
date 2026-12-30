package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class GroupMembershipNonMemberIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private GroupTestFixtures fixtures;
    private Long outsiderId;
    private String groupId;
    private String missingGroupId;

    @BeforeEach
    void seedGroup() {
        admin = provisionedTester("gm-admin");
        member = provisionedTester("gm-member");
        stranger = provisionedTester("gm-stranger");
        outsiderId = getCurrentUserId(provisionedTester("gm-outsider"));

        fixtures = new GroupTestFixtures(admin);
        groupId = fixtures.createGroup("Members Only");
        fixtures.addMember(groupId, member, getCurrentUserId(member));
        missingGroupId = String.valueOf(Long.parseLong(groupId) + 1_000_000);
    }

    @ParameterizedTest
    @ValueSource(strings = {"updateGroup", "archiveGroup"})
    void whoeverMayNotWriteTheGroup_isRefused_theSameWay_activeArchivedOrMissing(String mutation) {
        List<HttpGraphQlTester> callers = List.of(stranger, departedMember(), member);

        List<String> answers = new ArrayList<>();
        callers.forEach(caller -> answers.add(writeAnswer(caller, mutation, groupId)));
        archiveAsAdmin();
        callers.forEach(caller -> answers.add(writeAnswer(caller, mutation, groupId)));
        callers.forEach(caller -> answers.add(writeAnswer(caller, mutation, missingGroupId)));

        assertThat(answers).hasSize(9).containsOnly("RefusedError");
    }

    @Test
    void whoeverMayNotWriteTheGroup_updatingNothing_isRefusedToo() {
        String nothing = "input: { groupId: %s }";

        assertThat(List.of(
                        answerTo(stranger, "updateGroup", nothing.formatted(groupId)),
                        answerTo(departedMember(), "updateGroup", nothing.formatted(groupId)),
                        answerTo(stranger, "updateGroup", nothing.formatted(missingGroupId))))
                .containsOnly("RefusedError");
    }

    @Test
    void admin_updateGroup_persistsTheChange() {
        assertThat(answerTo(
                        admin,
                        "updateGroup",
                        "input: { groupId: %s, name: \"Renamed\", description: \"Changed\" }".formatted(groupId)))
                .isEqualTo("UpdateGroupResponse");

        assertThat(groupRow()).containsEntry("name", "Renamed").containsEntry("description", "Changed");
    }

    @Test
    void stranger_writes_leaveTheGroupAndItsArchiveCascadeUntouched() {
        Long invitationId = sendGroupInvitation(outsiderId);
        Long linkId = createGroupInviteLink();
        Long seriesId = Long.parseLong(fixtures.createGameSeries(groupId));
        Long gameId = createScheduledGame(seriesId);
        List<Map<String, Object>> before = groupAndCascadeState(invitationId, linkId, seriesId, gameId);

        writeAnswer(stranger, "updateGroup", groupId);
        writeAnswer(stranger, "archiveGroup", groupId);

        assertThat(before.get(0)).containsEntry("name", "Members Only").containsEntry("archived_at", null);
        assertThat(before.get(1)).containsEntry("status", "SENT");
        assertThat(before.get(2)).containsEntry("revoked_at", null);
        assertThat(before.get(3)).containsEntry("status", "ACTIVE");
        assertThat(before.get(4)).containsEntry("game_status", "SCHEDULED");
        assertThat(groupAndCascadeState(invitationId, linkId, seriesId, gameId)).isEqualTo(before);
    }

    private void archiveAsAdmin() {
        assertThat(answerTo(admin, "archiveGroup", "groupId: " + groupId)).isEqualTo("ArchiveGroupResponse");
    }

    private String writeAnswer(HttpGraphQlTester caller, String mutation, String targetGroupId) {
        String arguments = mutation.equals("updateGroup")
                ? "input: { groupId: %s, name: \"Renamed\", description: \"Changed\", timezone: \"Not/AZone\" }"
                : "groupId: %s";
        return answerTo(caller, mutation, arguments.formatted(targetGroupId));
    }

    private HttpGraphQlTester departedMember() {
        HttpGraphQlTester former = provisionedTester("gm-former");
        Long formerId = getCurrentUserId(former);
        fixtures.addMember(groupId, former, formerId);
        fixtures.removeMember(groupId, formerId);
        return former;
    }

    private static String answerTo(HttpGraphQlTester caller, String mutation, String arguments) {
        return caller.document("mutation { %s(%s) { __typename } }".formatted(mutation, arguments))
                .execute()
                .path(mutation + ".__typename")
                .entity(String.class)
                .get();
    }

    private Long sendGroupInvitation(Long inviteeId) {
        return Long.parseLong(admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { groupId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(groupId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get());
    }

    private Long createGroupInviteLink() {
        return Long.parseLong(admin.document("""
                        mutation { createInviteLink(input: { owner: { groupId: %s } }) {
                          ... on CreateInviteLinkResponse { inviteLink { id } }
                        } }
                        """.formatted(groupId))
                .execute()
                .path("createInviteLink.inviteLink.id")
                .entity(String.class)
                .get());
    }

    private Long createScheduledGame(Long seriesId) {
        LocalDate occurrence = jdbcTemplate.queryForObject(
                "select dtstart::date from game_series where id = ?", LocalDate.class, seriesId);
        return Long.parseLong(admin.document("""
                        mutation { createGameFromSeriesOccurrence(input: { seriesId: %d, occurrenceDate: "%s" }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(seriesId, occurrence))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get());
    }

    private List<Map<String, Object>> groupAndCascadeState(Long invitationId, Long linkId, Long seriesId, Long gameId) {
        return List.of(
                groupRow(),
                jdbcTemplate.queryForMap("select status from invitation where id = ?", invitationId),
                jdbcTemplate.queryForMap("select revoked_at, revoked_by_id from invite_link where id = ?", linkId),
                jdbcTemplate.queryForMap("select status from game_series where id = ?", seriesId),
                jdbcTemplate.queryForMap("select game_status from game where id = ?", gameId));
    }

    private Map<String, Object> groupRow() {
        return jdbcTemplate.queryForMap(
                "select name, description, archived_at, last_modified_date from community where id = ?",
                Long.parseLong(groupId));
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
