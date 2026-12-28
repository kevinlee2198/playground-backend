package com.wilton.playground.league.casual.service.impl;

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

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class SeriesAccessTest {

    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private GroupMembershipRepository membershipRepository;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    private SeriesAccess seriesAccess;
    private GameSeries series;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        seriesAccess =
                new SeriesAccess(gameSeriesRepository, permissionContext, membershipRepository, ownerArchiveGate);
        series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.of(GROUP_ID));
        when(gameSeriesRepository.findByIdForUpdate(SERIES_ID)).thenReturn(Optional.of(series));
    }

    private static PlaygroundPrincipal principal() {
        return TestConstants.principal(7L);
    }

    @Nested
    class LockAsMember {

        @Test
        void allowed_locksAndReturnsTheRow_withoutLoadingItFirst() {
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.RSVP)))
                    .thenReturn(true);

            GameSeries locked = seriesAccess.lockAsMember(SERIES_ID, PlaygroundResourceAction.RSVP, principal());

            assertThat(locked).isSameAs(series);
            verify(gameSeriesRepository, never()).findById(any());
            ArgumentCaptor<PermissionResource> resource = ArgumentCaptor.forClass(PermissionResource.class);
            verify(permissionContext).isAllowed(any(), resource.capture(), eq(PlaygroundResourceAction.RSVP));
            assertThat(resource.getValue()
                            .getAttributes()
                            .get("groupId")
                            .getAttributeValue()
                            .toValue()
                            .getStringValue())
                    .isEqualTo("99");
        }

        @Test
        void denied_throwsNotFound_withoutLocking() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);

            assertThatThrownBy(() -> seriesAccess.lockAsMember(SERIES_ID, PlaygroundResourceAction.RSVP, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void missingSeries_throwsNotFound_beforeAnyCerbosCall() {
            when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> seriesAccess.lockAsMember(SERIES_ID, PlaygroundResourceAction.RSVP, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            verify(permissionContext, never()).isAllowed(any(), any(), any());
        }
    }

    @Nested
    class LockAsActiveMember {

        @Test
        void recheckMembershipUnderTheLock_departedIsNotFound() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, 7L))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() ->
                            seriesAccess.lockAsActiveMember(SERIES_ID, PlaygroundResourceAction.RSVP, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            InOrder order = inOrder(gameSeriesRepository, membershipRepository);
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            order.verify(membershipRepository).findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, 7L);
        }

        @Test
        void activeMember_getsTheLockedRow() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, 7L))
                    .thenReturn(Optional.of(new GroupMembership()));

            assertThat(seriesAccess.lockAsActiveMember(SERIES_ID, PlaygroundResourceAction.RSVP, principal()))
                    .isSameAs(series);
        }
    }

    @Nested
    class LockAsMemberOfActiveGroup {

        @Test
        void lockAsMemberOfActiveGroup_authorizesThenLocksTheGroupThenTheSeries() {
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.MATERIALIZE)))
                    .thenReturn(true);

            GameSeries locked = seriesAccess.lockAsMemberOfActiveGroup(
                    SERIES_ID, PlaygroundResourceAction.MATERIALIZE, principal());

            assertThat(locked).isSameAs(series);
            InOrder order = inOrder(permissionContext, ownerArchiveGate, gameSeriesRepository);
            order.verify(permissionContext).isAllowed(any(), any(), eq(PlaygroundResourceAction.MATERIALIZE));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, GROUP_ID);
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
        }

        @Test
        void lockAsMemberOfActiveGroup_nonMember_notFound_noGroupLock() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);

            assertThatThrownBy(() -> seriesAccess.lockAsMemberOfActiveGroup(
                            SERIES_ID, PlaygroundResourceAction.MATERIALIZE, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            verifyNoInteractions(ownerArchiveGate);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void lockAsMemberOfActiveGroup_archivedGroup_throwsGroupArchived_seriesNeverLocked() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);

            assertThatThrownBy(() -> seriesAccess.lockAsMemberOfActiveGroup(
                            SERIES_ID, PlaygroundResourceAction.MATERIALIZE, principal()))
                    .isInstanceOf(GroupArchivedException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void lockAsActiveMemberOfActiveGroup_locksTheGroupBeforeTheSeries_thenRechecksMembership() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, 7L))
                    .thenReturn(Optional.of(new GroupMembership()));

            assertThat(seriesAccess.lockAsActiveMemberOfActiveGroup(
                            SERIES_ID, PlaygroundResourceAction.WITHDRAW_RSVP, principal()))
                    .isSameAs(series);
            InOrder order = inOrder(ownerArchiveGate, gameSeriesRepository, membershipRepository);
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, GROUP_ID);
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            order.verify(membershipRepository).findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, 7L);
        }

        @Test
        void lockAsActiveMemberOfActiveGroup_archivedGroup_throwsGroupArchived_seriesNeverLocked() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);

            assertThatThrownBy(() -> seriesAccess.lockAsActiveMemberOfActiveGroup(
                            SERIES_ID, PlaygroundResourceAction.WITHDRAW_RSVP, principal()))
                    .isInstanceOf(GroupArchivedException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void lockAsMember_takesNoGroupLock() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);

            seriesAccess.lockAsMember(SERIES_ID, PlaygroundResourceAction.RSVP, principal());

            verifyNoInteractions(ownerArchiveGate);
        }
    }

    @Nested
    class LockAsAdminOfActiveGroup {

        @Test
        void nonMember_throwsNotFound() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);

            assertThatThrownBy(() -> seriesAccess.lockAsAdminOfActiveGroup(
                            SERIES_ID, PlaygroundResourceAction.UPDATE, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void memberWithoutAdmin_throwsInsufficientGroupRole() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenReturn(true);

            assertThatThrownBy(() -> seriesAccess.lockAsAdminOfActiveGroup(
                            SERIES_ID, PlaygroundResourceAction.UPDATE, principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
        }

        @Test
        void admin_locksTheGroupThenTheSeries_andGetsTheRow() {
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE)))
                    .thenReturn(true);

            assertThat(seriesAccess.lockAsAdminOfActiveGroup(SERIES_ID, PlaygroundResourceAction.UPDATE, principal()))
                    .isSameAs(series);
            InOrder order = inOrder(ownerArchiveGate, gameSeriesRepository);
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, GROUP_ID);
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            verify(gameSeriesRepository, never()).findById(any());
        }
    }
}
