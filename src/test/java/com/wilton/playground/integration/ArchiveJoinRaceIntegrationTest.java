package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.LEAGUE_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.ORGANIZATION_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.ORGANIZATION_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.service.InvitationService;
import com.wilton.playground.league.shared.service.InviteLinkService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class ArchiveJoinRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private InvitationService invitationService;

    @Autowired
    private InviteLinkService inviteLinkService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Caller admin;
    private Caller joiner;
    private Caller second;
    private LeagueTestFixtures leagues;

    enum Late {
        ACCEPT,
        JOIN_BY_LINK,
        INVITE,
        SHARE
    }

    @BeforeEach
    void setUp() {
        admin = provisioned("ajr-admin");
        joiner = provisioned("ajr-joiner");
        second = provisioned("ajr-second");
        leagues = new LeagueTestFixtures(admin.tester());
    }

    @ParameterizedTest
    @EnumSource
    void whatArrivesWhileALeagueIsBeingClosed_waits_andIsRefused(Late late) throws Exception {
        String league = leagues.createLeague(null, "Closing", "UNLISTED");
        Long leagueId = Long.valueOf(league);
        String call =
                switch (late) {
                    case ACCEPT ->
                        MemberTestFixtures.accept(
                                MemberTestFixtures.invite(admin.tester(), "leagueId", league, joiner.id()));
                    case JOIN_BY_LINK -> MemberTestFixtures.joinByLink(leagues.shareInviteLink("leagueId", league));
                    case INVITE ->
                        "inviteMembers(in: { leagueId: \"%s\" }, userIds: [\"%d\"])".formatted(league, joiner.id());
                    case SHARE -> "shareInviteLink(in: { leagueId: \"%s\" })".formatted(league);
                };
        Caller caller = late == Late.ACCEPT || late == Late.JOIN_BY_LINK ? joiner : admin;

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + league,
                () -> leagueService.archiveLeague(leagueId, principal(admin)),
                LEAGUE_UPDATE,
                () -> typename(caller, call));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(membershipRows.all(leagueId, joiner.id())).isZero();
        assertNothingIsOpen(leagueId);
    }

    @ParameterizedTest
    @EnumSource
    void whatCameBeforeALeagueIsClosed_counts_andNothingStaysOpen(Late early) throws Exception {
        String league = leagues.createLeague(null, "Closing", "UNLISTED");
        Long leagueId = Long.valueOf(league);
        Long invitationId = Long.valueOf(MemberTestFixtures.invite(admin.tester(), "leagueId", league, joiner.id()));
        String token = early == Late.SHARE ? null : leagues.shareInviteLink("leagueId", league);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                early + " " + league,
                () -> {
                    switch (early) {
                        case ACCEPT -> invitationService.accept(invitationId, principal(joiner));
                        case JOIN_BY_LINK -> inviteLinkService.join(token, false, principal(joiner));
                        case INVITE ->
                            invitationService.invite(
                                    CommunityKind.LEAGUE, leagueId, List.of(second.id()), principal(admin));
                        case SHARE -> inviteLinkService.share(CommunityKind.LEAGUE, leagueId, principal(admin));
                    }
                },
                LEAGUE_UPDATE,
                () -> typename(admin, "archiveLeague(leagueId: \"%s\")".formatted(league)));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(isArchived(leagueId)).isTrue();
        assertThat(membershipRows.active(leagueId, joiner.id()))
                .isEqualTo(early == Late.ACCEPT || early == Late.JOIN_BY_LINK ? 1 : 0);
        assertNothingIsOpen(leagueId);
    }

    @Test
    void archiveInFlight_acceptInAnOrganization_waits_andIsRefused() throws Exception {
        String organization = leagues.createOrganization("Admin Race Org");
        Long orgId = Long.valueOf(organization);
        String invitation = MemberTestFixtures.invite(admin.tester(), "organizationId", organization, joiner.id());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveOrganization " + orgId,
                () -> organizationService.archiveOrganization(orgId, principal(admin)),
                ORGANIZATION_UPDATE,
                () -> typename(joiner, MemberTestFixtures.accept(invitation)));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(membershipRows.all(orgId, joiner.id())).isZero();
        assertNothingIsOpen(orgId);
    }

    @Test
    void archiveInFlight_createLeague_waitsThenGetsOrganizationArchived() throws Exception {
        Long orgId = Long.parseLong(leagues.createOrganization("Create Race Org"));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveOrganization " + orgId,
                () -> organizationService.archiveOrganization(orgId, principal(admin)),
                ORGANIZATION_SHARE_LOCK,
                () -> typename(admin, """
                        createLeague(input: {
                          requestId: "%s", organizationId: "%d", name: "Late League",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } },
                          visibility: UNLISTED, timezone: "America/New_York", firstSeasonName: "Season 1"
                        })""".formatted(UUID.randomUUID(), orgId)));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from league where organization_id = ?", Integer.class, orgId))
                .isZero();
    }

    @Test
    void createLeagueInFlight_archiveWaits_leagueIsCreated() throws Exception {
        Long orgId = Long.parseLong(leagues.createOrganization("League First Org"));
        CreateLeagueRequest request = new CreateLeagueRequest(
                UUID.randomUUID(),
                orgId,
                "First League",
                null,
                null,
                LeagueVisibility.UNLISTED,
                "America/New_York",
                new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4),
                "Season 1");

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "createLeague " + orgId,
                () -> leagueService.createLeague(request, principal(admin)),
                ORGANIZATION_UPDATE,
                () -> typename(admin, "archiveOrganization(organizationId: \"%d\")".formatted(orgId)));

        assertThat(answer).isEqualTo("ArchiveOrganizationResponse");
        assertThat(jdbcTemplate.queryForList("select id from league where organization_id = ?", Long.class, orgId))
                .singleElement()
                .satisfies(leagueId -> assertThat(isArchived(leagueId)).isFalse());
        assertThat(isArchived(orgId)).isTrue();
    }

    private void assertNothingIsOpen(Long communityId) {
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from invitation where community_id = ? and status = 'SENT'",
                        Integer.class,
                        communityId))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from invite_link where community_id = ? and revoked_at is null",
                        Integer.class,
                        communityId))
                .isZero();
    }

    private boolean isArchived(Long communityId) {
        return jdbcTemplate.queryForObject(
                "select archived_at is not null from community where id = ?", Boolean.class, communityId);
    }

    private Caller provisioned(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }
}
