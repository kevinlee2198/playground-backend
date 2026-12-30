package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.MembershipService;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class SameRequestRoleMemoIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GroupService groupService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private LeaguePermissionContext leaguePermissionContext;

    @Test
    void createGroup_sameRequest_creatorReadsNewGroup() {
        PlaygroundPrincipal p = provisionedPrincipal("memo-group-creator");

        Group created = groupService.createGroup(
                new CreateGroupRequest(UUID.randomUUID(), "Memo Group", null, null, null, "America/New_York"), p);

        assertThat(groupService.findReadableByIds(Set.of(created.getId()), p)).containsKey(created.getId());
    }

    @Test
    void createOrganization_sameRequest_creatorIsOrgAdmin() {
        PlaygroundPrincipal p = provisionedPrincipal("memo-org-creator");
        assertThat(leaguePermissionContext.roles(p).organizationIds()).isEmpty();

        Organization created = organizationService.createOrganization(
                new CreateOrganizationRequest(UUID.randomUUID(), "Memo Org", null), p);

        assertThat(leaguePermissionContext.roles(p).organizationIds()).contains(created.getId());
    }

    @Test
    void createLeague_sameRequest_creatorHasAdminRole() {
        HttpGraphQlTester admin = authenticatedTester("memo-league-creator");
        provisionUser(admin);
        Long orgId = Long.parseLong(new LeagueTestFixtures(admin).createOrganization("Memo League Org"));
        PlaygroundPrincipal p = principal(getCurrentUserId(admin), "memo-league-creator");
        assertThat(leaguePermissionContext.roles(p).leagueRoles()).isEmpty();

        League created = leagueService.createLeague(
                new CreateLeagueRequest(
                        UUID.randomUUID(),
                        orgId,
                        "Memo League",
                        null,
                        null,
                        LeagueVisibility.UNLISTED,
                        "America/New_York",
                        new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4),
                        "Season 1"),
                p);

        assertThat(leaguePermissionContext.roles(p).leagueRoles()).containsEntry(created.getId(), MembershipRole.ADMIN);
    }

    @Test
    void removingOneselfFromTheOrganization_sameRequest_noLongerOrgAdmin() {
        HttpGraphQlTester admin = authenticatedTester("memo-org-admin");
        provisionUser(admin);
        HttpGraphQlTester second = authenticatedTester("memo-org-second");
        provisionUser(second);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        Long orgId = Long.parseLong(fixtures.createOrganization("Memo Removal Org"));
        fixtures.addOrgAdmin(orgId.toString(), second, getCurrentUserId(second));

        PlaygroundPrincipal p = principal(getCurrentUserId(admin), "memo-org-admin");
        assertThat(leaguePermissionContext.roles(p).organizationIds()).contains(orgId);

        membershipService.remove(Long.valueOf(fixtures.orgAdminId(orgId.toString(), p.id())), p);

        assertThat(leaguePermissionContext.roles(p).organizationIds()).doesNotContain(orgId);
    }

    @Test
    void leaveUnlistedLeague_sameRequest_noLongerReadsIt() {
        HttpGraphQlTester admin = authenticatedTester("memo-leave-league-admin");
        provisionUser(admin);
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        String leagueId = leagues.createLeague(null, "Memo Left League", "UNLISTED");
        HttpGraphQlTester member = authenticatedTester("memo-league-leaver");
        provisionUser(member);
        PlaygroundPrincipal p = principal(getCurrentUserId(member), "memo-league-leaver");
        leagues.addMember(leagueId, member, p.id());
        Long id = Long.valueOf(leagueId);
        assertThat(leagueService.findReadableByIds(Set.of(id), p))
                .extracting(League::getId)
                .containsExactly(id);

        membershipService.leave(CommunityKind.LEAGUE, id, p);

        assertThat(leagueService.findReadableByIds(Set.of(id), p)).isEmpty();
    }

    @Test
    void leaveGroup_sameRequest_noLongerReadsIt() {
        HttpGraphQlTester admin = authenticatedTester("memo-leave-group-admin");
        provisionUser(admin);
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupId = groups.createGroup("Memo Left Group");
        HttpGraphQlTester member = authenticatedTester("memo-group-leaver");
        provisionUser(member);
        PlaygroundPrincipal p = principal(getCurrentUserId(member), "memo-group-leaver");
        groups.addMember(groupId, member, p.id());
        Long id = Long.valueOf(groupId);
        assertThat(groupService.findReadableByIds(Set.of(id), p)).containsKey(id);

        membershipService.leave(CommunityKind.GROUP, id, p);

        assertThat(groupService.findReadableByIds(Set.of(id), p)).isEmpty();
    }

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
