package com.wilton.playground.league.shared.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;

/**
 * Pins the guard's order (load, read, update, archived), its decision mapping and the attributes it sends; the
 * policy itself is exercised through real Cerbos in {@code LogoIntegrationTest}. Runs over a real
 * {@link LeaguePermissionContext} so the single Cerbos call it makes is the one captured here.
 */
class LogoUploadGuardTest {

    private static final Long TARGET_ID = 7L;
    private static final Long ORGANIZATION_ID = 30L;

    private final PlaygroundPrincipal principal = TestConstants.principal(1L);

    @Mock
    private PermissionService permissionService;

    @Mock
    private LeaguePrincipalAttributes leaguePrincipalAttributes;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private OrganizationRepository organizationRepository;

    private LogoUploadGuard guard;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        LeaguePermissionContext permissionContext =
                new LeaguePermissionContext(permissionService, leaguePrincipalAttributes, leagueRepository);
        guard = new LogoUploadGuard(leagueRepository, groupRepository, organizationRepository, permissionContext);
    }

    @ParameterizedTest
    @EnumSource(
            value = UploadPurpose.class,
            names = {"USER_PROFILE_PICTURE", "GAME_MEDIA", "CHAT_MEDIA"})
    void otherPurpose_throwsIllegalArgument(UploadPurpose purpose) {
        assertThatThrownBy(() -> guard.check(purpose, TARGET_ID, principal))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(permissionService);
    }

    @Nested
    class LeagueLogo extends LogoContract {
        LeagueLogo() {
            super(
                    UploadPurpose.LEAGUE_LOGO,
                    "league",
                    Map.of(
                            "leagueId", "7",
                            "organizationId", "30",
                            "leagueVisibility", "UNLISTED"));
        }

        @Override
        void stubTarget(boolean archived) {
            League league = new League();
            league.setId(TARGET_ID);
            league.setOrganizationId(ORGANIZATION_ID);
            league.setVisibility(LeagueVisibility.UNLISTED);
            league.setStatus(archived ? LeagueStatus.ARCHIVED : LeagueStatus.ACTIVE);
            when(leagueRepository.findById(TARGET_ID)).thenReturn(Optional.of(league));
        }

        @Override
        void stubMissing() {
            when(leagueRepository.findById(TARGET_ID)).thenReturn(Optional.empty());
        }
    }

    @Nested
    class GroupLogo extends LogoContract {
        GroupLogo() {
            super(UploadPurpose.GROUP_LOGO, "group", Map.of("groupId", "7"));
        }

        @Override
        void stubTarget(boolean archived) {
            Group group = new Group();
            group.setId(TARGET_ID);
            group.setStatus(archived ? GroupStatus.ARCHIVED : GroupStatus.ACTIVE);
            when(groupRepository.findById(TARGET_ID)).thenReturn(Optional.of(group));
        }

        @Override
        void stubMissing() {
            when(groupRepository.findById(TARGET_ID)).thenReturn(Optional.empty());
        }
    }

    @Nested
    class OrganizationLogo extends LogoContract {
        OrganizationLogo() {
            super(UploadPurpose.ORGANIZATION_LOGO, "organization", Map.of("organizationId", "7"));
        }

        @Override
        void stubTarget(boolean archived) {
            Organization organization = new Organization();
            organization.setId(TARGET_ID);
            organization.setArchivedAt(archived ? Instant.now() : null);
            when(organizationRepository.findById(TARGET_ID)).thenReturn(Optional.of(organization));
        }

        @Override
        void stubMissing() {
            when(organizationRepository.findById(TARGET_ID)).thenReturn(Optional.empty());
        }
    }

    /** The same contract for each logo purpose; subclasses stub their own repository. */
    abstract class LogoContract {

        private final UploadPurpose purpose;
        private final String kind;
        private final Map<String, String> attributes;

        LogoContract(UploadPurpose purpose, String kind, Map<String, String> attributes) {
            this.purpose = purpose;
            this.kind = kind;
            this.attributes = attributes;
        }

        abstract void stubTarget(boolean archived);

        abstract void stubMissing();

        @Test
        void missing_isNotFound_noCerbos() {
            stubMissing();

            assertThat(check()).isEqualTo(new UploadTargetDecision.NotFound());
            verifyNoInteractions(permissionService);
        }

        @Test
        void unreadable_isNotFound() {
            stubTarget(false);
            stubVerdicts(false, false);

            Outcome outcome = checkCapturingWarnings();

            assertThat(outcome.decision()).isEqualTo(new UploadTargetDecision.NotFound());
            assertThat(outcome.warnings())
                    .containsExactly(
                            "authz_denied principalId=1 kind=%s id=7 action=READ outcome=NOT_FOUND".formatted(kind));
        }

        /** No verdict for the resource at all reads as unreadable, never as an exception. */
        @Test
        void noVerdictForTheResource_isNotFound() {
            stubTarget(false);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                    .thenReturn(Map.of());

            assertThat(check()).isEqualTo(new UploadTargetDecision.NotFound());
        }

        /** A verdict that answers READ but omits UPDATE reads as no update permission. */
        @Test
        void verdictWithoutUpdate_isDenied() {
            stubTarget(false);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                    .thenAnswer(invocation -> {
                        List<PermissionActionsOnResource> sent = invocation.getArgument(1);
                        return Map.of(sent.getFirst().getResource(), Map.of(PlaygroundResourceAction.READ, true));
                    });

            assertThat(check()).isEqualTo(new UploadTargetDecision.Denied());
        }

        @Test
        void readableNotAdmin_isDenied() {
            stubTarget(false);
            stubVerdicts(true, false);

            Outcome outcome = checkCapturingWarnings();

            assertThat(outcome.decision()).isEqualTo(new UploadTargetDecision.Denied());
            assertThat(outcome.warnings())
                    .containsExactly(
                            "authz_denied principalId=1 kind=%s id=7 action=UPDATE outcome=DENIED".formatted(kind));
        }

        @Test
        void adminOfArchived_isUnavailableTargetArchived() {
            stubTarget(true);
            stubVerdicts(true, true);

            Outcome outcome = checkCapturingWarnings();

            assertThat(outcome.decision())
                    .isEqualTo(new UploadTargetDecision.Unavailable(LogoUploadGuard.TARGET_ARCHIVED));
            // A lifecycle answer, not a denial: nothing is logged.
            assertThat(outcome.warnings()).isEmpty();
        }

        @Test
        void nonAdminOfArchived_isDenied_notUnavailable() {
            stubTarget(true);
            stubVerdicts(true, false);

            assertThat(check()).isEqualTo(new UploadTargetDecision.Denied());
        }

        @Test
        void adminOfActive_isAllowed() {
            stubTarget(false);
            stubVerdicts(true, true);

            assertThat(check()).isEqualTo(new UploadTargetDecision.Allowed());
        }

        @Test
        @SuppressWarnings("unchecked")
        void oneCerbosCall_carriesTheDerivedRoleAttributes() {
            stubTarget(false);
            stubVerdicts(true, true);

            check();

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = ArgumentCaptor.forClass(List.class);
            verify(permissionService, times(1)).hasPermission(any(PermissionPrincipal.class), captor.capture());
            assertThat(captor.getValue()).hasSize(1);
            PermissionActionsOnResource sent = captor.getValue().getFirst();
            assertThat(sent.getResourceActions())
                    .containsExactlyInAnyOrder(PlaygroundResourceAction.READ, PlaygroundResourceAction.UPDATE);
            PermissionResource resource = sent.getResource();
            assertThat(resource.getKind()).isEqualTo(kind);
            assertThat(resource.getId()).isEqualTo("7");
            assertThat(resource.getAttributes()).containsOnlyKeys(attributes.keySet());
            attributes.forEach((key, value) -> assertThat(resource.getAttributes()
                            .get(key)
                            .getAttributeValue()
                            .toValue()
                            .getStringValue())
                    .as(key)
                    .isEqualTo(value));
        }

        private UploadTargetDecision check() {
            return guard.check(purpose, TARGET_ID, principal);
        }

        /** Answers the single batched call with the given verdicts for whichever resource it carries. */
        private void stubVerdicts(boolean read, boolean update) {
            when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                    .thenAnswer(invocation -> {
                        List<PermissionActionsOnResource> sent = invocation.getArgument(1);
                        return Map.of(
                                sent.getFirst().getResource(),
                                Map.of(PlaygroundResourceAction.READ, read, PlaygroundResourceAction.UPDATE, update));
                    });
        }

        private Outcome checkCapturingWarnings() {
            Logger logger = (Logger) LoggerFactory.getLogger(LogoUploadGuard.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            UploadTargetDecision decision;
            try {
                decision = check();
            } finally {
                logger.detachAppender(appender);
            }
            List<String> warnings = appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            return new Outcome(decision, warnings);
        }
    }

    private record Outcome(UploadTargetDecision decision, List<String> warnings) {}
}
