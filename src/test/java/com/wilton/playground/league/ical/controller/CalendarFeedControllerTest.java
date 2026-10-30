package com.wilton.playground.league.ical.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.ical.config.ApiBaseUrlProperties;
import com.wilton.playground.league.ical.config.IcalProperties;
import com.wilton.playground.league.ical.controller.dto.CalendarFeedGraphQLDto;
import com.wilton.playground.league.ical.service.IcalFeedTokenCodec;
import com.wilton.playground.league.ical.service.IcalUrlBuilder;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class CalendarFeedControllerTest {

    private static final String BASE = "https://api.playground.test";
    private static final Long VIEWER_ID = 42L;
    private static final Long ORG_ID = 5L;
    private static final String ICAL_TOKEN = "ical-secret";

    @Mock
    private LeagueService leagueService;

    @Mock
    private OrganizationService organizationService;

    @Mock
    private GroupMembershipService groupMembershipService;

    @Mock
    private UserIcalTokenService userIcalTokenService;

    private final IcalFeedTokenCodec codec =
            new IcalFeedTokenCodec(new IcalProperties(Map.of("v1", "0123456789abcdef0123456789abcdef")));

    private CalendarFeedController controller;

    private final PlaygroundPrincipal viewer = TestConstants.principal(VIEWER_ID);

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        IcalUrlBuilder urlBuilder = new IcalUrlBuilder(new ApiBaseUrlProperties(URI.create(BASE)));
        controller = new CalendarFeedController(
                leagueService, organizationService, groupMembershipService, userIcalTokenService, codec, urlBuilder);
        Organization org = new Organization();
        org.setId(ORG_ID);
        org.setSlug("acme");
        when(organizationService.findAllByIds(anyCollection())).thenReturn(List.of(org));
        when(userIcalTokenService.findIcalToken(VIEWER_ID)).thenReturn(Optional.of(ICAL_TOKEN));
    }

    private static LeagueGraphQLDto league(Long id, String slug, LeagueVisibility visibility) {
        LeagueGraphQLDto dto = new LeagueGraphQLDto();
        dto.setId(id);
        dto.setOrganizationId(ORG_ID);
        dto.setSlug(slug);
        dto.setVisibility(visibility);
        return dto;
    }

    private static GroupGraphQLDto group(Long id, String slug) {
        GroupGraphQLDto dto = new GroupGraphQLDto();
        dto.setId(id);
        dto.setSlug(slug);
        return dto;
    }

    private static String tokenOf(String url) {
        return url.substring(url.indexOf("?token=") + "?token=".length());
    }

    @Nested
    class LeagueFeed {

        private final LeagueGraphQLDto publicLeague = league(1L, "spring", LeagueVisibility.PUBLIC);
        private final LeagueGraphQLDto unlistedLeague = league(2L, "secret", LeagueVisibility.UNLISTED);
        private final LeagueGraphQLDto otherUnlisted = league(3L, "hidden", LeagueVisibility.UNLISTED);

        @Test
        void publicReadable_tokenlessWithoutTouchingTheIcalToken() {
            when(leagueService.readableLeagueIds(Set.of(1L), viewer)).thenReturn(Set.of(1L));

            Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> result =
                    controller.leagueCalendarFeed(List.of(publicLeague), viewer);

            assertThat(result)
                    .containsEntry(
                            publicLeague, new CalendarFeedGraphQLDto(BASE + "/ical/league/acme/spring.ics", false));
            verifyNoInteractions(userIcalTokenService);
        }

        @Test
        void nullPrincipal_checkedThroughReadableLeagueIds_publicGetsTokenlessUrl() {
            when(leagueService.readableLeagueIds(Set.of(1L), null)).thenReturn(Set.of(1L));

            Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> result =
                    controller.leagueCalendarFeed(List.of(publicLeague), null);

            assertThat(result.get(publicLeague))
                    .isEqualTo(new CalendarFeedGraphQLDto(BASE + "/ical/league/acme/spring.ics", false));
        }

        @Test
        void unlistedReadable_personalUrlsShareOneIcalTokenLookupPerBatch() {
            when(leagueService.readableLeagueIds(Set.of(2L, 3L), viewer)).thenReturn(Set.of(2L, 3L));

            Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> result =
                    controller.leagueCalendarFeed(List.of(unlistedLeague, otherUnlisted), viewer);

            CalendarFeedGraphQLDto feed = result.get(unlistedLeague);
            assertThat(feed.isPersonal()).isTrue();
            assertThat(feed.url()).startsWith(BASE + "/ical/league/acme/secret.ics?token=v1.42.");
            assertThat(codec.verify(tokenOf(feed.url()), VIEWER_ID, OwnerType.LEAGUE, 2L, ICAL_TOKEN))
                    .isTrue();
            assertThat(codec.verify(
                            tokenOf(result.get(otherUnlisted).url()), VIEWER_ID, OwnerType.LEAGUE, 3L, ICAL_TOKEN))
                    .isTrue();
            verify(userIcalTokenService, times(1)).findIcalToken(VIEWER_ID);
            verify(userIcalTokenService, never()).getOrCreateIcalToken(anyLong());
        }

        @Test
        void noStoredIcalToken_createsItOncePerBatch() {
            when(userIcalTokenService.findIcalToken(VIEWER_ID)).thenReturn(Optional.empty());
            when(userIcalTokenService.getOrCreateIcalToken(VIEWER_ID)).thenReturn(ICAL_TOKEN);
            when(leagueService.readableLeagueIds(Set.of(2L, 3L), viewer)).thenReturn(Set.of(2L, 3L));

            Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> result =
                    controller.leagueCalendarFeed(List.of(unlistedLeague, otherUnlisted), viewer);

            assertThat(result.get(unlistedLeague).isPersonal()).isTrue();
            assertThat(result.get(otherUnlisted).isPersonal()).isTrue();
            InOrder inOrder = inOrder(userIcalTokenService);
            inOrder.verify(userIcalTokenService, times(1)).findIcalToken(VIEWER_ID);
            inOrder.verify(userIcalTokenService, times(1)).getOrCreateIcalToken(VIEWER_ID);
            inOrder.verifyNoMoreInteractions();
        }

        @Test
        void notReadable_isNull() {
            when(leagueService.readableLeagueIds(Set.of(1L, 2L), viewer)).thenReturn(Set.of());

            Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> result =
                    controller.leagueCalendarFeed(List.of(publicLeague, unlistedLeague), viewer);

            assertThat(result).containsKeys(publicLeague, unlistedLeague);
            assertThat(result.get(publicLeague)).isNull();
            assertThat(result.get(unlistedLeague)).isNull();
            verifyNoInteractions(userIcalTokenService);
        }

        @Test
        void anonymousPrincipal_neverGetsAPersonalUrl_evenIfUnlistedWereReadable() {
            PlaygroundPrincipal anonymous = SecurityUtil.getAnonymousUser();
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of(1L, 2L));

            Map<LeagueGraphQLDto, CalendarFeedGraphQLDto> result =
                    controller.leagueCalendarFeed(List.of(publicLeague, unlistedLeague), anonymous);

            assertThat(result.get(publicLeague).isPersonal()).isFalse();
            assertThat(result).containsKey(unlistedLeague);
            assertThat(result.get(unlistedLeague)).isNull();
            verifyNoInteractions(userIcalTokenService);
        }
    }

    @Nested
    class GroupFeed {

        private final GroupGraphQLDto sundayHoops = group(10L, "sunday-hoops");

        @Test
        void activeMembership_personalUrl() {
            when(groupMembershipService.findActiveForUserByGroups(Set.of(10L), VIEWER_ID))
                    .thenReturn(Map.of(10L, new GroupMembership()));

            CalendarFeedGraphQLDto feed =
                    controller.groupCalendarFeed(List.of(sundayHoops), viewer).get(sundayHoops);

            assertThat(feed.isPersonal()).isTrue();
            assertThat(feed.url()).startsWith(BASE + "/ical/group/sunday-hoops.ics?token=v1.42.");
            assertThat(codec.verify(tokenOf(feed.url()), VIEWER_ID, OwnerType.GROUP, 10L, ICAL_TOKEN))
                    .isTrue();
        }

        @Test
        void groupFeed_noActiveMembership_isNull() {
            when(groupMembershipService.findActiveForUserByGroups(Set.of(10L), VIEWER_ID))
                    .thenReturn(Map.of());

            Map<GroupGraphQLDto, CalendarFeedGraphQLDto> result =
                    controller.groupCalendarFeed(List.of(sundayHoops), viewer);

            assertThat(result).containsKey(sundayHoops);
            assertThat(result.get(sundayHoops)).isNull();
            verifyNoInteractions(userIcalTokenService);
        }

        @Test
        void anonymous_isNull() {
            for (PlaygroundPrincipal anonymous : new PlaygroundPrincipal[] {null, SecurityUtil.getAnonymousUser()}) {
                Map<GroupGraphQLDto, CalendarFeedGraphQLDto> result =
                        controller.groupCalendarFeed(List.of(sundayHoops), anonymous);

                assertThat(result).containsKey(sundayHoops);
                assertThat(result.get(sundayHoops)).isNull();
            }
            verifyNoInteractions(groupMembershipService, userIcalTokenService);
        }
    }
}
