package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.AthleticProfileVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.AthleticProfileVisibilityRow;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.graphql.data.ArgumentValue;

class UserPreferencesServiceTest {

    private static final Long USER_ID = 123L;

    private UserPreferencesService userPreferencesService;

    @Mock
    private UserPreferencesRepository userPreferencesRepository;

    @Mock
    private FollowRepository followRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private BulkFollowPublisher bulkFollowPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        userPreferencesService = new UserPreferencesService(
                userPreferencesRepository, followRepository, playgroundUserRepository, bulkFollowPublisher);
    }

    private UserPreferences defaultPreferences() {
        UserPreferences preferences = new UserPreferences();
        preferences.setMeasurementUnit(MeasurementUnit.METRIC);
        preferences.setNotificationsEnabled(true);
        preferences.setShowOnlineStatus(true);
        preferences.setShowGameHistory(true);
        preferences.setShowStatistics(true);
        return preferences;
    }

    @Nested
    class GetByUserId {

        @Test
        void returnsPreferencesWhenFound() {
            UserPreferences preferences = defaultPreferences();
            when(userPreferencesRepository.findByPlaygroundUser_Id(USER_ID)).thenReturn(Optional.of(preferences));

            UserPreferences result = userPreferencesService.getByUserId(USER_ID);

            assertThat(result).isSameAs(preferences);
        }

        @Test
        void throwsResourceNotFoundExceptionWhenNotFound() {
            when(userPreferencesRepository.findByPlaygroundUser_Id(USER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> userPreferencesService.getByUserId(USER_ID))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining(String.valueOf(USER_ID));
        }
    }

    @Nested
    class UpdatePreferences {

        @Test
        void appliesOnlyProvidedFields() {
            UserPreferences preferences = defaultPreferences();
            when(userPreferencesRepository.findLockedByPlaygroundUser_Id(USER_ID))
                    .thenReturn(Optional.of(preferences));
            when(userPreferencesRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setMeasurementUnit(ArgumentValue.ofNullable(MeasurementUnit.IMPERIAL));

            UserPreferences result = userPreferencesService.updatePreferences(USER_ID, request);

            assertThat(result.getMeasurementUnit()).isEqualTo(MeasurementUnit.IMPERIAL);
            assertThat(result.isNotificationsEnabled()).isTrue();
            assertThat(result.isShowOnlineStatus()).isTrue();
            assertThat(result.isShowGameHistory()).isTrue();
            assertThat(result.isShowStatistics()).isTrue();
            verify(userPreferencesRepository).save(preferences);
        }

        @Test
        void updatesPreferredSports() {
            UserPreferences preferences = defaultPreferences();
            when(userPreferencesRepository.findLockedByPlaygroundUser_Id(USER_ID))
                    .thenReturn(Optional.of(preferences));
            when(userPreferencesRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            Set<SportType> sports = Set.of(SportType.BASKETBALL, SportType.TENNIS);
            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setPreferredSports(ArgumentValue.ofNullable(sports));

            UserPreferences result = userPreferencesService.updatePreferences(USER_ID, request);

            assertThat(result.getPreferredSports()).containsExactlyInAnyOrder(SportType.BASKETBALL, SportType.TENNIS);
            verify(userPreferencesRepository).save(preferences);
        }

        @Test
        void throwsResourceNotFoundExceptionWhenNotFound() {
            when(userPreferencesRepository.findLockedByPlaygroundUser_Id(USER_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(
                            () -> userPreferencesService.updatePreferences(USER_ID, new UpdateUserPreferencesRequest()))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining(String.valueOf(USER_ID));
        }

        @Test
        void callsBulkApproveWhenVisibilityChangesFromPrivateToPublic() {
            UserPreferences preferences = defaultPreferences();
            preferences.setProfileVisibility(ProfileVisibility.PRIVATE);
            when(userPreferencesRepository.findLockedByPlaygroundUser_Id(USER_ID))
                    .thenReturn(Optional.of(preferences));
            when(userPreferencesRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setProfileVisibility(ArgumentValue.ofNullable(ProfileVisibility.PUBLIC));

            userPreferencesService.updatePreferences(USER_ID, request);

            verify(bulkFollowPublisher).acceptAllFollowRequests(USER_ID);
        }

        @Test
        void doesNotCallBulkApproveWhenVisibilityRemainsPublic() {
            UserPreferences preferences = defaultPreferences();
            preferences.setProfileVisibility(ProfileVisibility.PUBLIC);
            when(userPreferencesRepository.findLockedByPlaygroundUser_Id(USER_ID))
                    .thenReturn(Optional.of(preferences));
            when(userPreferencesRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setProfileVisibility(ArgumentValue.ofNullable(ProfileVisibility.PUBLIC));

            userPreferencesService.updatePreferences(USER_ID, request);

            verify(bulkFollowPublisher, never()).acceptAllFollowRequests(any());
        }
    }

    @Nested
    class FilterProfileVisible {

        private static final Long VIEWER = 1L;
        private static final Long NON_FOLLOWER = 2L;
        private static final Long PUBLIC_PROFILE = 10L;
        private static final Long PRIVATE_PROFILE = 11L;
        private static final Long NO_ROW = 12L;

        private UserPreferences prefs(Long userId, ProfileVisibility visibility) {
            UserPreferences prefs = defaultPreferences();
            prefs.setPlaygroundUser(TestConstants.playgroundUser(userId, "sub-" + userId));
            prefs.setProfileVisibility(visibility);
            return prefs;
        }

        private void stubPrefs(UserPreferences... prefs) {
            when(userPreferencesRepository.findByPlaygroundUser_IdIn(any())).thenReturn(List.of(prefs));
        }

        private void stubViewerFollows(Long... followingIds) {
            List<Follow> follows = Arrays.stream(followingIds)
                    .map(followingId -> {
                        Follow follow = new Follow();
                        follow.setFollower(TestConstants.playgroundUser(VIEWER, "sub-" + VIEWER));
                        follow.setFollowing(TestConstants.playgroundUser(followingId, "sub-" + followingId));
                        return follow;
                    })
                    .toList();
            when(followRepository.findByFollower_IdAndFollowing_IdIn(eq(VIEWER), any()))
                    .thenReturn(follows);
        }

        private Set<Long> visibleTo(PlaygroundPrincipal viewer, Long... userIds) {
            return userPreferencesService.filterProfileVisible(Set.of(userIds), viewer);
        }

        @Test
        void emptyInput_returnsEmpty_runsNoQuery() {
            assertThat(visibleTo(TestConstants.principal(VIEWER))).isEmpty();
            verifyNoInteractions(userPreferencesRepository, followRepository);
        }

        @Test
        void self_isVisible_evenPrivate_runsNoQuery() {
            stubPrefs(prefs(VIEWER, ProfileVisibility.PRIVATE));

            assertThat(visibleTo(TestConstants.principal(VIEWER), VIEWER)).containsExactly(VIEWER);
            verifyNoInteractions(userPreferencesRepository, followRepository);
        }

        @Test
        void anonymousPrincipal_isNotSelf_forTheAnonymousId() {
            Long anonymousId = SecurityUtil.getAnonymousUser().id();
            stubPrefs(prefs(anonymousId, ProfileVisibility.PRIVATE));

            assertThat(visibleTo(SecurityUtil.getAnonymousUser(), anonymousId)).isEmpty();
            verifyNoInteractions(followRepository);
        }

        @Test
        void publicProfile_isVisible_toNullViewerAnonymousAndAViewer_runsNoFollowQuery() {
            stubPrefs(prefs(PUBLIC_PROFILE, ProfileVisibility.PUBLIC));

            assertThat(visibleTo(null, PUBLIC_PROFILE)).containsExactly(PUBLIC_PROFILE);
            assertThat(visibleTo(SecurityUtil.getAnonymousUser(), PUBLIC_PROFILE))
                    .containsExactly(PUBLIC_PROFILE);
            assertThat(visibleTo(TestConstants.principal(VIEWER), PUBLIC_PROFILE))
                    .containsExactly(PUBLIC_PROFILE);
            verifyNoInteractions(followRepository);
        }

        @Test
        void missingRow_isVisible_toAViewerAndToAnonymous() {
            stubPrefs();

            assertThat(visibleTo(TestConstants.principal(VIEWER), NO_ROW)).containsExactly(NO_ROW);
            assertThat(visibleTo(null, NO_ROW)).containsExactly(NO_ROW);
        }

        @Test
        void privateProfile_visibleToFollower_hiddenFromNonFollower() {
            stubPrefs(prefs(PRIVATE_PROFILE, ProfileVisibility.PRIVATE));
            stubViewerFollows(PRIVATE_PROFILE);

            assertThat(visibleTo(TestConstants.principal(VIEWER), PRIVATE_PROFILE))
                    .containsExactly(PRIVATE_PROFILE);
            assertThat(visibleTo(TestConstants.principal(NON_FOLLOWER), PRIVATE_PROFILE))
                    .isEmpty();
        }

        @Test
        void privateProfile_hiddenFromNullViewerAndAnonymous_runsNoFollowQuery() {
            stubPrefs(prefs(PRIVATE_PROFILE, ProfileVisibility.PRIVATE));

            assertThat(visibleTo(null, PRIVATE_PROFILE)).isEmpty();
            assertThat(visibleTo(SecurityUtil.getAnonymousUser(), PRIVATE_PROFILE))
                    .isEmpty();
            verifyNoInteractions(followRepository);
        }

        @Test
        void mixedBatch_oneQueryEach_followQueryOverOnlyThePrivateIds() {
            stubPrefs(
                    prefs(PUBLIC_PROFILE, ProfileVisibility.PUBLIC), prefs(PRIVATE_PROFILE, ProfileVisibility.PRIVATE));
            stubViewerFollows(PRIVATE_PROFILE);

            Set<Long> result =
                    visibleTo(TestConstants.principal(VIEWER), VIEWER, PUBLIC_PROFILE, PRIVATE_PROFILE, NO_ROW);

            assertThat(result).containsExactlyInAnyOrder(VIEWER, PUBLIC_PROFILE, PRIVATE_PROFILE, NO_ROW);
            verify(userPreferencesRepository)
                    .findByPlaygroundUser_IdIn(Set.of(PUBLIC_PROFILE, PRIVATE_PROFILE, NO_ROW));
            verify(followRepository).findByFollower_IdAndFollowing_IdIn(VIEWER, Set.of(PRIVATE_PROFILE));
            verifyNoMoreInteractions(userPreferencesRepository, followRepository);
        }
    }

    @Nested
    class FilterGameHistoryVisible {

        private static final Long VIEWER = 1L;
        private static final Long NON_FOLLOWER = 2L;
        private static final Long PUBLIC_ON = 10L;
        private static final Long PUBLIC_OFF = 11L;
        private static final Long PRIVATE_ON = 12L;
        private static final Long PRIVATE_OFF = 13L;
        private static final Long NO_ROW = 14L;

        private UserPreferences prefs(Long userId, ProfileVisibility visibility, boolean showGameHistory) {
            UserPreferences prefs = defaultPreferences();
            prefs.setPlaygroundUser(TestConstants.playgroundUser(userId, "sub-" + userId));
            prefs.setProfileVisibility(visibility);
            prefs.setShowGameHistory(showGameHistory);
            return prefs;
        }

        private void stubPrefs(UserPreferences... prefs) {
            when(userPreferencesRepository.findByPlaygroundUser_IdIn(any())).thenReturn(List.of(prefs));
        }

        private void stubViewerFollows(Long... followingIds) {
            List<Follow> follows = Arrays.stream(followingIds)
                    .map(followingId -> {
                        Follow follow = new Follow();
                        follow.setFollower(TestConstants.playgroundUser(VIEWER, "sub-" + VIEWER));
                        follow.setFollowing(TestConstants.playgroundUser(followingId, "sub-" + followingId));
                        return follow;
                    })
                    .toList();
            when(followRepository.findByFollower_IdAndFollowing_IdIn(eq(VIEWER), any()))
                    .thenReturn(follows);
        }

        private Set<Long> visibleTo(PlaygroundPrincipal viewer, Long... userIds) {
            return userPreferencesService.filterGameHistoryVisible(Set.of(userIds), viewer);
        }

        @Test
        void emptyInput_returnsEmpty_runsNoQuery() {
            assertThat(visibleTo(TestConstants.principal(VIEWER))).isEmpty();
            verifyNoInteractions(userPreferencesRepository, followRepository);
        }

        @Test
        void self_isVisible_evenPrivateWithHistoryOff_runsNoQuery() {
            stubPrefs(prefs(VIEWER, ProfileVisibility.PRIVATE, false));

            assertThat(visibleTo(TestConstants.principal(VIEWER), VIEWER)).containsExactly(VIEWER);
            verifyNoInteractions(userPreferencesRepository, followRepository);
        }

        @Test
        void missingRow_isVisible_toAViewerAndToAnonymous() {
            stubPrefs();

            assertThat(visibleTo(TestConstants.principal(VIEWER), NO_ROW)).containsExactly(NO_ROW);
            assertThat(visibleTo(null, NO_ROW)).containsExactly(NO_ROW);
        }

        @Test
        void historyOff_publicProfile_isHidden_fromOthersAndAnonymous() {
            stubPrefs(prefs(PUBLIC_OFF, ProfileVisibility.PUBLIC, false));

            assertThat(visibleTo(TestConstants.principal(VIEWER), PUBLIC_OFF)).isEmpty();
            assertThat(visibleTo(null, PUBLIC_OFF)).isEmpty();
            assertThat(visibleTo(SecurityUtil.getAnonymousUser(), PUBLIC_OFF)).isEmpty();
        }

        @Test
        void historyOff_privateProfile_isHidden_fromAFollower() {
            stubPrefs(prefs(PRIVATE_OFF, ProfileVisibility.PRIVATE, false));
            stubViewerFollows(PRIVATE_OFF);

            assertThat(visibleTo(TestConstants.principal(VIEWER), PRIVATE_OFF)).isEmpty();
            verify(followRepository, never()).findByFollower_IdAndFollowing_IdIn(any(), any());
        }

        @Test
        void publicHistoryOn_isVisible_toNullViewer_andToAnonymousPrincipal() {
            stubPrefs(prefs(PUBLIC_ON, ProfileVisibility.PUBLIC, true));

            assertThat(visibleTo(null, PUBLIC_ON)).containsExactly(PUBLIC_ON);
            assertThat(visibleTo(SecurityUtil.getAnonymousUser(), PUBLIC_ON)).containsExactly(PUBLIC_ON);
        }

        @Test
        void privateHistoryOn_visibleToFollower_hiddenFromNonFollower() {
            stubPrefs(prefs(PRIVATE_ON, ProfileVisibility.PRIVATE, true));
            stubViewerFollows(PRIVATE_ON);

            assertThat(visibleTo(TestConstants.principal(VIEWER), PRIVATE_ON)).containsExactly(PRIVATE_ON);
            assertThat(visibleTo(TestConstants.principal(NON_FOLLOWER), PRIVATE_ON))
                    .isEmpty();
        }

        @Test
        void privateHistoryOn_anonymous_isHidden_runsNoFollowQuery() {
            stubPrefs(prefs(PRIVATE_ON, ProfileVisibility.PRIVATE, true));

            assertThat(visibleTo(null, PRIVATE_ON)).isEmpty();
            assertThat(visibleTo(SecurityUtil.getAnonymousUser(), PRIVATE_ON)).isEmpty();
            verify(followRepository, never()).findByFollower_IdAndFollowing_IdIn(any(), any());
        }

        @Test
        void mixedBatch_oneFollowQuery_overOnlyThePrivateHistoryOnIds() {
            stubPrefs(
                    prefs(PUBLIC_ON, ProfileVisibility.PUBLIC, true),
                    prefs(PUBLIC_OFF, ProfileVisibility.PUBLIC, false),
                    prefs(PRIVATE_ON, ProfileVisibility.PRIVATE, true),
                    prefs(PRIVATE_OFF, ProfileVisibility.PRIVATE, false));
            stubViewerFollows(PRIVATE_ON);

            Set<Long> result = visibleTo(
                    TestConstants.principal(VIEWER), VIEWER, PUBLIC_ON, PUBLIC_OFF, PRIVATE_ON, PRIVATE_OFF, NO_ROW);

            assertThat(result).containsExactlyInAnyOrder(VIEWER, PUBLIC_ON, PRIVATE_ON, NO_ROW);
            verify(followRepository).findByFollower_IdAndFollowing_IdIn(VIEWER, Set.of(PRIVATE_ON));
            verifyNoMoreInteractions(followRepository);
        }
    }

    @Nested
    class FilterAthleticProfileVisible {

        private static final Long VIEWER = 1L;
        private static final Long ATHLETIC_PUBLIC = 10L;
        private static final Long ATHLETIC_PUBLIC_PRIVATE_PROFILE = 11L;
        private static final Long FOLLOWERS_ONLY = 12L;
        private static final Long ATHLETIC_PRIVATE = 13L;
        private static final Long NO_PREFERENCES_ROW = 14L;
        private static final Long NULL_VISIBILITY = 15L;
        private static final Long UNKNOWN_USER = 16L;

        private record Row(Long getId, AthleticProfileVisibility getAthleticProfileVisibility)
                implements AthleticProfileVisibilityRow {}

        private void stubAthletic(Row... rows) {
            when(playgroundUserRepository.findAthleticProfileVisibilityByIdIn(any()))
                    .thenReturn(List.of(rows));
        }

        private void stubProfiles(Long publicProfile, Long privateProfile) {
            List<UserPreferences> rows = Arrays.asList(
                    profilePrefs(publicProfile, ProfileVisibility.PUBLIC),
                    profilePrefs(privateProfile, ProfileVisibility.PRIVATE));
            when(userPreferencesRepository.findByPlaygroundUser_IdIn(any())).thenReturn(rows);
        }

        private UserPreferences profilePrefs(Long userId, ProfileVisibility visibility) {
            UserPreferences prefs = defaultPreferences();
            prefs.setPlaygroundUser(TestConstants.playgroundUser(userId, "sub-" + userId));
            prefs.setProfileVisibility(visibility);
            return prefs;
        }

        private void stubViewerFollows(Long... followingIds) {
            List<Follow> follows = Arrays.stream(followingIds)
                    .map(followingId -> {
                        Follow follow = new Follow();
                        follow.setFollower(TestConstants.playgroundUser(VIEWER, "sub-" + VIEWER));
                        follow.setFollowing(TestConstants.playgroundUser(followingId, "sub-" + followingId));
                        return follow;
                    })
                    .toList();
            when(followRepository.findByFollower_IdAndFollowing_IdIn(eq(VIEWER), any()))
                    .thenReturn(follows);
        }

        private Set<Long> visibleTo(PlaygroundPrincipal viewer, Long... userIds) {
            return userPreferencesService.filterAthleticProfileVisible(Set.of(userIds), viewer);
        }

        @Test
        void emptyInput_returnsEmpty_runsNoQuery() {
            assertThat(visibleTo(TestConstants.principal(VIEWER))).isEmpty();
            verifyNoInteractions(playgroundUserRepository, userPreferencesRepository, followRepository);
        }

        @Test
        void self_isVisible_runsNoQuery() {
            stubAthletic(new Row(VIEWER, AthleticProfileVisibility.PRIVATE));

            assertThat(visibleTo(TestConstants.principal(VIEWER), VIEWER)).containsExactly(VIEWER);
            verifyNoInteractions(playgroundUserRepository, userPreferencesRepository, followRepository);
        }

        @Test
        void anonymousPrincipal_isNotSelf_forTheAnonymousId() {
            Long anonymousId = SecurityUtil.getAnonymousUser().id();
            stubAthletic(new Row(anonymousId, AthleticProfileVisibility.PRIVATE));

            assertThat(visibleTo(SecurityUtil.getAnonymousUser(), anonymousId)).isEmpty();
        }

        @Test
        void signedOut_seesOnlyAthleticPublicWithAVisibleProfile_runsNoFollowQuery() {
            stubAthletic(
                    new Row(ATHLETIC_PUBLIC, AthleticProfileVisibility.PUBLIC),
                    new Row(ATHLETIC_PUBLIC_PRIVATE_PROFILE, AthleticProfileVisibility.PUBLIC),
                    new Row(FOLLOWERS_ONLY, AthleticProfileVisibility.FOLLOWERS_ONLY),
                    new Row(ATHLETIC_PRIVATE, AthleticProfileVisibility.PRIVATE));
            stubProfiles(ATHLETIC_PUBLIC, ATHLETIC_PUBLIC_PRIVATE_PROFILE);

            Long[] all = {ATHLETIC_PUBLIC, ATHLETIC_PUBLIC_PRIVATE_PROFILE, FOLLOWERS_ONLY, ATHLETIC_PRIVATE};
            assertThat(visibleTo(null, all)).containsExactly(ATHLETIC_PUBLIC);
            assertThat(visibleTo(SecurityUtil.getAnonymousUser(), all)).containsExactly(ATHLETIC_PUBLIC);
            verifyNoInteractions(followRepository);
        }

        @Test
        void athleticPrivate_isHiddenFromAFollower_runsNoPreferencesOrFollowQuery() {
            stubAthletic(new Row(ATHLETIC_PRIVATE, AthleticProfileVisibility.PRIVATE));
            stubViewerFollows(ATHLETIC_PRIVATE);

            assertThat(visibleTo(TestConstants.principal(VIEWER), ATHLETIC_PRIVATE))
                    .isEmpty();
            verifyNoInteractions(userPreferencesRepository, followRepository);
        }

        @Test
        void followersOnly_visibleToAFollower_hiddenFromOthers_runsNoPreferencesQuery() {
            stubAthletic(new Row(FOLLOWERS_ONLY, AthleticProfileVisibility.FOLLOWERS_ONLY));
            stubViewerFollows(FOLLOWERS_ONLY);

            assertThat(visibleTo(TestConstants.principal(VIEWER), FOLLOWERS_ONLY))
                    .containsExactly(FOLLOWERS_ONLY);
            assertThat(visibleTo(TestConstants.principal(2L), FOLLOWERS_ONLY)).isEmpty();
            verifyNoInteractions(userPreferencesRepository);
        }

        @Test
        void athleticPublic_publicProfile_isVisible_runsNoFollowQuery() {
            stubAthletic(new Row(ATHLETIC_PUBLIC, AthleticProfileVisibility.PUBLIC));
            stubProfiles(ATHLETIC_PUBLIC, ATHLETIC_PUBLIC_PRIVATE_PROFILE);

            assertThat(visibleTo(TestConstants.principal(VIEWER), ATHLETIC_PUBLIC))
                    .containsExactly(ATHLETIC_PUBLIC);
            verifyNoInteractions(followRepository);
        }

        @Test
        void athleticPublic_privateProfile_visibleToAFollower_hiddenFromOthers() {
            stubAthletic(new Row(ATHLETIC_PUBLIC_PRIVATE_PROFILE, AthleticProfileVisibility.PUBLIC));
            stubProfiles(ATHLETIC_PUBLIC, ATHLETIC_PUBLIC_PRIVATE_PROFILE);
            stubViewerFollows(ATHLETIC_PUBLIC_PRIVATE_PROFILE);

            assertThat(visibleTo(TestConstants.principal(VIEWER), ATHLETIC_PUBLIC_PRIVATE_PROFILE))
                    .containsExactly(ATHLETIC_PUBLIC_PRIVATE_PROFILE);
            assertThat(visibleTo(TestConstants.principal(2L), ATHLETIC_PUBLIC_PRIVATE_PROFILE))
                    .isEmpty();
        }

        @Test
        void athleticPublic_noPreferencesRow_isVisible() {
            stubAthletic(new Row(NO_PREFERENCES_ROW, AthleticProfileVisibility.PUBLIC));
            when(userPreferencesRepository.findByPlaygroundUser_IdIn(any())).thenReturn(List.of());

            assertThat(visibleTo(null, NO_PREFERENCES_ROW)).containsExactly(NO_PREFERENCES_ROW);
            assertThat(visibleTo(TestConstants.principal(VIEWER), NO_PREFERENCES_ROW))
                    .containsExactly(NO_PREFERENCES_ROW);
        }

        @Test
        void nullVisibilityAndUnknownUser_areHidden_evenFromAFollower() {
            stubAthletic(new Row(NULL_VISIBILITY, null));
            stubViewerFollows(NULL_VISIBILITY, UNKNOWN_USER);

            assertThat(visibleTo(TestConstants.principal(VIEWER), NULL_VISIBILITY, UNKNOWN_USER))
                    .isEmpty();
        }

        @Test
        void mixedBatch_oneQueryEach_followQueryOverOnlyTheIdsThatNeedIt() {
            stubAthletic(
                    new Row(ATHLETIC_PUBLIC, AthleticProfileVisibility.PUBLIC),
                    new Row(ATHLETIC_PUBLIC_PRIVATE_PROFILE, AthleticProfileVisibility.PUBLIC),
                    new Row(FOLLOWERS_ONLY, AthleticProfileVisibility.FOLLOWERS_ONLY),
                    new Row(ATHLETIC_PRIVATE, AthleticProfileVisibility.PRIVATE));
            stubProfiles(ATHLETIC_PUBLIC, ATHLETIC_PUBLIC_PRIVATE_PROFILE);
            stubViewerFollows(ATHLETIC_PUBLIC_PRIVATE_PROFILE, FOLLOWERS_ONLY);

            Set<Long> result = visibleTo(
                    TestConstants.principal(VIEWER),
                    VIEWER,
                    ATHLETIC_PUBLIC,
                    ATHLETIC_PUBLIC_PRIVATE_PROFILE,
                    FOLLOWERS_ONLY,
                    ATHLETIC_PRIVATE);

            assertThat(result)
                    .containsExactlyInAnyOrder(
                            VIEWER, ATHLETIC_PUBLIC, ATHLETIC_PUBLIC_PRIVATE_PROFILE, FOLLOWERS_ONLY);
            verify(playgroundUserRepository)
                    .findAthleticProfileVisibilityByIdIn(
                            Set.of(ATHLETIC_PUBLIC, ATHLETIC_PUBLIC_PRIVATE_PROFILE, FOLLOWERS_ONLY, ATHLETIC_PRIVATE));
            verify(userPreferencesRepository)
                    .findByPlaygroundUser_IdIn(Set.of(ATHLETIC_PUBLIC, ATHLETIC_PUBLIC_PRIVATE_PROFILE));
            verify(followRepository)
                    .findByFollower_IdAndFollowing_IdIn(
                            VIEWER, Set.of(ATHLETIC_PUBLIC_PRIVATE_PROFILE, FOLLOWERS_ONLY));
            verifyNoMoreInteractions(playgroundUserRepository, userPreferencesRepository, followRepository);
        }
    }
}
