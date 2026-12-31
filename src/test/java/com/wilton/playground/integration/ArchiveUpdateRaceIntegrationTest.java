package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.RefusedException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class ArchiveUpdateRaceIntegrationTest extends AbstractFollowIntegrationTest {

    enum Kind {
        LEAGUE(
                "community",
                "updateLeague(input: { leagueId: %s, name: \"Renamed\" })",
                "updateLeague(input: { leagueId: %s, description: \"Every Monday\" })",
                "description = 'Every Monday'",
                "archiveLeague(leagueId: %s)",
                "archived_at is not null"),
        GROUP(
                "community",
                "updateGroup(input: { groupId: %s, name: \"Renamed\" })",
                "updateGroup(input: { groupId: %s, description: \"Every Monday\" })",
                "description = 'Every Monday'",
                "archiveGroup(groupId: %s)",
                "archived_at is not null"),
        ORGANIZATION(
                "community",
                "updateOrganization(input: { organizationId: %s, name: \"Renamed\" })",
                "updateOrganization(input: { organizationId: %s, description: \"Every Monday\" })",
                "description = 'Every Monday'",
                "archiveOrganization(organizationId: %s)",
                "archived_at is not null"),
        SEASON(
                "season",
                "updateSeason(input: { seasonId: %s, name: \"Renamed\" })",
                "updateSeason(input: { seasonId: %s, startDate: \"2031-03-01\" })",
                "start_date = '2031-03-01'",
                "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })",
                "status = 'COMPLETED'");

        private final String table;
        private final String rename;
        private final String otherEdit;
        private final String otherEditIsKept;
        private final String close;
        private final String isClosed;

        Kind(String table, String rename, String otherEdit, String otherEditIsKept, String close, String isClosed) {
            this.table = table;
            this.rename = rename;
            this.otherEdit = otherEdit;
            this.otherEditIsKept = otherEditIsKept;
            this.close = close;
            this.isClosed = isClosed;
        }
    }

    private static final String RENAMED = "name = 'Renamed'";

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private SeasonService seasonService;

    @Autowired
    private LeagueRepository leagueRepository;

    @Autowired
    private GroupRepository groupRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private SeasonRepository seasonRepository;

    private Account admin;
    private LeagueTestFixtures leagues;
    private TransactionTemplate outerTx;
    private TransactionTemplate innerTx;

    @BeforeEach
    void setUp() {
        admin = account("race-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        outerTx = new TransactionTemplate(transactionManager);
        innerTx = new TransactionTemplate(transactionManager);
        innerTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @ParameterizedTest
    @EnumSource
    void twoEditsAtOnce_ofDifferentFields_areBothKept(Kind kind) throws Exception {
        Long id = created(kind);

        List<String> answers = atOnce(kind, id, kind.rename, kind.otherEdit);

        assertThat(answers).containsExactly(response(kind.rename), response(kind.otherEdit));
        assertThat(holds(kind, id, RENAMED)).isTrue();
        assertThat(holds(kind, id, kind.otherEditIsKept)).isTrue();
    }

    @ParameterizedTest
    @EnumSource
    void closingWhileAnEditIsSaved_losesNeither(Kind kind) throws Exception {
        Long id = created(kind);

        List<String> answers = atOnce(kind, id, kind.rename, kind.close);

        assertThat(answers).containsExactly(response(kind.rename), response(kind.close));
        assertThat(holds(kind, id, RENAMED)).isTrue();
        assertThat(holds(kind, id, kind.isClosed)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(names = "SEASON", mode = EnumSource.Mode.EXCLUDE)
    void anEditThatWaitsForTheClosing_isRefused_andItStaysClosed(Kind kind) throws Exception {
        Long id = created(kind);

        List<String> answers = atOnce(kind, id, kind.close, kind.rename);

        assertThat(answers).containsExactly(response(kind.close), REFUSED);
        assertThat(holds(kind, id, RENAMED)).isFalse();
        assertThat(holds(kind, id, kind.isClosed)).isTrue();
    }

    @Test
    void anEditOfASeasonThatWaitsForItsCompletion_isSaved_andItStaysCompleted() throws Exception {
        Long id = created(Kind.SEASON);

        List<String> answers = atOnce(Kind.SEASON, id, Kind.SEASON.close, Kind.SEASON.rename);

        assertThat(answers).containsExactly(response(Kind.SEASON.close), response(Kind.SEASON.rename));
        assertThat(holds(Kind.SEASON, id, RENAMED)).isTrue();
        assertThat(holds(Kind.SEASON, id, Kind.SEASON.isClosed)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(names = "SEASON", mode = EnumSource.Mode.EXCLUDE)
    void anEdit_ofSomethingReadBeforeItWasClosed_isRefused(Kind kind) {
        Long id = created(kind);

        assertThatThrownBy(() -> outerTx.executeWithoutResult(_ -> {
                    read(kind, id);
                    innerTx.executeWithoutResult(_ -> close(kind, id));
                    rename(kind, id);
                }))
                .isInstanceOf(RefusedException.class);

        assertThat(holds(kind, id, RENAMED)).isFalse();
        assertThat(holds(kind, id, kind.isClosed)).isTrue();
    }

    @ParameterizedTest
    @EnumSource
    void closingSomethingReadBeforeItWasEdited_keepsTheEdit(Kind kind) {
        Long id = created(kind);

        outerTx.executeWithoutResult(_ -> {
            read(kind, id);
            innerTx.executeWithoutResult(_ -> rename(kind, id));
            close(kind, id);
        });

        assertThat(holds(kind, id, RENAMED)).isTrue();
        assertThat(holds(kind, id, kind.isClosed)).isTrue();
    }

    @Test
    void archivingALeague_keepsAnEditOfItsSeason() {
        Long seasonId = created(Kind.SEASON);
        Long leagueId = seasonRepository.findLeagueIdById(seasonId).orElseThrow();

        outerTx.executeWithoutResult(_ -> {
            read(Kind.SEASON, seasonId);
            innerTx.executeWithoutResult(_ -> rename(Kind.SEASON, seasonId));
            close(Kind.LEAGUE, leagueId);
        });

        assertThat(holds(Kind.SEASON, seasonId, RENAMED)).isTrue();
        assertThat(holds(Kind.SEASON, seasonId, Kind.SEASON.isClosed)).isTrue();
    }

    @Test
    void aSeasonGivenMoreTimeWhileItsLastDayIsHandled_staysActive() {
        Long id = created(Kind.SEASON);
        Instant now = Instant.parse("2031-06-10T12:00:00Z");
        jdbcTemplate.update("update season set end_date = '2031-06-01' where id = ?", id);

        boolean completed = Boolean.TRUE.equals(outerTx.execute(_ -> {
            read(Kind.SEASON, id);
            innerTx.executeWithoutResult(_ -> seasonService.updateSeason(
                    new UpdateSeasonRequest(id, null, null, LocalDate.of(2031, 7, 1)), admin.principal()));
            return seasonService.autoCompleteSeason(id, now);
        }));

        assertThat(completed).isFalse();
        assertThat(holds(Kind.SEASON, id, "end_date = '2031-07-01' and status = 'ACTIVE'"))
                .isTrue();
        assertThat(seasonService.autoCompleteSeason(id, Instant.parse("2031-07-10T12:00:00Z")))
                .isTrue();
    }

    private List<String> atOnce(Kind kind, Long id, String first, String second) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                kind + " " + id,
                () -> jdbcTemplate.queryForObject(
                        "select id from " + kind.table + " where id = ? for no key update", Long.class, id))) {
            return gate.runInQueueOrder(() -> typename(first.formatted(id)), () -> typename(second.formatted(id)));
        }
    }

    private String typename(String call) {
        return (String) mutation(admin, call, "").get("__typename");
    }

    private static String response(String call) {
        return Character.toUpperCase(call.charAt(0)) + call.substring(1, call.indexOf('(')) + "Response";
    }

    private Long created(Kind kind) {
        return Long.valueOf(
                switch (kind) {
                    case LEAGUE -> leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
                    case GROUP -> new GroupTestFixtures(admin.tester()).createGroup("Pickup");
                    case ORGANIZATION -> leagues.createOrganization("Metro");
                    case SEASON ->
                        leagues.createSeason(
                                leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED"));
                });
    }

    private void read(Kind kind, Long id) {
        Optional<?> found =
                switch (kind) {
                    case LEAGUE -> leagueRepository.findById(id);
                    case GROUP -> groupRepository.findById(id);
                    case ORGANIZATION -> organizationRepository.findById(id);
                    case SEASON -> seasonRepository.findById(id);
                };
        assertThat(found).isPresent();
    }

    private void rename(Kind kind, Long id) {
        PlaygroundPrincipal principal = admin.principal();
        switch (kind) {
            case LEAGUE ->
                leagueService.updateLeague(new UpdateLeagueRequest(id, "Renamed", null, null, null, null), principal);
            case GROUP -> groupService.updateGroup(new UpdateGroupRequest(id, "Renamed", null, null), principal);
            case ORGANIZATION ->
                organizationService.updateOrganization(new UpdateOrganizationRequest(id, "Renamed", null), principal);
            case SEASON -> seasonService.updateSeason(new UpdateSeasonRequest(id, "Renamed", null, null), principal);
        }
    }

    private void close(Kind kind, Long id) {
        PlaygroundPrincipal principal = admin.principal();
        switch (kind) {
            case LEAGUE -> leagueService.archiveLeague(id, principal);
            case GROUP -> groupService.archiveGroup(id, principal);
            case ORGANIZATION -> organizationService.archiveOrganization(id, principal);
            case SEASON -> seasonService.setSeasonStatus(id, SeasonStatus.COMPLETED, principal);
        }
    }

    private boolean holds(Kind kind, Long id, String condition) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select coalesce(" + condition + ", false) as holds from " + kind.table + " where id = ?", id);
        return (Boolean) row.get("holds");
    }
}
