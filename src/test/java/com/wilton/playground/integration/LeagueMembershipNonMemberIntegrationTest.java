package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueMembershipNonMemberIntegrationTest extends AbstractIntegrationTest {

    private static final Map<String, String> NOT_FOUND = Map.of(
            "__typename", "LeagueNotFoundError", "message", "League {leagueId} not found", "leagueId", "{leagueId}");

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;
    private Long adminId;
    private Long coAdminId;
    private Long memberId;
    private Long peerId;
    private Long outsiderId;
    private String orgId;
    private String leagueId;
    private String missingLeagueId;

    @BeforeEach
    void seedUnlistedLeague() {
        admin = provisionedTester("lm-admin");
        member = provisionedTester("lm-member");
        stranger = provisionedTester("lm-stranger");
        HttpGraphQlTester coAdmin = provisionedTester("lm-co-admin");
        HttpGraphQlTester peer = provisionedTester("lm-peer");
        adminId = getCurrentUserId(admin);
        coAdminId = getCurrentUserId(coAdmin);
        memberId = getCurrentUserId(member);
        peerId = getCurrentUserId(peer);
        outsiderId = getCurrentUserId(provisionedTester("lm-outsider"));

        fixtures = new LeagueTestFixtures(admin);
        orgId = fixtures.createOrganization("Hidden Org");
        leagueId = fixtures.createLeague(orgId, "Hidden", "UNLISTED");
        fixtures.addMember(leagueId, coAdmin, coAdminId);
        fixtures.promoteToAdmin(leagueId, coAdminId);
        fixtures.addMember(leagueId, member, memberId);
        fixtures.addMember(leagueId, peer, peerId);
        missingLeagueId = String.valueOf(Long.parseLong(leagueId) + 1_000_000);
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToLeagueAdmin", "demoteFromLeagueAdmin", "removeLeagueMember", "addLeagueMember"})
    void stranger_onUnlistedLeague_getsTheMissingLeagueAnswer_whateverTheLeagueAndTarget(String mutation) {
        Map<String, String> onMember = answer(stranger, mutation, leagueId, memberId);
        Map<String, String> onAdmin = answer(stranger, mutation, leagueId, coAdminId);
        Map<String, String> onOutsider = answer(stranger, mutation, leagueId, outsiderId);
        Map<String, String> onMissingLeague = answer(stranger, mutation, missingLeagueId, memberId);

        assertThat(List.of(onMember, onAdmin, onOutsider, onMissingLeague)).containsOnly(NOT_FOUND);
    }

    @Test
    void stranger_demote_onOneAdminUnlistedLeague_getsTheMissingLeagueAnswer() {
        String soloLeagueId = fixtures.createLeague(orgId, "Solo", "UNLISTED");

        Map<String, String> onSoleAdmin = answer(stranger, "demoteFromLeagueAdmin", soloLeagueId, adminId);
        Map<String, String> onMissingLeague = answer(stranger, "demoteFromLeagueAdmin", missingLeagueId, adminId);

        assertThat(List.of(onSoleAdmin, onMissingLeague)).containsOnly(NOT_FOUND);
    }

    @Test
    void stranger_demote_onOneAdminPublicLeague_getsInsufficientLeagueRole() {
        String soloPublicLeagueId = fixtures.createLeague(orgId, "Solo Open", "PUBLIC");

        assertThat(answer(stranger, "demoteFromLeagueAdmin", soloPublicLeagueId, adminId))
                .isEqualTo(denied(getCurrentUserId(stranger), "DEMOTE"));
    }

    @Test
    void plainMember_demote_onOneAdminLeague_getsInsufficientLeagueRole() {
        String soloLeagueId = fixtures.createLeague(orgId, "Solo", "UNLISTED");
        fixtures.addMember(soloLeagueId, member, memberId);

        assertThat(answer(member, "demoteFromLeagueAdmin", soloLeagueId, adminId))
                .isEqualTo(denied(memberId, "DEMOTE"));
    }

    @Test
    void soleAdmin_demotingSelf_onOneAdminLeague_getsLastAdminError() {
        String soloLeagueId = fixtures.createLeague(null, "Solo", "UNLISTED");

        assertThat(answer(admin, "demoteFromLeagueAdmin", soloLeagueId, adminId))
                .isEqualTo(Map.of(
                        "__typename",
                        "LastAdminError",
                        "message",
                        "Cannot perform action: League {leagueId} has no other admin",
                        "leagueId",
                        "{leagueId}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToLeagueAdmin", "demoteFromLeagueAdmin", "removeLeagueMember"})
    void orgAdmin_notInTheLeague_onMember_succeeds(String mutation) {
        HttpGraphQlTester orgAdmin = provisionedTester("lm-org-admin");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        Long target = mutation.equals("demoteFromLeagueAdmin") ? coAdminId : memberId;

        assertThat(answer(orgAdmin, mutation, leagueId, target))
                .isEqualTo(Map.of("__typename", responseType(mutation)));
    }

    @Test
    void departedMember_promotingAMember_getsTheMissingLeagueAnswer() {
        HttpGraphQlTester former = provisionedTester("lm-former");
        Long formerId = getCurrentUserId(former);
        fixtures.addMember(leagueId, former, formerId);
        fixtures.removeMember(leagueId, formerId);

        assertThat(answer(former, "promoteToLeagueAdmin", leagueId, memberId)).isEqualTo(NOT_FOUND);
    }

    @Test
    void stranger_onPublicLeague_targetingMember_getsInsufficientLeagueRole() {
        String publicLeagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        fixtures.addMember(publicLeagueId, member, memberId);

        assertThat(answer(stranger, "promoteToLeagueAdmin", publicLeagueId, memberId))
                .containsEntry("__typename", "InsufficientLeagueRoleError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToLeagueAdmin", "demoteFromLeagueAdmin", "removeLeagueMember"})
    void plainMember_onRealMember_getsInsufficientLeagueRole(String mutation) {
        assertThat(answer(member, mutation, leagueId, peerId))
                .containsEntry("__typename", "InsufficientLeagueRoleError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToLeagueAdmin", "demoteFromLeagueAdmin", "removeLeagueMember"})
    void admin_onNonMember_getsLeagueNotFound(String mutation) {
        assertThat(answer(admin, mutation, leagueId, outsiderId)).containsEntry("__typename", "LeagueNotFoundError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"demoteFromLeagueAdmin", "removeLeagueMember"})
    void lastAdmin_onSelf_getsLastAdminError_afterTheOtherAdminGoes(String mutation) {
        String ownLeagueId = fixtures.createLeague(null, "On Its Own", "UNLISTED");
        assertThat(answer(admin, "addLeagueMember", ownLeagueId, coAdminId))
                .containsEntry("__typename", responseType("addLeagueMember"));
        fixtures.promoteToAdmin(ownLeagueId, coAdminId);

        assertThat(answer(admin, mutation, ownLeagueId, coAdminId)).containsEntry("__typename", responseType(mutation));

        assertThat(answer(admin, mutation, ownLeagueId, adminId)).containsEntry("__typename", "LastAdminError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToLeagueAdmin", "demoteFromLeagueAdmin", "removeLeagueMember"})
    void admin_onMember_succeeds(String mutation) {
        Long target = mutation.equals("demoteFromLeagueAdmin") ? coAdminId : memberId;
        assertThat(answer(admin, mutation, leagueId, target)).containsEntry("__typename", responseType(mutation));
    }

    private static Map<String, String> denied(Long callerId, String action) {
        return Map.of(
                "__typename",
                "InsufficientLeagueRoleError",
                "message",
                "User " + callerId + " is not permitted to " + action + " on league_membership",
                "deniedLeagueId",
                "{leagueId}");
    }

    private static String responseType(String mutation) {
        return mutation.substring(0, 1).toUpperCase() + mutation.substring(1) + "Response";
    }

    private Map<String, String> answer(HttpGraphQlTester caller, String mutation, String targetLeagueId, Long userId) {
        String target = mutation.equals("addLeagueMember") ? "recipient: { userId: %d }" : "userId: %d";
        String lastAdminFragment = mutation.equals("demoteFromLeagueAdmin") || mutation.equals("removeLeagueMember")
                ? "... on LastAdminError { leagueId }"
                : "";
        Map<String, Object> raw = caller.document(
                        """
                        mutation { %s(input: { leagueId: %s, %s }) {
                          __typename
                          ... on Error { message }
                          ... on LeagueNotFoundError { leagueId }
                          ... on InsufficientLeagueRoleError { deniedLeagueId: leagueId }
                          %s
                        } }
                        """.formatted(mutation, targetLeagueId, target.formatted(userId), lastAdminFragment))
                .execute()
                .path(mutation)
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
        Map<String, String> normalized = new HashMap<>();
        raw.forEach((key, value) -> {
            String text = String.valueOf(value);
            normalized.put(
                    key,
                    text.equals(targetLeagueId)
                            ? "{leagueId}"
                            : text.replace("League " + targetLeagueId + " ", "League {leagueId} "));
        });
        return normalized;
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
