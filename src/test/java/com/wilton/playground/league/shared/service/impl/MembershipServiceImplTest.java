package com.wilton.playground.league.shared.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.event.MembershipChanged;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.MembershipService.MemberFilter;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

class MembershipServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long TARGET_USER_ID = 500L;
    private static final Long COMMUNITY_ID = 100L;
    private static final Long MEMBERSHIP_ID = 321L;
    private static final Long SEASON_ID = 200L;
    private static final String MEMO_KEY = "memo";

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private CommunityRepository communityRepository;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

    @Mock
    private LeagueTeamRosterRepository rosterRepository;

    @Mock
    private PersonService personService;

    @Mock
    private Communities communities;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private PlatformTransactionManager transactionManager;

    private MembershipServiceImpl service;
    private PlaygroundPrincipal principal;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new MembershipServiceImpl(
                membershipRepository,
                communityRepository,
                seasonRepository,
                leagueTeamRepository,
                rosterRepository,
                personService,
                communities,
                permissionContext,
                eventPublisher,
                transactionManager);
        when(membershipRepository.save(any(Membership.class))).thenAnswer(inv -> inv.getArgument(0));
        when(personService.getOwnPersons(any()))
                .thenAnswer(inv -> inv.<List<Long>>getArgument(0).stream()
                        .map(Person::ofAccount)
                        .toList());
        principal = TestConstants.principal(CALLER_ID);
        principal.attributes().put(MEMO_KEY, "cached");
    }

    private Community stubCommunity(CommunityKind kind) {
        Community community =
                switch (kind) {
                    case LEAGUE -> new League();
                    case GROUP -> new Group();
                    case ORGANIZATION -> new Organization();
                };
        community.setId(COMMUNITY_ID);
        when(communityRepository.findById(COMMUNITY_ID)).thenReturn(Optional.of(community));
        return community;
    }

    private Membership stubActive(Long userId, MembershipRole role) {
        Membership membership = new Membership(COMMUNITY_ID, Person.ofAccount(userId), role, Instant.EPOCH);
        membership.setId(MEMBERSHIP_ID);
        when(membershipRepository.findCommunityIdById(MEMBERSHIP_ID)).thenReturn(Optional.of(COMMUNITY_ID));
        when(membershipRepository.findByIdAndEndedAtIsNull(MEMBERSHIP_ID)).thenReturn(Optional.of(membership));
        when(membershipRepository.findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(COMMUNITY_ID, userId))
                .thenReturn(Optional.of(membership));
        return membership;
    }

    private void stubOneAdministrator() {
        when(membershipRepository.findCommunityIdsWithOneAdmin(Set.of(COMMUNITY_ID)))
                .thenReturn(Set.of(COMMUNITY_ID));
    }

    private void deny(PlaygroundResourceAction action) {
        doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), eq(action));
    }

    private void verifyNothingWritten() {
        verify(membershipRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    private void verifyPublished(
            CommunityKind kind, Long userId, MembershipRole roleBefore, MembershipRole roleNow, Long actorUserId) {
        verify(eventPublisher)
                .publishEvent(sameEventAs(
                        new MembershipChanged(kind, COMMUNITY_ID, userId, roleBefore, roleNow, actorUserId)));
    }

    @Nested
    class Join {

        @Test
        void locksFirst_thenLooksWhoIsIn_thenSaves() {
            Community community = stubCommunity(CommunityKind.GROUP);

            Membership joined =
                    service.join(CommunityKind.GROUP, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.MEMBER, CALLER_ID);

            assertThat(joined.getCommunityId()).isEqualTo(COMMUNITY_ID);
            assertThat(joined.getUserId()).isEqualTo(TARGET_USER_ID);
            assertThat(joined.getJoinedAt()).isNotNull();
            assertThat(joined.getEndedAt()).isNull();
            InOrder order = inOrder(communities, membershipRepository);
            order.verify(communities).lock(community);
            order.verify(membershipRepository)
                    .findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(COMMUNITY_ID, TARGET_USER_ID);
            order.verify(membershipRepository).save(joined);
            verifyPublished(CommunityKind.GROUP, TARGET_USER_ID, null, MembershipRole.MEMBER, CALLER_ID);
        }

        @Test
        void whoIsInAlready_staysAsTheyAre() {
            stubCommunity(CommunityKind.GROUP);
            Membership existing = stubActive(TARGET_USER_ID, MembershipRole.MEMBER);

            Membership joined =
                    service.join(CommunityKind.GROUP, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.ADMIN, CALLER_ID);

            assertThat(joined).isSameAs(existing);
            assertThat(joined.getRole()).isEqualTo(MembershipRole.MEMBER);
            verifyNothingWritten();
        }

        @Test
        void aCommunityOfAnotherKind_isAnsweredLikeAMissingOne() {
            stubCommunity(CommunityKind.LEAGUE);

            assertThatThrownBy(() -> service.join(
                            CommunityKind.GROUP, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.MEMBER, CALLER_ID))
                    .isInstanceOf(GroupNotFoundException.class);
            assertThatThrownBy(() ->
                            service.join(CommunityKind.LEAGUE, 9L, TARGET_USER_ID, MembershipRole.MEMBER, CALLER_ID))
                    .isInstanceOf(LeagueNotFoundException.class);
            verifyNoInteractions(communities);
            verifyNothingWritten();
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void archived_refusedEvenForWhoIsIn(CommunityKind kind) {
            stubCommunity(kind).setArchivedAt(Instant.EPOCH);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);

            assertThatThrownBy(() -> service.join(kind, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.ADMIN, CALLER_ID))
                    .isInstanceOf(
                            switch (kind) {
                                case LEAGUE -> LeagueArchivedException.class;
                                case GROUP -> GroupArchivedException.class;
                                case ORGANIZATION -> OrganizationArchivedException.class;
                            });
            verifyNothingWritten();
        }

        @ParameterizedTest
        @CsvSource({"ORGANIZATION, MEMBER", "ORGANIZATION, SCOREKEEPER", "GROUP, SCOREKEEPER"})
        void aRoleThisKindDoesNotHave_isABug(CommunityKind kind, MembershipRole role) {
            stubCommunity(kind);

            assertThatThrownBy(() -> service.join(kind, COMMUNITY_ID, TARGET_USER_ID, role, CALLER_ID))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNothingWritten();
        }
    }

    @Nested
    class OrganizationAdministrators {

        @Test
        void add_allowed_makesThemAnAdministrator() {
            stubCommunity(CommunityKind.ORGANIZATION);

            Membership added = service.addOrganizationAdmin(COMMUNITY_ID, TARGET_USER_ID, principal);

            assertThat(added.getRole()).isEqualTo(MembershipRole.ADMIN);
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.ADD));
            verifyPublished(CommunityKind.ORGANIZATION, TARGET_USER_ID, null, MembershipRole.ADMIN, CALLER_ID);
            assertThat(principal.attributes()).containsOnlyKeys(MEMO_KEY);
        }

        @Test
        void add_denied_evenWhenArchived_writesNothing() {
            stubCommunity(CommunityKind.ORGANIZATION).setArchivedAt(Instant.EPOCH);
            deny(PlaygroundResourceAction.ADD);

            assertThatThrownBy(() -> service.addOrganizationAdmin(COMMUNITY_ID, TARGET_USER_ID, principal))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNothingWritten();
        }

        @Test
        void add_archived_refusedEvenForAnAdministrator() {
            stubCommunity(CommunityKind.ORGANIZATION).setArchivedAt(Instant.EPOCH);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);

            assertThatThrownBy(() -> service.addOrganizationAdmin(COMMUNITY_ID, TARGET_USER_ID, principal))
                    .isInstanceOf(OrganizationArchivedException.class);
            verifyNothingWritten();
        }

        @Test
        void addingOneself_forgetsTheRolesReadBefore() {
            stubCommunity(CommunityKind.ORGANIZATION);

            service.addOrganizationAdmin(COMMUNITY_ID, CALLER_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void remove_endsTheMembership() {
            stubCommunity(CommunityKind.ORGANIZATION);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);

            Membership ended = service.removeOrganizationAdmin(COMMUNITY_ID, TARGET_USER_ID, principal);

            assertThat(ended.getEndReason()).isEqualTo(MembershipEndReason.REMOVED);
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.REMOVE));
            verifyPublished(CommunityKind.ORGANIZATION, TARGET_USER_ID, MembershipRole.ADMIN, null, CALLER_ID);
        }

        @Test
        void remove_denied_beforeAnybodyLearnsWhoIsIn() {
            stubCommunity(CommunityKind.ORGANIZATION);
            deny(PlaygroundResourceAction.REMOVE);

            assertThatThrownBy(() -> service.removeOrganizationAdmin(COMMUNITY_ID, TARGET_USER_ID, principal))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNothingWritten();
        }

        @Test
        void remove_theOnlyAdministrator_isRefused() {
            stubCommunity(CommunityKind.ORGANIZATION);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);
            stubOneAdministrator();

            assertThatThrownBy(() -> service.removeOrganizationAdmin(COMMUNITY_ID, TARGET_USER_ID, principal))
                    .isInstanceOf(LastAdminException.class);
            verifyNothingWritten();
        }

        @Test
        void remove_whoIsNotIn_isAnsweredLikeAMissingOrganization() {
            stubCommunity(CommunityKind.ORGANIZATION);

            assertThatThrownBy(() -> service.removeOrganizationAdmin(COMMUNITY_ID, TARGET_USER_ID, principal))
                    .isInstanceOf(OrganizationNotFoundException.class);
            verifyNothingWritten();
        }
    }

    @Nested
    class ChangeRole {

        @ParameterizedTest
        @CsvSource({"GROUP, ADMIN", "LEAGUE, ADMIN", "LEAGUE, SCOREKEEPER"})
        void anotherRole_isWrittenAndPublished(CommunityKind kind, MembershipRole role) {
            stubCommunity(kind);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);

            Membership changed = service.changeRole(MEMBERSHIP_ID, role, principal);

            assertThat(changed.getRole()).isEqualTo(role);
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.CHANGE_ROLE));
            verifyPublished(kind, TARGET_USER_ID, MembershipRole.MEMBER, role, CALLER_ID);
            assertThat(principal.attributes()).containsOnlyKeys(MEMO_KEY);
        }

        @Test
        void locksTheCommunity_beforeTheMemberIsRead() {
            Community community = stubCommunity(CommunityKind.GROUP);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);

            service.changeRole(MEMBERSHIP_ID, MembershipRole.ADMIN, principal);

            InOrder order = inOrder(communities, membershipRepository);
            order.verify(communities).lock(community);
            order.verify(membershipRepository).findByIdAndEndedAtIsNull(MEMBERSHIP_ID);
        }

        @ParameterizedTest
        @EnumSource(MembershipRole.class)
        void theRoleTheyHave_isASuccessThatWritesNothing(MembershipRole role) {
            stubCommunity(CommunityKind.LEAGUE);
            Membership membership = stubActive(TARGET_USER_ID, role);
            stubOneAdministrator();

            assertThat(service.changeRole(MEMBERSHIP_ID, role, principal)).isSameAs(membership);
            verifyNothingWritten();
        }

        @Test
        void ownRole_withAnotherAdministrator_works_andForgetsOwnRoles() {
            stubCommunity(CommunityKind.LEAGUE);
            stubActive(CALLER_ID, MembershipRole.ADMIN);

            Membership changed = service.changeRole(MEMBERSHIP_ID, MembershipRole.MEMBER, principal);

            assertThat(changed.getRole()).isEqualTo(MembershipRole.MEMBER);
            assertThat(principal.attributes()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(
                value = MembershipRole.class,
                names = {"SCOREKEEPER", "MEMBER"})
        void theOnlyAdministrator_staysOne(MembershipRole role) {
            stubCommunity(CommunityKind.LEAGUE);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);
            stubOneAdministrator();

            assertThatThrownBy(() -> service.changeRole(MEMBERSHIP_ID, role, principal))
                    .isInstanceOf(LastAdminException.class);
            verifyNothingWritten();
        }

        @Test
        void denied_beforeTheAdministratorsAreCounted() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);
            deny(PlaygroundResourceAction.CHANGE_ROLE);

            assertThatThrownBy(() -> service.changeRole(MEMBERSHIP_ID, MembershipRole.MEMBER, principal))
                    .isInstanceOf(AccessDeniedException.class);
            verify(membershipRepository, never()).findCommunityIdsWithOneAdmin(any());
            verifyNothingWritten();
        }

        @ParameterizedTest
        @CsvSource({"GROUP, SCOREKEEPER", "ORGANIZATION, MEMBER", "ORGANIZATION, SCOREKEEPER"})
        void aRoleThisKindDoesNotHave_isRefused(CommunityKind kind, MembershipRole role) {
            stubCommunity(kind);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);

            assertThatThrownBy(() -> service.changeRole(MEMBERSHIP_ID, role, principal))
                    .isInstanceOf(InvalidRequestException.class);
            verifyNothingWritten();
        }

        @Test
        void whoHasNoAccount_cannotBecomeAnAdministrator() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(null, MembershipRole.MEMBER);

            assertThatThrownBy(() -> service.changeRole(MEMBERSHIP_ID, MembershipRole.ADMIN, principal))
                    .isInstanceOf(InvalidRequestException.class);
            verifyNothingWritten();
        }
    }

    @Nested
    class RemoveAndLeave {

        @Test
        void remove_endsTheMembership() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);

            Membership ended = service.remove(MEMBERSHIP_ID, principal);

            assertThat(ended.getEndedAt()).isNotNull();
            assertThat(ended.getEndReason()).isEqualTo(MembershipEndReason.REMOVED);
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.REMOVE));
            verifyPublished(CommunityKind.GROUP, TARGET_USER_ID, MembershipRole.MEMBER, null, CALLER_ID);
            assertThat(principal.attributes()).containsOnlyKeys(MEMO_KEY);
        }

        @Test
        void remove_denied_writesNothing() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);
            deny(PlaygroundResourceAction.REMOVE);

            assertThatThrownBy(() -> service.remove(MEMBERSHIP_ID, principal))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNothingWritten();
        }

        @Test
        void removingOneself_forgetsTheRolesReadBefore() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(CALLER_ID, MembershipRole.MEMBER);

            service.remove(MEMBERSHIP_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void leave_endsWithoutAReason_andForgetsOwnRoles() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(CALLER_ID, MembershipRole.MEMBER);

            Membership ended = service.leave(CommunityKind.GROUP, COMMUNITY_ID, principal);

            assertThat(ended.getEndedAt()).isNotNull();
            assertThat(ended.getEndReason()).isNull();
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.LEAVE));
            verifyPublished(CommunityKind.GROUP, CALLER_ID, MembershipRole.MEMBER, null, CALLER_ID);
            assertThat(principal.attributes()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void theOnlyAdministrator_mayNeitherLeaveNorBeRemoved(CommunityKind kind) {
            stubCommunity(kind);
            stubActive(CALLER_ID, MembershipRole.ADMIN);
            stubOneAdministrator();

            assertThatThrownBy(() -> service.leave(kind, COMMUNITY_ID, principal))
                    .isInstanceOf(LastAdminException.class);
            assertThatThrownBy(() -> service.remove(MEMBERSHIP_ID, principal)).isInstanceOf(LastAdminException.class);
            verifyNothingWritten();
        }

        @Test
        void anAdministrator_whoIsNotTheOnlyOne_mayLeave() {
            stubCommunity(CommunityKind.LEAGUE);
            stubActive(CALLER_ID, MembershipRole.ADMIN);

            assertThat(service.leave(CommunityKind.LEAGUE, COMMUNITY_ID, principal)
                            .getEndedAt())
                    .isNotNull();
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void leave_whoIsNotIn_isAnsweredLikeAMissingCommunity(CommunityKind kind) {
            stubCommunity(kind);

            assertThatThrownBy(() -> service.leave(kind, COMMUNITY_ID, principal))
                    .isInstanceOf(notFoundException(kind));
            verifyNothingWritten();
        }
    }

    @Nested
    class AMemberWhoCannotBeFound {

        @Test
        void neverExisted() {
            verifyMemberNotFound();
            verifyNoInteractions(communities);
        }

        @Test
        void isOutAlready() {
            stubCommunity(CommunityKind.GROUP);
            when(membershipRepository.findCommunityIdById(MEMBERSHIP_ID)).thenReturn(Optional.of(COMMUNITY_ID));

            verifyMemberNotFound();
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void isInACommunityTheCallerMayNotRead_isAnsweredLikeAMissingCommunity(CommunityKind kind) {
            stubCommunity(kind);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);
            doAnswer(inv -> {
                        throw inv.<Supplier<RuntimeException>>getArgument(2).get();
                    })
                    .when(permissionContext)
                    .requireReadable(any(), any(), any());

            assertThatThrownBy(() -> service.changeRole(MEMBERSHIP_ID, MembershipRole.ADMIN, principal))
                    .isInstanceOf(notFoundException(kind));
            assertThatThrownBy(() -> service.remove(MEMBERSHIP_ID, principal)).isInstanceOf(notFoundException(kind));
            verifyNothingWritten();
        }

        private void verifyMemberNotFound() {
            assertThatThrownBy(() -> service.changeRole(MEMBERSHIP_ID, MembershipRole.ADMIN, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> service.remove(MEMBERSHIP_ID, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNothingWritten();
        }
    }

    private static Class<? extends RuntimeException> notFoundException(CommunityKind kind) {
        return switch (kind) {
            case LEAGUE -> LeagueNotFoundException.class;
            case GROUP -> GroupNotFoundException.class;
            case ORGANIZATION -> OrganizationNotFoundException.class;
        };
    }

    @Nested
    class Captaincy {

        @Test
        void whoIsRemoved_isNoLongerCaptain() {
            stubCommunity(CommunityKind.LEAGUE);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);
            List<LeagueTeam> teams = stubCaptainOf(TARGET_USER_ID);

            service.remove(MEMBERSHIP_ID, principal);

            assertThat(teams).extracting(LeagueTeam::getCaptainUserId).containsOnlyNulls();
            verify(leagueTeamRepository).saveAll(teams);
        }

        @Test
        void whoLeaves_isNoLongerCaptain() {
            stubCommunity(CommunityKind.LEAGUE);
            stubActive(CALLER_ID, MembershipRole.MEMBER);
            List<LeagueTeam> teams = stubCaptainOf(CALLER_ID);

            service.leave(CommunityKind.LEAGUE, COMMUNITY_ID, principal);

            assertThat(teams).extracting(LeagueTeam::getCaptainUserId).containsOnlyNulls();
            verify(leagueTeamRepository).saveAll(teams);
        }

        @Test
        void whoIsNotACaptain_leavesTheTeamsUntouched() {
            stubCommunity(CommunityKind.LEAGUE);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);
            when(seasonRepository.findByLeagueId(COMMUNITY_ID)).thenReturn(List.of(season()));

            service.remove(MEMBERSHIP_ID, principal);

            verify(leagueTeamRepository, never()).saveAll(any());
        }

        private List<LeagueTeam> stubCaptainOf(Long userId) {
            when(seasonRepository.findByLeagueId(COMMUNITY_ID)).thenReturn(List.of(season()));
            List<LeagueTeam> teams = List.of(team(11L, userId), team(12L, userId));
            when(leagueTeamRepository.findByCaptainUserIdAndSeasonIdIn(userId, List.of(SEASON_ID)))
                    .thenReturn(teams);
            return teams;
        }

        private static Season season() {
            Season season = new Season();
            season.setId(SEASON_ID);
            return season;
        }

        private static LeagueTeam team(Long id, Long captainUserId) {
            LeagueTeam team = new LeagueTeam();
            team.setId(id);
            team.setSeasonId(SEASON_ID);
            team.setCaptainUserId(captainUserId);
            return team;
        }
    }

    @Nested
    class SomebodyWithoutAnAccount {

        private static final UUID REQUEST_ID = new UUID(0, 1);
        private static final Long PERSON_ID = 3L;

        @BeforeEach
        void stubPerson() {
            when(personService.addMember("Sam", CALLER_ID)).thenReturn(typed());
        }

        @Test
        void adding_locks_thenAsks_thenLooksForTheFirstAnswer_thenSaves_andTellsNobody() {
            Community community = stubCommunity(CommunityKind.GROUP);

            Membership added = add(CommunityKind.GROUP);

            assertThat(added.getUserId()).isNull();
            assertThat(added.getRole()).isEqualTo(MembershipRole.MEMBER);
            InOrder order = inOrder(communities, permissionContext, membershipRepository);
            order.verify(communities).lock(community);
            order.verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.ADD));
            order.verify(membershipRepository).findByCommunityIdAndRequestId(COMMUNITY_ID, REQUEST_ID);
            order.verify(membershipRepository).save(added);
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void aRepeat_returnsTheFirst_alsoWhenArchivedSince() {
            stubCommunity(CommunityKind.LEAGUE).setArchivedAt(Instant.EPOCH);
            Membership first = Membership.ofTypedName(COMMUNITY_ID, typed(), Instant.EPOCH, REQUEST_ID);
            when(membershipRepository.findByCommunityIdAndRequestId(COMMUNITY_ID, REQUEST_ID))
                    .thenReturn(Optional.of(first));

            assertThat(add(CommunityKind.LEAGUE)).isSameAs(first);
            verifyNothingWritten();
            verifyNoInteractions(personService);
        }

        @Test
        void adding_isRefused_whenArchived_andToWhoMayNot() {
            Community league = stubCommunity(CommunityKind.LEAGUE);
            league.setArchivedAt(Instant.EPOCH);
            assertThatThrownBy(() -> add(CommunityKind.LEAGUE)).isInstanceOf(LeagueArchivedException.class);

            league.setArchivedAt(null);
            deny(PlaygroundResourceAction.ADD);
            assertThatThrownBy(() -> add(CommunityKind.LEAGUE)).isInstanceOf(AccessDeniedException.class);
            verifyNothingWritten();
        }

        @Test
        void anOrganization_hasNone() {
            stubCommunity(CommunityKind.ORGANIZATION);

            assertThatThrownBy(() -> add(CommunityKind.ORGANIZATION)).isInstanceOf(InvalidRequestException.class);
            verifyNothingWritten();
        }

        @Test
        void renaming_isForATypedNameOnly() {
            stubCommunity(CommunityKind.LEAGUE);
            Membership typed = stubTyped();

            assertThat(service.rename(MEMBERSHIP_ID, "Samuel", principal)).isSameAs(typed);
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.UPDATE));
            verify(personService).rename(typed.getPerson(), "Samuel");

            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);
            assertThatThrownBy(() -> service.rename(MEMBERSHIP_ID, "Samuel", principal))
                    .isInstanceOf(InvalidRequestException.class);
        }

        @Test
        void renaming_isRefused_whenArchived_andToWhoMayNot() {
            Community group = stubCommunity(CommunityKind.GROUP);
            stubTyped();
            group.setArchivedAt(Instant.EPOCH);
            assertThatThrownBy(() -> service.rename(MEMBERSHIP_ID, "Samuel", principal))
                    .isInstanceOf(GroupArchivedException.class);

            group.setArchivedAt(null);
            deny(PlaygroundResourceAction.UPDATE);
            assertThatThrownBy(() -> service.rename(MEMBERSHIP_ID, "Samuel", principal))
                    .isInstanceOf(AccessDeniedException.class);
            verify(personService, never()).rename(any(), any());
        }

        @Test
        void removing_endsTheirPlaces_andTellsNobody() {
            stubCommunity(CommunityKind.LEAGUE);
            Membership typed = stubTyped();
            LeagueTeamRoster place = new LeagueTeamRoster();
            when(rosterRepository.findActiveInLeague(PERSON_ID, COMMUNITY_ID)).thenReturn(List.of(place));

            service.remove(MEMBERSHIP_ID, principal);

            assertThat(typed.getEndedAt()).isNotNull();
            assertThat(place.getRemovedAt()).isEqualTo(typed.getEndedAt());
            verifyNoInteractions(eventPublisher, seasonRepository, leagueTeamRepository);
        }

        @ParameterizedTest
        @EnumSource(
                value = MembershipRole.class,
                names = {"ADMIN", "SCOREKEEPER"})
        void theyGetNoOtherRole(MembershipRole role) {
            stubCommunity(CommunityKind.LEAGUE);
            stubTyped();

            assertThatThrownBy(() -> service.changeRole(MEMBERSHIP_ID, role, principal))
                    .isInstanceOf(InvalidRequestException.class);
            verifyNothingWritten();
        }

        private Membership add(CommunityKind kind) {
            return service.addTypedName(kind, COMMUNITY_ID, "Sam", REQUEST_ID, principal);
        }

        private Membership stubTyped() {
            Membership membership = Membership.ofTypedName(COMMUNITY_ID, typed(), Instant.EPOCH, REQUEST_ID);
            membership.setId(MEMBERSHIP_ID);
            when(membershipRepository.findCommunityIdById(MEMBERSHIP_ID)).thenReturn(Optional.of(COMMUNITY_ID));
            when(membershipRepository.findByIdAndEndedAtIsNull(MEMBERSHIP_ID)).thenReturn(Optional.of(membership));
            return membership;
        }

        private static Person typed() {
            Person person = Person.member("Sam", CALLER_ID);
            person.setId(PERSON_ID);
            return person;
        }
    }

    @Nested
    class FindMembers {

        private final Window<Membership> window = Window.from(
                List.of(new Membership(
                        COMMUNITY_ID, Person.ofAccount(TARGET_USER_ID), MembershipRole.MEMBER, Instant.EPOCH)),
                _ -> ScrollPosition.keyset(),
                false);

        @BeforeEach
        void stubRows() {
            when(membershipRepository.findBy(ArgumentMatchers.<Specification<Membership>>any(), any()))
                    .thenReturn(window);
        }

        @Test
        void whoMayList_getsThem() {
            when(permissionContext.isListAllowed(principal, ResourceKinds.MEMBERSHIP, COMMUNITY_ID))
                    .thenReturn(true);

            assertThat(find(principal)).isSameAs(window);
        }

        @Test
        void whoMayNotList_getsAnEmptyPage_andNothingIsRead() {
            assertThat(find(principal)).isEmpty();
            assertThat(find(null)).isEmpty();
            verifyNoInteractions(membershipRepository);
        }

        private Window<Membership> find(PlaygroundPrincipal viewer) {
            return service.findMembers(COMMUNITY_ID, new MemberFilter(null, null), Scrollable.ofSize(10), viewer, null);
        }
    }

    @Test
    void endAllMemberships_locksEachCommunityOnItsOwn_andAsksNobodyAboutTheLastAdministrator() {
        Community community = stubCommunity(CommunityKind.GROUP);
        Membership membership = stubActive(TARGET_USER_ID, MembershipRole.ADMIN);
        when(membershipRepository.findCommunityIdsByPersonId(3L)).thenReturn(List.of(COMMUNITY_ID));
        when(membershipRepository.findByCommunityIdAndPerson_IdAndEndedAtIsNull(COMMUNITY_ID, 3L))
                .thenReturn(Optional.of(membership));
        stubOneAdministrator();

        service.endAllMemberships(3L);

        assertThat(membership.getEndedAt()).isNotNull();
        InOrder order = inOrder(transactionManager, communities, membershipRepository);
        order.verify(transactionManager).getTransaction(any());
        order.verify(communities).lock(community);
        order.verify(membershipRepository).save(membership);
        order.verify(transactionManager).commit(any());
        verifyPublished(CommunityKind.GROUP, TARGET_USER_ID, MembershipRole.ADMIN, null, TARGET_USER_ID);
    }
}
