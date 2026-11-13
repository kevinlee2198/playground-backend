package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pins D4 through the real services: an archive and an update racing on the same League, Group or
 * Organization never revert either write. Each test is single-threaded: the outer transaction primes its
 * persistence context with {@code findById} (ACTIVE at v0), an inner {@code REQUIRES_NEW} transaction commits
 * the competing write, then the outer runs the real service on the primed, now-stale instance. The outer
 * holds no pending write while the inner runs, so nothing blocks; its commit-time flush matches 0 rows on
 * {@code @Version} and fails, leaving exactly the competing write (version v0 + 1) in the database.
 */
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
    private GameSeriesRepository gameSeriesRepository;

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

    // ============================================================================
    // An update that loaded before the archive committed fails; the archive stands
    // ============================================================================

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
                // The conflict surfaces at commit because the services do not flush. If a service starts
                // flushing inside its own stale-write catch, these tests should assert StaleWriteException.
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

    // ============================================================================
    // An archive that loaded before the update committed fails; the update stands
    // ============================================================================

    @Test
    void staleArchive_afterUpdateCommits_league_failsAndUpdateStands() {
        Long leagueId = Long.parseLong(leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED"));
        long v0 = version("league", leagueId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    League primed = leagueRepository.findById(leagueId).orElseThrow();
                    innerTx.executeWithoutResult(inner -> leagueService.updateLeague(
                            new UpdateLeagueRequest(leagueId, "Renamed", null, null, null, null), adminPrincipal()));
                    League archived = leagueService.archiveLeague(leagueId, adminPrincipal());
                    assertThat(archived).isSameAs(primed);
                    assertThat(archived.getStatus()).isEqualTo(LeagueStatus.ARCHIVED);
                }))
                .isInstanceOfSatisfying(
                        ObjectOptimisticLockingFailureException.class,
                        e -> assertThat(e.getPersistentClassName()).isEqualTo(League.class.getName()));

        assertThat(row("league", leagueId))
                .containsEntry("status", "ACTIVE")
                .containsEntry("name", "Renamed")
                .containsEntry("version", v0 + 1);
    }

    /** The archive's series cascade rolls back with it: the group's ACTIVE series stays ACTIVE. */
    @Test
    void staleArchive_afterUpdateCommits_group_failsAndUpdateStands() {
        String groupIdText = new GroupTestFixtures(admin).createGroup("Pickup");
        Long groupId = Long.parseLong(groupIdText);
        Long seriesId = Long.parseLong(createGameSeries(groupIdText));
        long v0 = version("casual_group", groupId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    Group primed = groupRepository.findById(groupId).orElseThrow();
                    innerTx.executeWithoutResult(inner -> groupService.updateGroup(
                            new UpdateGroupRequest(groupId, "Renamed", null, null, null), adminPrincipal()));
                    Group archived = groupService.archiveGroup(groupId, adminPrincipal());
                    assertThat(archived).isSameAs(primed);
                    assertThat(archived.getStatus()).isEqualTo(GroupStatus.ARCHIVED);
                    assertThat(gameSeriesRepository
                                    .findById(seriesId)
                                    .orElseThrow()
                                    .getStatus())
                            .isEqualTo(GameSeriesStatus.ENDED);
                }))
                .isInstanceOfSatisfying(
                        ObjectOptimisticLockingFailureException.class,
                        e -> assertThat(e.getPersistentClassName()).isEqualTo(Group.class.getName()));

        assertThat(row("casual_group", groupId))
                .containsEntry("status", "ACTIVE")
                .containsEntry("name", "Renamed")
                .containsEntry("version", v0 + 1);
        assertThat(row("game_series", seriesId)).containsEntry("status", "ACTIVE");
    }

    @Test
    void staleArchive_afterUpdateCommits_organization_failsAndUpdateStands() {
        Long orgId = Long.parseLong(leagues.createOrganization("Metro"));
        long v0 = version("organization", orgId);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
                    Organization primed = organizationRepository.findById(orgId).orElseThrow();
                    innerTx.executeWithoutResult(inner -> organizationService.updateOrganization(
                            new UpdateOrganizationRequest(orgId, "Renamed", null, null), adminPrincipal()));
                    Organization archived = organizationService.archiveOrganization(orgId, adminPrincipal());
                    assertThat(archived).isSameAs(primed);
                    assertThat(archived.getArchivedAt()).isNotNull();
                }))
                .isInstanceOfSatisfying(
                        ObjectOptimisticLockingFailureException.class,
                        e -> assertThat(e.getPersistentClassName()).isEqualTo(Organization.class.getName()));

        Map<String, Object> row = row("organization", orgId);
        assertThat(row.get("archived_at")).isNull();
        assertThat(row).containsEntry("name", "Renamed").containsEntry("version", v0 + 1);
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    /** One ACTIVE weekly BASKETBALL series in the group, starting tomorrow. */
    private String createGameSeries(String groupId) {
        return admin.document("""
                        mutation { createGameSeries(input: {
                          groupId: %s, name: "Weekly Run", recurrence: {}, dtstart: "%s",
                          durationMinutes: 90, sportType: BASKETBALL,
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) { ... on CreateGameSeriesResponse { series { id } } } }
                        """.formatted(
                                groupId, Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    private long version(String table, Long id) {
        return (Long) row(table, id).get("version");
    }

    /** The persisted row, read past JPA; {@code table} is always a literal in this class. */
    private Map<String, Object> row(String table, Long id) {
        return jdbcTemplate.queryForMap("select * from " + table + " where id = ?", id);
    }

    /** A fresh principal per service call, so no per-request role memo is shared between transactions. */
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
