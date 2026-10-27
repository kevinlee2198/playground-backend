package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Pins the memo-invalidation contract for own-role writes whose effect no B2 GraphQL response
 * exposes (a new group/org has no games or leagues yet, and {@code OrganizationAdmin} has no
 * organization link). Each test drives the services with ONE {@link PlaygroundPrincipal} — exactly
 * what a single GraphQL request shares — and reads back through the memoised gate.
 */
class SameRequestRoleMemoIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GroupService groupService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private LeaguePermissionContext leaguePermissionContext;

    @Test
    void createGroup_sameRequest_creatorReadsNewGroup() {
        PlaygroundPrincipal p = provisionedPrincipal("memo-group-creator");

        // No explicit warm-up: createGroup's own CREATE check memoises the creator's pre-create
        // (empty) group roles on p — the stale state this pins.
        Group created = groupService.createGroup(
                new CreateGroupRequest("Memo Group", null, null, null, null, "America/New_York", null), p);

        assertThat(groupService.findReadableByIds(Set.of(created.getId()), p)).containsKey(created.getId());
    }

    @Test
    void createOrganization_sameRequest_creatorIsOrgAdmin() {
        PlaygroundPrincipal p = provisionedPrincipal("memo-org-creator");
        assertThat(leaguePermissionContext.orgAdminIds(p)).isEmpty();

        Organization created =
                organizationService.createOrganization(new CreateOrganizationRequest("Memo Org", null, null), p);

        assertThat(leaguePermissionContext.orgAdminIds(p)).contains(created.getId());
    }

    @Test
    void createLeague_sameRequest_creatorHasAdminRole() {
        HttpGraphQlTester admin = authenticatedTester("memo-league-creator");
        provisionUser(admin);
        Long orgId = Long.parseLong(new LeagueTestFixtures(admin).createOrganization("Memo League Org"));
        PlaygroundPrincipal p = principal(getCurrentUserId(admin), "memo-league-creator");
        assertThat(leaguePermissionContext.leagueRoles(p)).isEmpty();

        League created = leagueService.createLeague(
                new CreateLeagueRequest(
                        orgId,
                        "Memo League",
                        SportType.BASKETBALL,
                        null,
                        null,
                        LeagueVisibility.UNLISTED,
                        "America/New_York",
                        null,
                        new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4)),
                p);

        assertThat(leaguePermissionContext.leagueRoles(p)).containsEntry(created.getId(), LeagueRole.ADMIN);
    }

    @Test
    void removeOrganizationAdmin_self_sameRequest_noLongerOrgAdmin() {
        HttpGraphQlTester admin = authenticatedTester("memo-org-admin");
        provisionUser(admin);
        HttpGraphQlTester second = authenticatedTester("memo-org-second");
        provisionUser(second);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        Long orgId = Long.parseLong(fixtures.createOrganization("Memo Removal Org"));
        // A second admin so the sole-admin guard does not block the self-removal.
        fixtures.addOrgAdmin(orgId.toString(), getCurrentUserId(second));

        PlaygroundPrincipal p = principal(getCurrentUserId(admin), "memo-org-admin");
        assertThat(leaguePermissionContext.orgAdminIds(p)).contains(orgId);

        organizationService.removeOrganizationAdmin(orgId, p.id(), p);

        assertThat(leaguePermissionContext.orgAdminIds(p)).doesNotContain(orgId);
    }

    /** Provisions {@code sub} through GraphQL and returns a request-fresh principal for it. */
    private PlaygroundPrincipal provisionedPrincipal(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return principal(getCurrentUserId(tester), sub);
    }

    private static PlaygroundPrincipal principal(Long id, String username) {
        return new PlaygroundPrincipal(
                id,
                username,
                username + "@example.com",
                "First",
                "Last",
                username,
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }
}
