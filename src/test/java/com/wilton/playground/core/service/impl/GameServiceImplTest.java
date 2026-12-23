package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.parentLock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.description;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.google.protobuf.Value;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.SqlAttributeMapping;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlFragmentFactory;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.UserPreferencesService;
import dev.cerbos.api.v1.engine.Engine;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;

class GameServiceImplTest {
    private GameService gameService;

    @Mock
    private EntityManager entityManager;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private LocationService locationService;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameMemberRepository gameMemberRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private GameParticipantUserIdResolver gameParticipantUserIdResolver;

    @Mock
    private GameInviteeResolver gameInviteeResolver;

    @Mock
    private PlanResourcesResult plan;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private UserPreferencesService userPreferencesService;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @Mock
    private GameInvitationRepository gameInvitationRepository;

    @Mock
    private GameMediaRepository gameMediaRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(gameWriteGate.lockParentsOf(anyCollection()))
                .thenAnswer(inv -> GameParentLocks.writable(inv.getArgument(0)));
        gameService = new GameServiceImpl(
                entityManager,
                gameRepository,
                permissionService,
                locationService,
                gameMetadataService,
                gameOwnershipResolver,
                gameMemberRepository,
                playgroundUserRepository,
                gameParticipantUserIdResolver,
                gameInviteeResolver,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                gameWriteGate,
                userPreferencesService,
                gameEventPublisher,
                teamInstanceRepository,
                individualParticipantRepository,
                gameInvitationRepository,
                gameMediaRepository);

        when(gameParticipantUserIdResolver.resolveParticipantUserIds(any())).thenReturn(Set.of());
        when(gameInviteeResolver.resolve(any())).thenReturn(new GameInviteeResolver.GameInvitees(List.of(), List.of()));
    }

    @Nested
    class GetGames {

        @Test
        void alwaysDenied_returnsEmptyWindow() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();

            Window<GameSearchResult> result =
                    gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            assertTrue(result.getContent().isEmpty());
        }

        @Test
        void blockedUserContext_isCalledWithPrincipalId() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();

            gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            verify(blockedUserContext, atLeastOnce()).getBlockedUserIds();
        }

        @Test
        void viewerUserId_isSetWhenMyGamesIsTrue() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setMyGames(true);

            gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            assertEquals(1L, request.getViewerUserId());
        }

        @Test
        void viewerUserId_isSetForAnyPrincipal_withoutFlags() {
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());
            QueryGameRequest request = new QueryGameRequest();

            gameService.getGames(
                    request,
                    List.of(),
                    ScrollSubrange.create(null, 10, true),
                    TestConstants.principal(1L),
                    blockedUserContext);

            assertThat(request.getViewerUserId()).isEqualTo(1L);
        }

        @Test
        void viewerUserId_isNotSetForNullPrincipal() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setMyGames(true);

            gameService.getGames(request, List.of(), subrange, null, blockedUserContext);

            assertNull(request.getViewerUserId());
        }

        @Test
        void userIdFilter_hidden_returnsEmpty_withoutPlanningOrQuerying() {
            when(userPreferencesService.filterGameHistoryVisible(Set.of(7L), TestConstants.principal(1L)))
                    .thenReturn(Set.of());
            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);

            Window<GameSearchResult> result =
                    gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            assertThat(result.getContent()).isEmpty();
            assertThat(result.hasNext()).isFalse();
            verifyNoInteractions(permissionService, entityManager);
        }

        @Test
        void userIdFilter_visible_proceedsToThePlan() {
            when(userPreferencesService.filterGameHistoryVisible(Set.of(7L), TestConstants.principal(1L)))
                    .thenReturn(Set.of(7L));
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);

            gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            verify(permissionService).planResources(any(PermissionPrincipal.class), any(), any());
        }

        @Test
        void userIdFilter_anonymous_passesTheNullPrincipal() {
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);

            gameService.getGames(request, List.of(), ScrollSubrange.create(null, 10, true), null, null);

            verify(userPreferencesService).filterGameHistoryVisible(Set.of(7L), null);
        }

        @Test
        void noUserIdFilter_neverReadsPreferences() {
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setMyGames(true);

            gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            verifyNoInteractions(userPreferencesService);
        }

        @Test
        void userIdListForASignedInViewer_isLinkScoped_usesTheLinkedMap() {
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);
            when(userPreferencesService.filterGameHistoryVisible(Set.of(7L), TestConstants.principal(1L)))
                    .thenReturn(Set.of(7L));
            stubLinkAccessPlan();
            ArgumentCaptor<String> sql = stubNativeQuery();

            boolean linkScoped = gameService.isLinkScoped(request, TestConstants.principal(1L));
            gameService.getGames(
                    request,
                    List.of(),
                    ScrollSubrange.create(null, 10, true),
                    TestConstants.principal(1L),
                    blockedUserContext);

            assertThat(linkScoped).isTrue();
            assertThat(sql.getValue()).contains("\nAND TRUE").doesNotContain("FALSE");
        }

        @Test
        void anonymousUserIdList_nullPrincipal_isNotLinkScoped() {
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);
            when(userPreferencesService.filterGameHistoryVisible(Set.of(7L), null))
                    .thenReturn(Set.of(7L));
            stubLinkAccessPlan();
            ArgumentCaptor<String> sql = stubNativeQuery();

            boolean linkScoped = gameService.isLinkScoped(request, null);
            gameService.getGames(request, List.of(), ScrollSubrange.create(null, 10, true), null, null);

            assertThat(linkScoped).isFalse();
            assertThat(sql.getValue()).contains("\nAND FALSE").doesNotContain("TRUE");
        }

        @Test
        void anonymousPrincipalObject_isNotLinkScoped_andSetsNoViewerId() {
            PlaygroundPrincipal anonymous = SecurityUtil.getAnonymousUser();
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);
            when(userPreferencesService.filterGameHistoryVisible(Set.of(7L), anonymous))
                    .thenReturn(Set.of(7L));
            stubLinkAccessPlan();
            ArgumentCaptor<String> sql = stubNativeQuery();

            boolean linkScoped = gameService.isLinkScoped(request, anonymous);
            gameService.getGames(request, List.of(), ScrollSubrange.create(null, 10, true), anonymous, null);

            assertThat(linkScoped).isFalse();
            assertThat(request.getViewerUserId()).isNull();
            assertThat(sql.getValue()).contains("\nAND FALSE").doesNotContain("TRUE");
        }

        @Test
        @SuppressWarnings("unchecked")
        void fourArgumentGetGames_grantsNoLink() {
            stubLinkAccessPlan();
            ArgumentCaptor<Specification<Game>> spec = ArgumentCaptor.forClass(Specification.class);
            Root<Game> root = mock(Root.class);
            Path<Object> id = mock(Path.class);
            CriteriaBuilder cb = mock(CriteriaBuilder.class);
            doReturn(id).when(root).get("id");
            when(id.in(anyCollection())).thenReturn(mock(Predicate.class));
            when(cb.disjunction()).thenReturn(mock(Predicate.class));

            gameService.getGames(Set.of(3L), Scrollable.ofSize(1), TestConstants.principal(1L), blockedUserContext);
            verify(gameRepository).findBy(spec.capture(), any());
            spec.getValue().toPredicate(root, mock(CriteriaQuery.class), cb);

            verify(cb).disjunction();
            verify(id).in(Set.of(3L));
            verify(id, times(1)).in(anyCollection());
        }

        private void stubLinkAccessPlan() {
            Engine.PlanResourcesFilter.Expression linkAccess = Engine.PlanResourcesFilter.Expression.newBuilder()
                    .setOperator("eq")
                    .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setVariable("request.resource.attr.link_access"))
                    .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setValue(Value.newBuilder().setBoolValue(true)))
                    .build();
            when(plan.getCondition())
                    .thenReturn(Optional.of(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setExpression(linkAccess)
                            .build()));
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
        }

        private ArgumentCaptor<String> stubNativeQuery() {
            ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
            Query query = mock(Query.class);
            when(query.getResultList()).thenReturn(List.of());
            when(entityManager.createNativeQuery(sql.capture(), eq(GameSearchResult.class)))
                    .thenReturn(query);
            return sql;
        }
    }

    @Nested
    class CreateGame {

        @Test
        void setsVisibilityAndStatEntryMode() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setVisibility(GameVisibility.PROTECTED);
            request.setStatEntryMode(StatEntryMode.SELF_REPORT);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> {
                Game g = inv.getArgument(0);
                g.setId(1L);
                return g;
            });
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);

            Game result = gameService.createGame(request, TestConstants.principal(1L));

            assertEquals(GameVisibility.PROTECTED, result.getVisibility());
            assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
            ArgumentCaptor<GameMember> memberCaptor = ArgumentCaptor.forClass(GameMember.class);
            verify(gameMemberRepository).save(memberCaptor.capture());
            GameMember savedMember = memberCaptor.getValue();
            assertEquals(GameRole.OWNER, savedMember.getRole());
            assertEquals(userRef, savedMember.getUser());
        }

        @Test
        void savesLocation() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            Location location = new Location();
            request.setLocation(location);
            Location savedLocation = new Location();
            savedLocation.setId(10L);
            when(locationService.saveLocation(location)).thenReturn(savedLocation);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> {
                Game g = inv.getArgument(0);
                g.setId(1L);
                return g;
            });
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);

            Game result = gameService.createGame(request, TestConstants.principal(1L));

            assertEquals(savedLocation, result.getLocation());
            verify(locationService).saveLocation(location);
            ArgumentCaptor<GameMember> memberCaptor = ArgumentCaptor.forClass(GameMember.class);
            verify(gameMemberRepository).save(memberCaptor.capture());
            GameMember savedMember = memberCaptor.getValue();
            assertEquals(GameRole.OWNER, savedMember.getRole());
            assertEquals(userRef, savedMember.getUser());
        }

        @Test
        void noLocation_skipsLocationService() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setLocation(null);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> {
                Game g = inv.getArgument(0);
                g.setId(1L);
                return g;
            });
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);

            gameService.createGame(request, TestConstants.principal(1L));

            verify(locationService, never()).saveLocation(any());
            ArgumentCaptor<GameMember> memberCaptor = ArgumentCaptor.forClass(GameMember.class);
            verify(gameMemberRepository).save(memberCaptor.capture());
            GameMember savedMember = memberCaptor.getValue();
            assertEquals(GameRole.OWNER, savedMember.getRole());
            assertEquals(userRef, savedMember.getUser());
        }

        @Test
        void denied_throwsAccessDeniedException() {
            stubPermissionDenied(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();

            assertThrows(
                    AccessDeniedException.class, () -> gameService.createGame(request, TestConstants.principal(1L)));
        }

        @Test
        void copiesEndDate() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setEndDate(Instant.parse("2025-06-01T13:30:00Z"));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(new PlaygroundUser());

            Game result = gameService.createGame(request, TestConstants.principal(1L));

            assertEquals(Instant.parse("2025-06-01T13:30:00Z"), result.getEndDate());
        }

        @Test
        void endDateBeforeStartDate_throwsAndSkipsSave() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setEndDate(Instant.parse("2025-06-01T11:00:00Z"));

            assertThrows(
                    IllegalStateException.class, () -> gameService.createGame(request, TestConstants.principal(1L)));
            verify(gameRepository, never()).save(any());
        }
    }

    @Nested
    class IsReadable {

        @Test
        void denied_returnsFalseWithoutThrowing() {
            Game game = createGame(1L, 1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.READ);

            assertThat(gameService.isReadable(game, TestConstants.principal(3L)))
                    .isFalse();
        }

        @Test
        void nullPrincipal_checksAsAnonymous() {
            Game game = createGame(1L, 1L);
            stubOwnershipResolve(1L, 1L);
            ArgumentCaptor<PermissionPrincipal> captor = ArgumentCaptor.forClass(PermissionPrincipal.class);
            when(permissionService.hasPermission(captor.capture(), any(PermissionActionsOnResource.class)))
                    .thenReturn(Map.of(PlaygroundResourceAction.READ, true));

            assertThat(gameService.isReadable(game, null)).isTrue();
            assertThat(captor.getValue().getRoles()).containsExactly("anonymous");
        }
    }

    @Nested
    class LinkRead {

        private final ArgumentCaptor<PermissionActionsOnResource> checks =
                ArgumentCaptor.forClass(PermissionActionsOnResource.class);

        @Test
        void getGameStrict_validToken_readsWithLinkAccessTrue_marksNothingInTheService() {
            Game game = loggedGame(1L);
            String token = game.getShareToken();
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), checks.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.READ, true));

            Game result = gameService.getGameStrict(1L, TestConstants.principal(9L), token);

            assertThat(result).isSameAs(game);
            assertThat(result.getShareToken().equals(token)).isTrue();
            assertThat(linkAccess(checks.getValue())).isTrue();
            assertThat(attribute(checks.getValue(), "game_origin").getStringValue())
                    .isEqualTo("LOGGED");
            verify(gameRepository, never()).save(any());
        }

        @Test
        void getGameStrict_wrongOrNullToken_linkAccessFalse() {
            Game game = loggedGame(1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), checks.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.READ, false));
            String wrongToken = ShareTokens.newToken();

            Throwable wrong =
                    catchThrowable(() -> gameService.getGameStrict(1L, TestConstants.principal(9L), wrongToken));
            Throwable missing = catchThrowable(() -> gameService.getGameStrict(1L, TestConstants.principal(9L), null));

            assertThat(checks.getAllValues())
                    .hasSize(2)
                    .allSatisfy(check -> assertThat(linkAccess(check)).isFalse());
            assertThat(wrong).isInstanceOf(AccessDeniedException.class);
            assertThat(missing).isInstanceOf(AccessDeniedException.class);
            assertThat(wrong.getMessage()).isEqualTo(missing.getMessage());
        }

        @Test
        void twoArgumentIsReadable_alwaysPassesLinkAccessFalse() {
            Game game = loggedGame(1L);
            stubOwnershipResolve(1L, 1L);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), checks.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.READ, true));

            gameService.isReadable(game, TestConstants.principal(9L));

            assertThat(linkAccess(checks.getValue())).isFalse();
            assertThat(attribute(checks.getValue(), "game_origin").getStringValue())
                    .isEqualTo("LOGGED");
        }

        @Test
        void sqlMap_linkScoped_mapsLinkAccessToTrue_otherwiseFalse() {
            String linkAccess = "request.resource.attr.link_access";

            assertThat(sqlFor(GameServiceImpl.GAME_SQL_ATTR_MAP_LINKED, linkAccess))
                    .isEqualTo("TRUE");
            assertThat(sqlFor(GameServiceImpl.GAME_SQL_ATTR_MAP, linkAccess)).isEqualTo("FALSE");
            for (Map<String, SqlAttributeMapping> map :
                    List.of(GameServiceImpl.GAME_SQL_ATTR_MAP, GameServiceImpl.GAME_SQL_ATTR_MAP_LINKED)) {
                assertThat(map.get("request.resource.attr.game_origin"))
                        .isEqualTo(new SqlAttributeMapping.ColumnMapping("g.origin"));
                SqlFragmentFactory factory = ((SqlAttributeMapping.SqlFragmentMapping) map.get(linkAccess)).factory();
                assertThatThrownBy(() -> factory.create("ne", true, "p0")).isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> factory.create("eq", false, "p0"))
                        .isInstanceOf(IllegalArgumentException.class);
            }
        }

        private Game loggedGame(Long id) {
            Game game = createGame(id, 1L);
            game.setOrigin(GameOrigin.LOGGED);
            game.setShareToken(ShareTokens.newToken());
            return game;
        }

        private static String sqlFor(Map<String, SqlAttributeMapping> map, String attribute) {
            SqlAttributeMapping mapping = map.get(attribute);
            assertThat(mapping).isInstanceOf(SqlAttributeMapping.SqlFragmentMapping.class);
            SqlFragment fragment =
                    ((SqlAttributeMapping.SqlFragmentMapping) mapping).factory().create("eq", true, "p0");
            assertThat(fragment.parameters()).isEmpty();
            return fragment.sql();
        }

        private static boolean linkAccess(PermissionActionsOnResource check) {
            return attribute(check, "link_access").getBoolValue();
        }

        private static Value attribute(PermissionActionsOnResource check, String name) {
            return check.getResource()
                    .getAttributes()
                    .get(name)
                    .getAttributeValue()
                    .toValue();
        }
    }

    @Nested
    class UpdateGame {

        @BeforeEach
        void lockedLoadSeesTheSameGameAsFindById() {
            when(gameRepository.findWithLockById(any())).thenAnswer(inv -> gameRepository.findById(inv.getArgument(0)));
        }

        @Test
        void updateGame_locksBeforeReadCheck() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L));

            InOrder order = inOrder(gameRepository, permissionService);
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(permissionService, times(2)).hasPermission(any(), any(PermissionActionsOnResource.class));
        }

        @Test
        void updatesVisibility() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setStartDate(ArgumentValue.omitted());
            request.setEndDate(ArgumentValue.omitted());
            request.setLocation(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.ofNullable(GameVisibility.PROTECTED));
            request.setStatEntryMode(ArgumentValue.omitted());

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        }

        @Test
        void updatesStatEntryMode() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setStartDate(ArgumentValue.omitted());
            request.setEndDate(ArgumentValue.omitted());
            request.setLocation(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.omitted());
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.SELF_REPORT));

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
        }

        @Test
        void authorizationCheck_passesGameOwnershipEnricher() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenAnswer(invocation -> {
                        PermissionActionsOnResource check = invocation.getArgument(1);
                        PlaygroundResourceAction requested =
                                check.getResourceActions().iterator().next();
                        return Map.of(requested, true);
                    });
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            gameService.updateGame(request, TestConstants.principal(1L));

            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_owner_id"));
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            assertThrows(
                    AccessDeniedException.class, () -> gameService.updateGame(request, TestConstants.principal(1L)));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            // doReturn: when(...) would invoke the delegating stub and record a findById call.
            doReturn(Optional.empty()).when(gameRepository).findWithLockById(999L);

            UpdateGameRequest request = createOmittedUpdateRequest(999L);

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameService.updateGame(request, TestConstants.principal(1L)));
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void startDateAfterEndDate_throwsIllegalState() {
            Game game = createGame(1L, 1L);
            game.setEndDate(Instant.parse("2025-01-01T00:00:00Z"));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setStartDate(ArgumentValue.ofNullable(Instant.parse("2025-06-01T00:00:00Z")));
            request.setEndDate(ArgumentValue.omitted());
            request.setLocation(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.omitted());
            request.setStatEntryMode(ArgumentValue.omitted());

            assertThrows(
                    IllegalStateException.class, () -> gameService.updateGame(request, TestConstants.principal(1L)));
        }

        @Test
        void endDateBeforeStartDate_throwsIllegalState() {
            Game game = createGame(1L, 1L);
            game.setStartDate(Instant.parse("2025-06-01T00:00:00Z"));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setStartDate(ArgumentValue.omitted());
            request.setEndDate(ArgumentValue.ofNullable(Instant.parse("2025-01-01T00:00:00Z")));
            request.setLocation(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.omitted());
            request.setStatEntryMode(ArgumentValue.omitted());

            assertThrows(
                    IllegalStateException.class, () -> gameService.updateGame(request, TestConstants.principal(1L)));
        }

        @Test
        void visibilityOmitted_doesNotChangeVisibility() {
            Game game = createGame(1L, 1L);
            game.setVisibility(GameVisibility.PUBLIC);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertEquals(GameVisibility.PUBLIC, result.getVisibility());
        }

        @Test
        void update_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
        }

        @Test
        void update_readOnly_invalidDates_throwsGameReadOnly_notInvalidDateRange() {
            Game game = readOnlyLeagueGame(1L);
            game.setEndDate(Instant.parse("2025-01-01T00:00:00Z"));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStartDate(ArgumentValue.ofNullable(Instant.parse("2025-06-02T00:00:00Z")));

            assertReadOnly(() -> gameService.updateGame(request, TestConstants.principal(1L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void update_readOnly_emptyInput_throwsGameReadOnly_notNoOp() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(() -> gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void update_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(3L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void update_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertThatThrownBy(
                            () -> gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void recorded_startDate_isStartNotEditable_nothingApplied() {
            Game game = recordedGame(1L);
            Instant recordedStart = game.getStartDate();
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStartDate(ArgumentValue.ofNullable(Instant.parse("2025-05-01T12:00:00Z")));
            request.setLocation(ArgumentValue.ofNullable(new Location()));
            request.setDescription(ArgumentValue.ofNullable("Rematch"));

            assertInvalidInput(request, "startDate", "START_NOT_EDITABLE");
            assertThat(game.getStartDate()).isEqualTo(recordedStart);
            assertThat(game.getDescription()).isNull();
            verifyNoInteractions(locationService);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void recorded_statEntryModeOpen_isFixed() {
            Game game = recordedGame(1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            for (StatEntryMode mode : List.of(StatEntryMode.OPEN, StatEntryMode.MANAGER_ONLY)) {
                UpdateGameRequest request = createOmittedUpdateRequest(1L);
                request.setStatEntryMode(ArgumentValue.ofNullable(mode));

                assertInvalidInput(request, "statEntryMode", "STAT_ENTRY_MODE_FIXED");
            }
            assertThat(game.getStatEntryMode()).isEqualTo(StatEntryMode.SELF_REPORT);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void recorded_statEntryModeSelfReport_isANoOp_withOtherFields() {
            Game game = recordedGame(1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            Location location = new Location();
            Location savedLocation = new Location();
            savedLocation.setId(10L);
            when(locationService.saveLocation(location)).thenReturn(savedLocation);
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.SELF_REPORT));
            request.setLocation(ArgumentValue.ofNullable(location));

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertThat(result.getStatEntryMode()).isEqualTo(StatEntryMode.SELF_REPORT);
            assertThat(result.getLocation()).isEqualTo(savedLocation);
            verify(gameRepository).save(game);
        }

        @Test
        void updateGame_logged_privateToPublic_accepted_toProtected_refused() {
            Game game = recordedGame(1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertInvalidInput(visibilityRequest(1L, GameVisibility.PROTECTED), "visibility", "VISIBILITY_NOT_ALLOWED");
            assertThat(game.getVisibility()).isEqualTo(GameVisibility.PRIVATE);
            verify(gameRepository, never()).save(any());

            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            assertThat(gameService
                            .updateGame(visibilityRequest(1L, GameVisibility.PUBLIC), TestConstants.principal(1L))
                            .getVisibility())
                    .isEqualTo(GameVisibility.PUBLIC);
        }

        @Test
        void updateGame_loggedPublicToPrivate_rotatesTheToken_underTheGameLock() {
            Game game = recordedGame(1L);
            game.setVisibility(GameVisibility.PUBLIC);
            String oldToken = ShareTokens.newToken();
            game.setShareToken(oldToken);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateGameRequest refused = visibilityRequest(1L, GameVisibility.PRIVATE);
            refused.setDescription(ArgumentValue.ofNullable("d".repeat(1001)));

            assertInvalidInput(refused, "description", "DESCRIPTION_TOO_LONG");
            verify(gameRepository, never()).rotateShareToken(any(), any());

            Game result =
                    gameService.updateGame(visibilityRequest(1L, GameVisibility.PRIVATE), TestConstants.principal(1L));

            ArgumentCaptor<String> newToken = ArgumentCaptor.forClass(String.class);
            InOrder order = inOrder(gameRepository);
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameRepository).rotateShareToken(eq(1L), newToken.capture());
            order.verify(gameRepository).save(game);
            assertThat(newToken.getValue().matches("^[A-Za-z0-9_-]{22}$")).isTrue();
            assertThat(newToken.getValue().equals(oldToken)).isFalse();
            assertThat(result.getVisibility()).isEqualTo(GameVisibility.PRIVATE);
        }

        @Test
        void updateGame_loggedPrivateToPublic_orOtherFields_keepTheToken() {
            Game privateGame = recordedGame(1L);
            Game publicGame = recordedGame(2L);
            publicGame.setVisibility(GameVisibility.PUBLIC);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateGameRequest description = createOmittedUpdateRequest(2L);
            description.setDescription(ArgumentValue.ofNullable("Rematch"));

            gameService.updateGame(visibilityRequest(1L, GameVisibility.PUBLIC), TestConstants.principal(1L));
            gameService.updateGame(visibilityRequest(1L, GameVisibility.PUBLIC), TestConstants.principal(1L));
            gameService.updateGame(description, TestConstants.principal(1L));

            verify(gameRepository, never()).rotateShareToken(any(), any());
            assertThat(privateGame.getVisibility()).isEqualTo(GameVisibility.PUBLIC);
            assertThat(publicGame.getDescription()).isEqualTo("Rematch");
        }

        @Test
        void updateGame_plannedGameToPrivate_rotatesNothing() {
            Game game = createGame(1L, 1L);
            game.setVisibility(GameVisibility.PUBLIC);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result =
                    gameService.updateGame(visibilityRequest(1L, GameVisibility.PRIVATE), TestConstants.principal(1L));

            assertThat(result.getVisibility()).isEqualTo(GameVisibility.PRIVATE);
            verify(gameRepository, never()).rotateShareToken(any(), any());
        }

        @Test
        void plannedGame_protected_stillAccepted() {
            Game game = createGame(1L, 1L);
            game.setGameStatus(GameStatus.COMPLETE);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = gameService.updateGame(
                    visibilityRequest(1L, GameVisibility.PROTECTED), TestConstants.principal(1L));

            assertThat(result.getVisibility()).isEqualTo(GameVisibility.PROTECTED);
        }

        private UpdateGameRequest visibilityRequest(Long id, GameVisibility visibility) {
            UpdateGameRequest request = createOmittedUpdateRequest(id);
            request.setVisibility(ArgumentValue.ofNullable(visibility));
            return request;
        }

        @Test
        void recorded_description1001_isTooLong_1000Accepted() {
            Game game = recordedGame(1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            UpdateGameRequest tooLong = createOmittedUpdateRequest(1L);
            tooLong.setDescription(ArgumentValue.ofNullable("d".repeat(1001)));

            assertInvalidInput(tooLong, "description", "DESCRIPTION_TOO_LONG");
            assertThat(game.getDescription()).isNull();
            verify(gameRepository, never()).save(any());

            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateGameRequest atLimit = createOmittedUpdateRequest(1L);
            atLimit.setDescription(ArgumentValue.ofNullable("d".repeat(1000)));
            assertThat(gameService
                            .updateGame(atLimit, TestConstants.principal(1L))
                            .getDescription())
                    .hasSize(1000);
        }

        @Test
        void planned_noneOfTheseRulesApply() {
            Game game = createGame(1L, 1L);
            game.setGameStatus(GameStatus.COMPLETE);
            game.setStatEntryMode(StatEntryMode.MANAGER_ONLY);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            Instant newStart = Instant.parse("2025-05-01T12:00:00Z");
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStartDate(ArgumentValue.ofNullable(newStart));
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.OPEN));
            request.setVisibility(ArgumentValue.ofNullable(GameVisibility.PROTECTED));
            request.setDescription(ArgumentValue.ofNullable("d".repeat(5000)));

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertThat(result.getStartDate()).isEqualTo(newStart);
            assertThat(result.getStatEntryMode()).isEqualTo(StatEntryMode.OPEN);
            assertThat(result.getVisibility()).isEqualTo(GameVisibility.PROTECTED);
            assertThat(result.getDescription()).hasSize(5000);
        }

        @Test
        void recorded_rulesRunAfterAuthorization() {
            Game game = recordedGame(1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStartDate(ArgumentValue.ofNullable(Instant.parse("2025-05-01T12:00:00Z")));
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.OPEN));
            request.setVisibility(ArgumentValue.ofNullable(GameVisibility.PUBLIC));
            request.setDescription(ArgumentValue.ofNullable("d".repeat(1001)));

            assertThatThrownBy(() -> gameService.updateGame(request, TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(game.getStatEntryMode()).isEqualTo(StatEntryMode.SELF_REPORT);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void updateGame_eachChangedField_pushesOneGameUpdate() {
            stubSavedLocation(9L);
            var metadata = new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 2);
            Map<String, Consumer<UpdateGameRequest>> changes = Map.of(
                    "startDate", r -> r.setStartDate(ArgumentValue.ofNullable(Instant.parse("2025-06-01T13:00:00Z"))),
                    "endDate", r -> r.setEndDate(ArgumentValue.ofNullable(Instant.parse("2025-06-01T18:00:00Z"))),
                    "location", r -> r.setLocation(ArgumentValue.ofNullable(new Location())),
                    "metadata", r -> r.setMetadata(ArgumentValue.ofNullable(metadata)),
                    "visibility", r -> r.setVisibility(ArgumentValue.ofNullable(GameVisibility.PRIVATE)),
                    "statEntryMode", r -> r.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.MANAGER_ONLY)),
                    "description", r -> r.setDescription(ArgumentValue.ofNullable("Bring water")));

            changes.forEach((field, change) -> {
                clearInvocations(gameEventPublisher);
                Game game = updatableGame();
                when(gameMetadataService.updateGameMetadata(game, metadata)).thenReturn(true);
                UpdateGameRequest request = createOmittedUpdateRequest(1L);
                change.accept(request);

                gameService.updateGame(request, TestConstants.principal(1L));

                verify(gameEventPublisher, description(field)).pushGameUpdated(1L);
                verifyNoMoreInteractions(gameEventPublisher);
            });
        }

        @Test
        void updateGame_sameValuesOrNoFields_pushesNothing() {
            Game game = updatableGame();
            game.setLocation(location(9L));
            game.setDescription("Bring water");
            stubSavedLocation(9L);
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStartDate(ArgumentValue.ofNullable(game.getStartDate()));
            request.setEndDate(ArgumentValue.ofNullable(null));
            request.setLocation(ArgumentValue.ofNullable(new Location()));
            request.setMetadata(
                    ArgumentValue.ofNullable(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4)));
            request.setVisibility(ArgumentValue.ofNullable(game.getVisibility()));
            request.setStatEntryMode(ArgumentValue.ofNullable(game.getStatEntryMode()));
            request.setDescription(ArgumentValue.ofNullable("Bring water"));

            gameService.updateGame(request, TestConstants.principal(1L));
            gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L));

            verifyNoInteractions(gameEventPublisher);
        }

        private Game updatableGame() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            return game;
        }

        private void stubSavedLocation(Long id) {
            Location saved = location(id);
            when(locationService.saveLocation(any())).thenReturn(saved);
        }

        private Location location(Long id) {
            Location location = new Location();
            location.setId(id);
            return location;
        }

        private Game recordedGame(Long id) {
            Game game = createGame(id, 1L);
            game.setGameStatus(GameStatus.COMPLETE);
            game.setOrigin(GameOrigin.LOGGED);
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            game.setStatEntryMode(StatEntryMode.SELF_REPORT);
            game.setVisibility(GameVisibility.PRIVATE);
            when(gameRepository.findById(id)).thenReturn(Optional.of(game));
            stubOwnershipResolve(id, 1L);
            return game;
        }

        private void assertInvalidInput(UpdateGameRequest request, String field, String code) {
            assertThatThrownBy(() -> gameService.updateGame(request, TestConstants.principal(1L)))
                    .isInstanceOfSatisfying(InvalidInputException.class, e -> {
                        assertThat(e.getField()).isEqualTo(field);
                        assertThat(e.getCode()).isEqualTo(code);
                    });
        }
    }

    @Nested
    class DeleteGame {

        @BeforeEach
        void lockedLoadSeesTheSameGameAsFindById() {
            when(gameRepository.findWithLockById(any())).thenAnswer(inv -> gameRepository.findById(inv.getArgument(0)));
        }

        @Test
        void deleteGame_locksBeforeReadCheckAndDelete() {
            Game game = createGame(1L, 1L);
            doReturn(Optional.of(game)).when(gameRepository).findWithLockById(1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            gameService.deleteGame(1L, TestConstants.principal(1L));

            InOrder order = inOrder(
                    gameRepository,
                    teamInstanceRepository,
                    individualParticipantRepository,
                    gameInvitationRepository,
                    gameMediaRepository,
                    permissionService);
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(teamInstanceRepository).findWithLockByGame_IdOrderByIdAsc(1L);
            order.verify(individualParticipantRepository).findWithLockByGame_IdOrderByIdAsc(1L);
            order.verify(gameInvitationRepository).findWithLockByGame_IdOrderByIdAsc(1L);
            order.verify(gameMediaRepository).findWithLockByGame_IdOrderByIdAsc(1L);
            order.verify(gameRepository).findById(1L);
            order.verify(permissionService, times(2)).hasPermission(any(), any(PermissionActionsOnResource.class));
            order.verify(gameRepository).deleteById(1L);
        }

        @Test
        void deletesGame() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            Optional<Game> result = gameService.deleteGame(1L, TestConstants.principal(1L));

            assertTrue(result.isPresent());
            verify(gameRepository).deleteById(1L);
        }

        @Test
        void authorizationCheck_passesGameOwnershipEnricher() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenAnswer(invocation -> {
                        PermissionActionsOnResource check = invocation.getArgument(1);
                        PlaygroundResourceAction requested =
                                check.getResourceActions().iterator().next();
                        return Map.of(requested, true);
                    });

            gameService.deleteGame(1L, TestConstants.principal(1L));

            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_owner_id"));
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(AccessDeniedException.class, () -> gameService.deleteGame(1L, TestConstants.principal(1L)));
        }

        @Test
        void notFound_returnsEmptyOptional() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            Optional<Game> result = gameService.deleteGame(999L, TestConstants.principal(1L));

            assertTrue(result.isEmpty());
            verify(gameRepository).findWithLockById(999L);
            verify(gameRepository, never()).deleteById(any());
        }

        @Test
        void delete_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            gameService.deleteGame(1L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameRepository).deleteById(1L);
        }

        @Test
        void delete_readOnly_owner_throwsGameReadOnly_nothingDeleted() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            assertReadOnly(() -> gameService.deleteGame(1L, TestConstants.principal(1L)));
            verify(gameRepository, never()).deleteById(any());
        }

        @Test
        void delete_missingGame_returnsEmpty() {
            when(gameWriteGate.lockParentsOf(List.of(999L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            Optional<Game> result = gameService.deleteGame(999L, TestConstants.principal(1L));

            assertThat(result).isEmpty();
            verifyNoInteractions(permissionService);
            verify(gameRepository, never()).deleteById(any());
        }

        @Test
        void delete_readOnly_notTheOwner_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(AccessDeniedException.class, () -> gameService.deleteGame(1L, TestConstants.principal(3L)));
            verify(gameRepository, never()).deleteById(any());
        }

        @Test
        void delete_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            assertThatThrownBy(() -> gameService.deleteGame(1L, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(gameRepository, never()).deleteById(any());
        }
    }

    private Game createGame(Long id, Long createdBy) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(createdBy);
        return game;
    }

    private Game readOnlyLeagueGame(Long id) {
        Game game = createGame(id, 1L);
        game.setLeagueId(7L);
        when(gameRepository.findById(id)).thenReturn(Optional.of(game));
        when(gameWriteGate.lockParentsOf(List.of(id))).thenReturn(parentLock(Set.of(id), game));
        return game;
    }

    private static void assertReadOnly(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(GameReadOnlyException.class)
                .extracting(e -> ((GameReadOnlyException) e).getGameId())
                .isEqualTo(1L);
    }

    private CreateGameRequest createGameRequest() {
        CreateGameRequest request = new CreateGameRequest();
        request.setSportType(SportType.BASKETBALL);
        request.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        request.setMetadata(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        request.setVisibility(GameVisibility.PUBLIC);
        request.setStatEntryMode(StatEntryMode.OPEN);
        return request;
    }

    private UpdateGameRequest createOmittedUpdateRequest(Long id) {
        UpdateGameRequest request = new UpdateGameRequest();
        request.setId(id);
        request.setStartDate(ArgumentValue.omitted());
        request.setEndDate(ArgumentValue.omitted());
        request.setLocation(ArgumentValue.omitted());
        request.setMetadata(ArgumentValue.omitted());
        request.setVisibility(ArgumentValue.omitted());
        request.setStatEntryMode(ArgumentValue.omitted());
        return request;
    }

    private void stubOwnershipResolve(Long gameId, Long ownerId) {
        when(gameOwnershipResolver.resolve(gameId))
                .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of()));
    }

    private void stubPermissionAllowed(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    PermissionActionsOnResource check = invocation.getArgument(1);
                    PlaygroundResourceAction requested =
                            check.getResourceActions().iterator().next();
                    return Map.of(requested, true);
                });
    }

    private void stubPermissionDenied(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    PermissionActionsOnResource check = invocation.getArgument(1);
                    PlaygroundResourceAction requested =
                            check.getResourceActions().iterator().next();
                    if (requested == action) {
                        return Map.of(requested, false);
                    }
                    return Map.of(requested, true);
                });
    }
}
