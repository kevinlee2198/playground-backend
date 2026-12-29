package com.wilton.playground.league.shared.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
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
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.MembershipService.MembershipState;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

class MembershipServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long TARGET_USER_ID = 500L;
    private static final Long ORGANIZATION_ID = 42L;
    private static final Long COMMUNITY_ID = 100L;
    private static final Long SEASON_ID = 200L;
    private static final String MEMO_KEY = "memo";

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private CommunityRepository communityRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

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
                leagueRepository,
                seasonRepository,
                leagueTeamRepository,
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
        Membership membership = new Membership(COMMUNITY_ID, Person.ofAccount(userId), role, CALLER_ID, Instant.EPOCH);
        membership.setId(321L);
        when(membershipRepository.findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(COMMUNITY_ID, userId))
                .thenReturn(Optional.of(membership));
        return membership;
    }

    private void stubAdminCount(long count) {
        when(membershipRepository.countByCommunityIdAndRoleAndEndedAtIsNull(COMMUNITY_ID, MembershipRole.ADMIN))
                .thenReturn(count);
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
            assertThat(joined.getInvitedById()).isEqualTo(CALLER_ID);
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

        @Test
        void anOrganization_takesAdministratorsOnly() {
            stubCommunity(CommunityKind.ORGANIZATION);

            assertThatThrownBy(() -> service.join(
                            CommunityKind.ORGANIZATION, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.MEMBER, CALLER_ID))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNothingWritten();
        }
    }

    @Nested
    class Add {

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void allowed_addsWithTheCallerAsInviter(CommunityKind kind) {
            stubCommunity(kind);

            Membership added = service.add(kind, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.ADMIN, principal);

            assertThat(added.getInvitedById()).isEqualTo(CALLER_ID);
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.ADD));
            verifyPublished(kind, TARGET_USER_ID, null, MembershipRole.ADMIN, CALLER_ID);
            assertThat(principal.attributes()).containsOnlyKeys(MEMO_KEY);
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void denied_evenWhenArchived_writesNothing(CommunityKind kind) {
            stubCommunity(kind).setArchivedAt(Instant.EPOCH);
            deny(PlaygroundResourceAction.ADD);

            assertThatThrownBy(() -> service.add(kind, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.ADMIN, principal))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNothingWritten();
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void archived_refusedEvenForAMember(CommunityKind kind) {
            stubCommunity(kind).setArchivedAt(Instant.EPOCH);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);

            assertThatThrownBy(() -> service.add(kind, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.ADMIN, principal))
                    .isInstanceOf(
                            switch (kind) {
                                case LEAGUE -> LeagueArchivedException.class;
                                case GROUP -> GroupArchivedException.class;
                                case ORGANIZATION -> OrganizationArchivedException.class;
                            });
            verifyNothingWritten();
        }

        @Test
        void addingOneself_forgetsTheRolesReadBefore() {
            stubCommunity(CommunityKind.LEAGUE);

            service.add(CommunityKind.LEAGUE, COMMUNITY_ID, CALLER_ID, MembershipRole.MEMBER, principal);

            assertThat(principal.attributes()).isEmpty();
        }
    }

    @Nested
    class ChangeRole {

        @Test
        void promote_changesTheRole() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);

            Membership changed = service.changeRole(
                    CommunityKind.GROUP, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.ADMIN, principal);

            assertThat(changed.getRole()).isEqualTo(MembershipRole.ADMIN);
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.PROMOTE));
            verifyPublished(
                    CommunityKind.GROUP, TARGET_USER_ID, MembershipRole.MEMBER, MembershipRole.ADMIN, CALLER_ID);
            assertThat(principal.attributes()).containsOnlyKeys(MEMO_KEY);
        }

        @ParameterizedTest
        @EnumSource(MembershipRole.class)
        void theRoleTheyHave_isASuccessThatWritesNothing(MembershipRole role) {
            stubCommunity(CommunityKind.GROUP);
            Membership membership = stubActive(TARGET_USER_ID, role);
            stubAdminCount(1);

            assertThat(service.changeRole(CommunityKind.GROUP, COMMUNITY_ID, TARGET_USER_ID, role, principal))
                    .isSameAs(membership);
            verifyNothingWritten();
        }

        @Test
        void demote_withAnotherAdministrator_works_andForgetsOwnRoles() {
            stubCommunity(CommunityKind.LEAGUE);
            stubActive(CALLER_ID, MembershipRole.ADMIN);
            stubAdminCount(2);

            Membership changed =
                    service.changeRole(CommunityKind.LEAGUE, COMMUNITY_ID, CALLER_ID, MembershipRole.MEMBER, principal);

            assertThat(changed.getRole()).isEqualTo(MembershipRole.MEMBER);
            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void demote_theOnlyAdministrator_isRefused() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);
            stubAdminCount(1);

            assertThatThrownBy(() -> service.changeRole(
                            CommunityKind.GROUP, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.MEMBER, principal))
                    .isInstanceOf(LastAdminException.class);
            verifyNothingWritten();
        }

        @Test
        void demote_denied_beforeTheAdministratorsAreCounted() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(TARGET_USER_ID, MembershipRole.ADMIN);
            deny(PlaygroundResourceAction.DEMOTE);

            assertThatThrownBy(() -> service.changeRole(
                            CommunityKind.GROUP, COMMUNITY_ID, TARGET_USER_ID, MembershipRole.MEMBER, principal))
                    .isInstanceOf(AccessDeniedException.class);
            verify(membershipRepository, never()).countByCommunityIdAndRoleAndEndedAtIsNull(any(), any());
            verifyNothingWritten();
        }
    }

    @Nested
    class RemoveAndLeave {

        @Test
        void remove_endsTheMembership() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);

            Membership ended = service.remove(CommunityKind.GROUP, COMMUNITY_ID, TARGET_USER_ID, principal);

            assertThat(ended.getEndedAt()).isNotNull();
            assertThat(ended.getEndReason()).isEqualTo(MembershipEndReason.REMOVED);
            verify(permissionContext).assertAllowed(eq(principal), any(), eq(PlaygroundResourceAction.REMOVE));
            verifyPublished(CommunityKind.GROUP, TARGET_USER_ID, MembershipRole.MEMBER, null, CALLER_ID);
            assertThat(principal.attributes()).containsOnlyKeys(MEMO_KEY);
        }

        @Test
        void removingOneself_forgetsTheRolesReadBefore() {
            stubCommunity(CommunityKind.GROUP);
            stubActive(CALLER_ID, MembershipRole.MEMBER);

            service.remove(CommunityKind.GROUP, COMMUNITY_ID, CALLER_ID, principal);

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
            stubAdminCount(1);

            assertThatThrownBy(() -> service.leave(kind, COMMUNITY_ID, principal))
                    .isInstanceOf(LastAdminException.class);
            assertThatThrownBy(() -> service.remove(kind, COMMUNITY_ID, CALLER_ID, principal))
                    .isInstanceOf(LastAdminException.class);
            verifyNothingWritten();
        }

        @Test
        void theOnlyAdministrator_ofALeagueInAnOrganization_mayLeave() {
            League league = (League) stubCommunity(CommunityKind.LEAGUE);
            league.setOrganizationId(ORGANIZATION_ID);
            stubActive(CALLER_ID, MembershipRole.ADMIN);
            stubAdminCount(1);

            assertThat(service.leave(CommunityKind.LEAGUE, COMMUNITY_ID, principal)
                            .getEndedAt())
                    .isNotNull();
        }

        @Test
        void whoIsNotIn_isAnsweredLikeAMissingCommunity() {
            stubCommunity(CommunityKind.ORGANIZATION);

            assertThatThrownBy(
                            () -> service.remove(CommunityKind.ORGANIZATION, COMMUNITY_ID, TARGET_USER_ID, principal))
                    .isInstanceOf(OrganizationNotFoundException.class);
            verifyNothingWritten();
        }
    }

    @Nested
    class Captaincy {

        @Test
        void whoIsRemoved_isNoLongerCaptain() {
            stubCommunity(CommunityKind.LEAGUE);
            stubActive(TARGET_USER_ID, MembershipRole.MEMBER);
            List<LeagueTeam> teams = stubCaptainOf(TARGET_USER_ID);

            service.remove(CommunityKind.LEAGUE, COMMUNITY_ID, TARGET_USER_ID, principal);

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

            service.remove(CommunityKind.LEAGUE, COMMUNITY_ID, TARGET_USER_ID, principal);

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
    class FindMembers {

        private final Scrollable scrollable = Scrollable.ofSize(10);
        private final Window<Membership> window = Window.from(
                List.of(new Membership(
                        COMMUNITY_ID,
                        Person.ofAccount(TARGET_USER_ID),
                        MembershipRole.MEMBER,
                        CALLER_ID,
                        Instant.EPOCH)),
                _ -> ScrollPosition.keyset(),
                false);

        @BeforeEach
        void stubRows() {
            when(membershipRepository.findByCommunityIdAndEndedAtIsNull(any(), any(), any(), any()))
                    .thenReturn(window);
        }

        @Test
        void byState_andByRole() {
            stubCommunity(CommunityKind.GROUP);
            allowList();
            Window<Membership> departed = Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
            Window<Membership> admins = Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
            when(membershipRepository.findByCommunityIdAndEndedAtIsNotNull(
                            COMMUNITY_ID, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(departed);
            when(membershipRepository.findByCommunityIdAndRoleAndEndedAtIsNull(
                            COMMUNITY_ID,
                            MembershipRole.ADMIN,
                            scrollable.position(),
                            scrollable.limit(),
                            scrollable.sort()))
                    .thenReturn(admins);

            assertThat(find(CommunityKind.GROUP, null, MembershipState.ACTIVE)).isSameAs(window);
            assertThat(find(CommunityKind.GROUP, null, MembershipState.DEPARTED))
                    .isSameAs(departed);
            assertThat(find(CommunityKind.GROUP, MembershipRole.ADMIN, MembershipState.ACTIVE))
                    .isSameAs(admins);
        }

        @ParameterizedTest
        @EnumSource(
                value = CommunityKind.class,
                names = {"LEAGUE", "GROUP"})
        void whoMayNotList_getsAnEmptyPage(CommunityKind kind) {
            stubCommunity(kind);

            assertThat(find(kind, null, MembershipState.ACTIVE)).isEmpty();
            assertThat(find(kind, null, MembershipState.DEPARTED)).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(
                value = CommunityKind.class,
                names = {"LEAGUE", "GROUP"})
        void aVisitor_getsAnEmptyPage_andThePolicyIsNotAsked(CommunityKind kind) {
            stubCommunity(kind);

            assertThat(service.findMembers(kind, COMMUNITY_ID, null, MembershipState.ACTIVE, scrollable, null))
                    .isEmpty();
            verifyNoInteractions(permissionContext);
        }

        @Test
        void theAdministratorsOfAnOrganization_areForEverybody_theFormerOnesForNobody() {
            stubCommunity(CommunityKind.ORGANIZATION);

            assertThat(service.findMembers(
                            CommunityKind.ORGANIZATION, COMMUNITY_ID, null, MembershipState.ACTIVE, scrollable, null))
                    .isSameAs(window);
            assertThat(find(CommunityKind.ORGANIZATION, null, MembershipState.DEPARTED))
                    .isEmpty();
        }

        @Test
        void anIdOfAnotherKind_getsAnEmptyPage() {
            stubCommunity(CommunityKind.LEAGUE);
            allowList();

            assertThat(find(CommunityKind.ORGANIZATION, null, MembershipState.ACTIVE))
                    .isEmpty();
            assertThat(find(CommunityKind.GROUP, null, MembershipState.ACTIVE)).isEmpty();
        }

        private void allowList() {
            when(permissionContext.isAllowed(
                            eq(principal), any(PermissionResource.class), eq(PlaygroundResourceAction.LIST)))
                    .thenReturn(true);
        }

        private Window<Membership> find(CommunityKind kind, MembershipRole role, MembershipState state) {
            return service.findMembers(kind, COMMUNITY_ID, role, state, scrollable, principal);
        }
    }

    @Test
    void endAllMemberships_locksEachCommunityOnItsOwn_andAsksNobodyAboutTheLastAdministrator() {
        Community community = stubCommunity(CommunityKind.GROUP);
        Membership membership = stubActive(TARGET_USER_ID, MembershipRole.ADMIN);
        when(membershipRepository.findCommunityIdsByPersonId(3L)).thenReturn(List.of(COMMUNITY_ID));
        when(membershipRepository.findByCommunityIdAndPerson_IdAndEndedAtIsNull(COMMUNITY_ID, 3L))
                .thenReturn(Optional.of(membership));
        stubAdminCount(1);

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
