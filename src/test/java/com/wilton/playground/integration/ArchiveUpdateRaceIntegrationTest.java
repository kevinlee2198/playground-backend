package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

class ArchiveUpdateRaceIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN_SUB = "race-admin";

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private LeagueRepository leagueRepository;

    @Autowired
    private GroupRepository groupRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private Long adminId;
    private LeagueTestFixtures leagues;
    private TransactionTemplate outerTx;
    private TransactionTemplate innerTx;

    @BeforeEach
    void setUp() {
        admin = authenticatedTester(ADMIN_SUB);
        provisionUser(admin);
        adminId = getCurrentUserId(admin);
        leagues = new LeagueTestFixtures(admin);
        outerTx = new TransactionTemplate(transactionManager);
        innerTx = new TransactionTemplate(transactionManager);
        innerTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Test
    void staleUpdate_afterArchiveCommits_league_failsAndArchiveStands() {
        Long leagueId = Long.parseLong(leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED"));
        long v0 = version("league", leagueId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    League primed = leagueRepository.findById(leagueId).orElseThrow();
                    innerTx.executeWithoutResult(inner -> leagueService.archiveLeague(leagueId, adminPrincipal()));
                    League updated = leagueService.updateLeague(
                            new UpdateLeagueRequest(leagueId, "Late rename", null, null, null, null), adminPrincipal());
                    assertThat(updated).isSameAs(primed);
                    assertThat(updated.getStatus()).isEqualTo(LeagueStatus.ACTIVE);
                }))
                .isInstanceOfSatisfying(
                        ObjectOptimisticLockingFailureException.class,
                        e -> assertThat(e.getPersistentClassName()).isEqualTo(League.class.getName()));

        assertThat(row("league", leagueId))
                .containsEntry("status", "ARCHIVED")
                .containsEntry("name", "Hoops")
                .containsEntry("version", v0 + 1);
    }

    @Test
    void staleUpdate_afterArchiveCommits_group_failsAndArchiveStands() {
        Long groupId = Long.parseLong(new GroupTestFixtures(admin).createGroup("Pickup"));
        long v0 = version("casual_group", groupId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    Group primed = groupRepository.findById(groupId).orElseThrow();
                    innerTx.executeWithoutResult(inner -> groupService.archiveGroup(groupId, adminPrincipal()));
                    Group updated = groupService.updateGroup(
                            new UpdateGroupRequest(groupId, "Late rename", null, null, null), adminPrincipal());
                    assertThat(updated).isSameAs(primed);
                    assertThat(updated.getStatus()).isEqualTo(GroupStatus.ACTIVE);
                }))
                .isInstanceOfSatisfying(
                        ObjectOptimisticLockingFailureException.class,
                        e -> assertThat(e.getPersistentClassName()).isEqualTo(Group.class.getName()));

        assertThat(row("casual_group", groupId))
                .containsEntry("status", "ARCHIVED")
                .containsEntry("name", "Pickup")
                .containsEntry("version", v0 + 1);
    }

    @Test
    void staleUpdate_afterArchiveCommits_organization_failsAndArchiveStands() {
        Long orgId = Long.parseLong(leagues.createOrganization("Metro"));
        long v0 = version("organization", orgId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    Organization primed = organizationRepository.findById(orgId).orElseThrow();
                    innerTx.executeWithoutResult(
                            inner -> organizationService.archiveOrganization(orgId, adminPrincipal()));
                    Organization updated = organizationService.updateOrganization(
                            new UpdateOrganizationRequest(orgId, "Late rename", null, null), adminPrincipal());
                    assertThat(updated).isSameAs(primed);
                    assertThat(updated.getArchivedAt()).isNull();
                }))
                .isInstanceOfSatisfying(
                        ObjectOptimisticLockingFailureException.class,
                        e -> assertThat(e.getPersistentClassName()).isEqualTo(Organization.class.getName()));

        Map<String, Object> row = row("organization", orgId);
        assertThat(row.get("archived_at")).isNotNull();
        assertThat(row).containsEntry("name", "Metro").containsEntry("version", v0 + 1);
    }

    // The archive's saveAndFlush runs the versioned UPDATE inside the call. archive* has no stale-write catch,
    // so ObjectOptimisticLockingFailureException leaves the service unchanged; the service's transactional proxy
    // marks the shared outer transaction rollback-only, and the outer's commit then rolls back.

    @Test
    void staleArchive_afterUpdateCommits_league_failsAndUpdateStands() {
        Long leagueId = Long.parseLong(leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED"));
        long v0 = version("league", leagueId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    leagueRepository.findById(leagueId).orElseThrow();
                    innerTx.executeWithoutResult(inner -> leagueService.updateLeague(
                            new UpdateLeagueRequest(leagueId, "Renamed", null, null, null, null), adminPrincipal()));
                    assertThatThrownBy(() -> leagueService.archiveLeague(leagueId, adminPrincipal()))
                            .isInstanceOfSatisfying(
                                    ObjectOptimisticLockingFailureException.class,
                                    e -> assertThat(e.getPersistentClassName()).isEqualTo(League.class.getName()));
                }))
                .isInstanceOf(UnexpectedRollbackException.class);

        assertThat(row("league", leagueId))
                .containsEntry("status", "ACTIVE")
                .containsEntry("name", "Renamed")
                .containsEntry("version", v0 + 1);
    }

    @Test
    void staleArchive_afterUpdateCommits_group_failsAndUpdateStands() {
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupIdText = groups.createGroup("Pickup");
        Long groupId = Long.parseLong(groupIdText);
        Long seriesId = Long.parseLong(groups.createGameSeries(groupIdText));
        Long invitationId = sendInvitation(groupIdText, provisionedUserId("race-invitee"));
        Long linkId = createInviteLink(groupIdText);
        long v0 = version("casual_group", groupId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    groupRepository.findById(groupId).orElseThrow();
                    innerTx.executeWithoutResult(inner -> groupService.updateGroup(
                            new UpdateGroupRequest(groupId, "Renamed", null, null, null), adminPrincipal()));
                    assertThatThrownBy(() -> groupService.archiveGroup(groupId, adminPrincipal()))
                            .isInstanceOfSatisfying(
                                    ObjectOptimisticLockingFailureException.class,
                                    e -> assertThat(e.getPersistentClassName()).isEqualTo(Group.class.getName()));
                }))
                .isInstanceOf(UnexpectedRollbackException.class);

        assertThat(row("casual_group", groupId))
                .containsEntry("status", "ACTIVE")
                .containsEntry("name", "Renamed")
                .containsEntry("version", v0 + 1);
        assertThat(row("game_series", seriesId)).containsEntry("status", "ACTIVE");
        assertThat(row("invitation", invitationId)).containsEntry("status", "SENT");
        assertThat(row("invite_link", linkId)).containsEntry("revoked_at", null);
    }

    @Test
    void staleArchive_afterUpdateCommits_organization_failsAndUpdateStands() {
        Long orgId = Long.parseLong(leagues.createOrganization("Metro"));
        long v0 = version("organization", orgId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    organizationRepository.findById(orgId).orElseThrow();
                    innerTx.executeWithoutResult(inner -> organizationService.updateOrganization(
                            new UpdateOrganizationRequest(orgId, "Renamed", null, null), adminPrincipal()));
                    assertThatThrownBy(() -> organizationService.archiveOrganization(orgId, adminPrincipal()))
                            .isInstanceOfSatisfying(
                                    ObjectOptimisticLockingFailureException.class,
                                    e -> assertThat(e.getPersistentClassName())
                                            .isEqualTo(Organization.class.getName()));
                }))
                .isInstanceOf(UnexpectedRollbackException.class);

        Map<String, Object> row = row("organization", orgId);
        assertThat(row.get("archived_at")).isNull();
        assertThat(row).containsEntry("name", "Renamed").containsEntry("version", v0 + 1);
    }

    private Long provisionedUserId(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return getCurrentUserId(tester);
    }

    private Long sendInvitation(String groupId, Long inviteeId) {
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

    private Long createInviteLink(String groupId) {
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

    private long version(String table, Long id) {
        return (Long) row(table, id).get("version");
    }

    private Map<String, Object> row(String table, Long id) {
        return jdbcTemplate.queryForMap("select * from " + table + " where id = ?", id);
    }

    private PlaygroundPrincipal adminPrincipal() {
        return new PlaygroundPrincipal(
                adminId,
                ADMIN_SUB,
                ADMIN_SUB + "@example.com",
                "First",
                "Last",
                ADMIN_SUB,
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }
}
