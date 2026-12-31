package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.lockOf;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static com.wilton.playground.core.service.GameParentLocks.lockedReadOnly;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.description;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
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
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.NullNotAllowedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.repository.geo.TimeZoneAreaRepository;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.AudienceOfGame;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.VenueRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.LongStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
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
    private TimeZoneAreaRepository timeZoneAreaRepository;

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
    private GameAthleteUserIdResolver gameAthleteUserIdResolver;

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
    private GameCommands gameCommands;

    @Mock
    private GameAnswers gameAnswers;

    @Mock
    private GameActions gameActions;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        PlaceTimeZones placeTimeZones = new PlaceTimeZones(mock(VenueRepository.class), timeZoneAreaRepository);
        GamePermissionPrincipals gamePermissionPrincipals =
                new GamePermissionPrincipals(_ -> TestConstants.NO_COMMUNITIES, mock());
        gameService = new GameServiceImpl(
                entityManager,
                gameRepository,
                permissionService,
                new GameCreation(
                        entityManager,
                        gameRepository,
                        gameMemberRepository,
                        gameMetadataService,
                        playgroundUserRepository,
                        placeTimeZones,
                        mock()),
                gameMetadataService,
                gameOwnershipResolver,
                gameAthleteUserIdResolver,
                gameInviteeResolver,
                gamePermissionPrincipals,
                new GameAccessSql(permissionService, gamePermissionPrincipals, entityManager),
                gameWriteGate,
                userPreferencesService,
                gameEventPublisher,
                gameCommands,
                gameActions,
                new GameMover(placeTimeZones, gameAnswers, mock(), applicationEventPublisher),
                gameAnswers,
                mock());

        when(gameAnswers.isComing(any())).thenReturn(true);
        when(gameAnswers.settleAfterAChange(any(), anyBoolean())).thenReturn(Settled.withoutNews(1L));
        when(gameAthleteUserIdResolver.resolvePlaceUserIds(any())).thenReturn(Set.of());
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
        void aVisitorsUserIdList_isNotLinkScoped() {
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
        void moreThanOneHundredAskedFor_returnsOneHundredAndANextPage() {
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            Query query = mock(Query.class);
            when(query.getResultList())
                    .thenReturn(LongStream.rangeClosed(1, 101)
                            .mapToObj(id -> new GameSearchResult(id, null, null))
                            .toList());
            when(entityManager.createNativeQuery(any(), eq(GameSearchResult.class)))
                    .thenReturn(query);

            Window<GameSearchResult> result = gameService.getGames(
                    new QueryGameRequest(), List.of(), ScrollSubrange.create(null, 500, true), null, null);

            assertThat(result.getContent()).hasSize(100);
            assertThat(result.hasNext()).isTrue();
        }

        @Test
        @SuppressWarnings("unchecked")
        void getGamesWithoutLinkedGames_grantsNoLink() {
            stubLinkAccessPlan();
            ArgumentCaptor<Specification<Game>> spec = ArgumentCaptor.forClass(Specification.class);
            Root<Game> root = mock(Root.class);
            Path<Object> id = mock(Path.class);
            CriteriaBuilder cb = mock(CriteriaBuilder.class);
            doReturn(id).when(root).get("id");
            when(id.in(anyCollection())).thenReturn(mock(Predicate.class));
            when(cb.disjunction()).thenReturn(mock(Predicate.class));

            gameService.getGames(Set.of(3L), Scrollable.ofSize(1), TestConstants.principal(1L));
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
        void thePlaceAndCourt_areTheGames() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            Place place = new Place("A park", null, null, "Court 3");
            request.setPlace(place);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> {
                Game g = inv.getArgument(0);
                g.setId(1L);
                return g;
            });
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);

            Game result = gameService.createGame(request, TestConstants.principal(1L));

            assertEquals(place, result.getPlace());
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
        void endsAfterItsDuration() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setDuration(Duration.ofMinutes(90));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(new PlaygroundUser());

            Game result = gameService.createGame(request, TestConstants.principal(1L));

            assertEquals(Instant.parse("2025-06-01T13:30:00Z"), result.getEndDate());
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
            assertThat(wrong).isInstanceOf(ResourceNotFoundException.class);
            assertThat(missing).isInstanceOf(ResourceNotFoundException.class);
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

        private Game loggedGame(Long id) {
            Game game = createGame(id, 1L);
            game.setOrigin(GameOrigin.LOGGED);
            game.setShareToken(ShareTokens.newToken());
            return game;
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
            when(gameWriteGate.lockForWrite(anyLong()))
                    .thenAnswer(inv ->
                            gameRepository.findById(inv.<Long>getArgument(0)).map(GameParentLocks::locked));
        }

        @Test
        void updateGame_locksBeforeReadCheck_thenRequiresUpdateOfTheLockedGame() {
            LockedGame locked = locked(createGame(1L, 1L));
            doReturn(Optional.of(locked)).when(gameWriteGate).lockForWrite(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, permissionService, gameActions);
            order.verify(gameWriteGate).lockForWrite(1L);
            order.verify(permissionService).hasPermission(any(), any(PermissionActionsOnResource.class));
            verifyRequired(order, GameAction.UPDATE, locked);
            order.verify(gameRepository).save(any());
        }

        @Test
        void updatesVisibility() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setLocalStart(ArgumentValue.omitted());
            request.setPlace(ArgumentValue.omitted());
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
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setLocalStart(ArgumentValue.omitted());
            request.setPlace(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.omitted());
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.SELF_REPORT));

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
        }

        @Test
        void notFound_throwsResourceNotFound() {
            // doReturn: when(...) would invoke the delegating stub and record a findById call.
            doReturn(Optional.empty()).when(gameWriteGate).lockForWrite(999L);

            UpdateGameRequest request = createOmittedUpdateRequest(999L);

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameService.updateGame(request, TestConstants.principal(1L)));
            verify(gameRepository, never()).findById(any());
        }

        @ParameterizedTest
        @EnumSource(names = {"IN_PROGRESS", "COMPLETE"})
        void aGameThatIsRunningOrOver_doesNotTakeAStartAfterItsEnd(GameStatus status) {
            Game game = updatableGame();
            game.setGameStatus(status);
            game.setEndDate(Instant.parse("2025-06-01T14:00:00Z"));
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-01T14:01")));

            assertUpdateThrows(request, InputNotAcceptedException.class);

            assertThat(game.getStartDate()).isEqualTo(Instant.parse("2025-06-01T12:00:00Z"));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void visibilityOmitted_doesNotChangeVisibility() {
            Game game = createGame(1L, 1L);
            game.setVisibility(GameVisibility.PUBLIC);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertEquals(GameVisibility.PUBLIC, result.getVisibility());
        }

        @Test
        void update_readOnly_invalidDates_throwsGameReadOnly_notInvalidDateRange() {
            Game game = readOnlyLeagueGame(1L);
            game.setEndDate(Instant.parse("2025-01-01T00:00:00Z"));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-02T00:00")));

            assertReadOnly(() -> gameService.updateGame(request, TestConstants.principal(1L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void update_readOnly_emptyInput_throwsGameReadOnly_notNoOp() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);

            assertReadOnly(() -> gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void recorded_startDate_isStartNotEditable_nothingApplied() {
            Game game = recordedGame(1L);
            Instant recordedStart = game.getStartDate();
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-05-01T12:00")));
            request.setPlace(ArgumentValue.ofNullable(named("A park")));
            request.setDescription(ArgumentValue.ofNullable("Rematch"));

            assertUpdateThrows(request, WrongStateException.class);
            assertThat(game.getStartDate()).isEqualTo(recordedStart);
            assertThat(game.getDescription()).isNull();
            assertThat(game.getPlace()).isNull();
            verify(gameRepository, never()).save(any());
        }

        @Test
        void recorded_statEntryModeOpen_isFixed() {
            Game game = recordedGame(1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);

            for (StatEntryMode mode : List.of(StatEntryMode.OPEN, StatEntryMode.MANAGER_ONLY)) {
                UpdateGameRequest request = createOmittedUpdateRequest(1L);
                request.setStatEntryMode(ArgumentValue.ofNullable(mode));

                assertUpdateThrows(request, WrongStateException.class);
            }
            assertThat(game.getStatEntryMode()).isEqualTo(StatEntryMode.SELF_REPORT);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void recorded_statEntryModeSelfReport_isANoOp_withOtherFields() {
            Game game = recordedGame(1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.SELF_REPORT));
            request.setPlace(ArgumentValue.ofNullable(named("A park")));

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertThat(result.getStatEntryMode()).isEqualTo(StatEntryMode.SELF_REPORT);
            assertThat(result.getPlace()).isEqualTo(named("A park"));
            verify(gameRepository).save(game);
        }

        @Test
        void aNumberOfPlaces_isRefusedInASeason_andAcceptedOutside() {
            Game game = createGame(1L, 1L);
            game.setSeasonId(5L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setPlaces(ArgumentValue.ofNullable(10));

            assertUpdateThrows(request, InvalidRequestException.class);
            assertThat(game.getPlaces()).isNull();

            game.setSeasonId(null);
            assertThat(gameService
                            .updateGame(request, TestConstants.principal(1L))
                            .getPlaces())
                    .isEqualTo(10);
        }

        @Test
        void whoEntersNumbers_isRefusedInASeason_andAcceptedOutside() {
            Game game = createGame(1L, 1L);
            game.setSeasonId(5L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.MANAGER_ONLY));

            assertUpdateThrows(request, InputNotAcceptedException.class);

            game.setSeasonId(null);
            assertThat(gameService
                            .updateGame(request, TestConstants.principal(1L))
                            .getStatEntryMode())
                    .isEqualTo(StatEntryMode.MANAGER_ONLY);
        }

        @Test
        void updateGame_logged_privateToPublic_accepted_toProtected_refused() {
            Game game = recordedGame(1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);

            assertUpdateThrows(visibilityRequest(1L, GameVisibility.PROTECTED), InputNotAcceptedException.class);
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
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateGameRequest refused = visibilityRequest(1L, GameVisibility.PRIVATE);
            refused.setDescription(ArgumentValue.ofNullable("d".repeat(1001)));

            assertUpdateThrows(refused, SizeException.class);
            verify(gameRepository, never()).rotateShareToken(any(), any());

            Game result =
                    gameService.updateGame(visibilityRequest(1L, GameVisibility.PRIVATE), TestConstants.principal(1L));

            ArgumentCaptor<String> newToken = ArgumentCaptor.forClass(String.class);
            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockForWrite(1L);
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
            stubPermissionAllowed(PlaygroundResourceAction.READ);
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
            stubPermissionAllowed(PlaygroundResourceAction.READ);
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
            stubPermissionAllowed(PlaygroundResourceAction.READ);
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
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            UpdateGameRequest tooLong = createOmittedUpdateRequest(1L);
            tooLong.setDescription(ArgumentValue.ofNullable("d".repeat(1001)));

            assertUpdateThrows(tooLong, SizeException.class);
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
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-05-01T12:00")));
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.OPEN));
            request.setVisibility(ArgumentValue.ofNullable(GameVisibility.PROTECTED));
            request.setDescription(ArgumentValue.ofNullable("d".repeat(5000)));

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertThat(result.getStartDate()).isEqualTo(Instant.parse("2025-05-01T12:00:00Z"));
            assertThat(result.getStatEntryMode()).isEqualTo(StatEntryMode.OPEN);
            assertThat(result.getVisibility()).isEqualTo(GameVisibility.PROTECTED);
            assertThat(result.getDescription()).hasSize(5000);
        }

        @Test
        void onlyAChangeOfWhoSeesTheGame_isAskedFor() {
            LockedGame locked = locked(createGame(1L, 1L));
            doReturn(Optional.of(locked)).when(gameWriteGate).lockForWrite(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            Set<GameQuestion> choosingWhoSeesIt = Set.of(GameQuestion.ofGame(1L, GameAction.SET_VISIBILITY));

            gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L));
            verify(gameActions, never()).require(eq(choosingWhoSeesIt), any(), any());

            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setVisibility(ArgumentValue.ofNullable(GameVisibility.PRIVATE));
            gameService.updateGame(request, TestConstants.principal(1L));
            verify(gameActions).require(eq(choosingWhoSeesIt), same(locked), eq(TestConstants.principal(1L)));
        }

        @Test
        void recorded_rulesRunAfterAuthorization() {
            Game game = recordedGame(1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            doThrow(new AccessDeniedException("denied")).when(gameActions).require(any(), lockOf(game), any());
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-05-01T12:00")));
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
            var metadata = new GameMetadataUpdate.Basketball(ArgumentValue.ofNullable(2));
            Map<String, Consumer<UpdateGameRequest>> changes = Map.of(
                    "localStart",
                            r -> r.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-01T13:00"))),
                    "place", r -> r.setPlace(ArgumentValue.ofNullable(named("Another park"))),
                    "court", r -> r.setCourt(ArgumentValue.ofNullable("Court 4")),
                    "metadata", r -> r.setMetadata(ArgumentValue.ofNullable(metadata)),
                    "visibility", r -> r.setVisibility(ArgumentValue.ofNullable(GameVisibility.PRIVATE)),
                    "statEntryMode", r -> r.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.MANAGER_ONLY)),
                    "description", r -> r.setDescription(ArgumentValue.ofNullable("Bring water")));

            changes.forEach((field, change) -> {
                clearInvocations(gameEventPublisher);
                Game game = updatableGame();
                game.setPlace(named("A park").withCourt("Court 3"));
                when(gameMetadataService.updateGameMetadata(game, metadata)).thenReturn(true);
                UpdateGameRequest request = createOmittedUpdateRequest(1L);
                change.accept(request);

                gameService.updateGame(request, TestConstants.principal(1L));

                verify(gameEventPublisher, description(field)).pushGameChanged(1L);
                verifyNoMoreInteractions(gameEventPublisher);
            });
        }

        @Test
        void updateGame_sameValuesOrNoFields_pushesNothing() {
            Game game = updatableGame();
            game.setPlace(named("A park").withCourt("Court 3"));
            game.setDescription("Bring water");
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-01T12:00")));
            request.setPlace(ArgumentValue.ofNullable(named("A park")));
            request.setCourt(ArgumentValue.ofNullable("Court 3"));
            request.setMetadata(
                    ArgumentValue.ofNullable(new GameMetadataUpdate.Basketball(ArgumentValue.ofNullable(4))));
            request.setVisibility(ArgumentValue.ofNullable(game.getVisibility()));
            request.setStatEntryMode(ArgumentValue.ofNullable(game.getStatEntryMode()));
            request.setDescription(ArgumentValue.ofNullable("Bring water"));

            gameService.updateGame(request, TestConstants.principal(1L));
            gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L));

            verifyNoInteractions(gameEventPublisher, applicationEventPublisher);
        }

        @Test
        void aPlannedGame_isMovedByANewStartPlaceOrCourt_andNamesTheStartBeforeOnlyIfTheClockTimeChanged() {
            Instant before = Instant.parse("2025-06-01T12:00:00Z");
            UpdateGameRequest start = createOmittedUpdateRequest(1L);
            start.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-01T13:00")));
            UpdateGameRequest place = createOmittedUpdateRequest(1L);
            place.setPlace(ArgumentValue.ofNullable(named("Another park")));
            UpdateGameRequest court = createOmittedUpdateRequest(1L);
            court.setCourt(ArgumentValue.ofNullable("Court 4"));
            UpdateGameRequest zoneAndStart = toLosAngeles();
            zoneAndStart.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-01T13:00")));

            assertThat(moveOf(start).previousStart()).isEqualTo(before);
            assertThat(moveOf(zoneAndStart).previousStart()).isEqualTo(before);
            assertThat(moveOf(place).previousStart()).isNull();
            assertThat(moveOf(court).previousStart()).isNull();
            assertThat(moveOf(toLosAngeles()).previousStart()).isNull();
        }

        private GameMovedEvent moveOf(UpdateGameRequest request) {
            clearInvocations(applicationEventPublisher);
            updatableGame().setPlace(named("A park").withCourt("Court 3"));

            gameService.updateGame(request, TestConstants.principal(7L));

            ArgumentCaptor<GameMovedEvent> moved = ArgumentCaptor.forClass(GameMovedEvent.class);
            verify(applicationEventPublisher).publishEvent(moved.capture());
            assertThat(moved.getValue().gameId()).isEqualTo(1L);
            assertThat(moved.getValue().actorId()).isEqualTo(7L);
            return moved.getValue();
        }

        @Test
        void aGameThatStarted_isNotMovedByANewStartOrPlace() {
            Game game = updatableGame();
            game.setGameStatus(GameStatus.IN_PROGRESS);
            UpdateGameRequest request = toLosAngeles();
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-01T11:00")));

            gameService.updateGame(request, TestConstants.principal(1L));

            assertThat(game.getStartDate()).isEqualTo(Instant.parse("2025-06-01T18:00:00Z"));
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void aNewPlace_clearsTheCourt_unlessTheRequestHasOne() {
            Game game = updatableGame();
            game.setPlace(named("A park").withCourt("Court 3"));
            UpdateGameRequest toAnotherPark = createOmittedUpdateRequest(1L);
            toAnotherPark.setPlace(ArgumentValue.ofNullable(named("Another park")));
            UpdateGameRequest toACourtInAThirdPark = createOmittedUpdateRequest(1L);
            toACourtInAThirdPark.setPlace(ArgumentValue.ofNullable(named("A third park")));
            toACourtInAThirdPark.setCourt(ArgumentValue.ofNullable("Court 4"));

            gameService.updateGame(toAnotherPark, TestConstants.principal(1L));
            assertThat(game.getPlace()).isEqualTo(named("Another park"));

            gameService.updateGame(toACourtInAThirdPark, TestConstants.principal(1L));
            assertThat(game.getPlace()).isEqualTo(named("A third park").withCourt("Court 4"));
        }

        @Test
        void aCourt_isRefusedOnAGameWithoutAPlace_andClearingItIsNot() {
            Game game = updatableGame();
            UpdateGameRequest withACourt = createOmittedUpdateRequest(1L);
            withACourt.setCourt(ArgumentValue.ofNullable("Court 3"));
            UpdateGameRequest withoutACourt = createOmittedUpdateRequest(1L);
            withoutACourt.setCourt(ArgumentValue.ofNullable(null));

            assertUpdateThrows(withACourt, WrongStateException.class);
            verify(gameRepository, never()).save(any());

            gameService.updateGame(withoutACourt, TestConstants.principal(1L));
            assertThat(game.getPlace()).isNull();
        }

        @Test
        void aCourtSentWithAPlace_isJudgedByThatPlace_notByTheOldOne() {
            Game game = updatableGame();
            game.setPlace(named("A park").withCourt("Court 3"));
            UpdateGameRequest toAnotherParkWithoutACourt = createOmittedUpdateRequest(1L);
            toAnotherParkWithoutACourt.setPlace(ArgumentValue.ofNullable(named("Another park")));
            toAnotherParkWithoutACourt.setCourt(ArgumentValue.ofNullable(null));
            UpdateGameRequest toACourtWithoutAPlace = createOmittedUpdateRequest(1L);
            toACourtWithoutAPlace.setPlace(ArgumentValue.ofNullable(null));
            toACourtWithoutAPlace.setCourt(ArgumentValue.ofNullable("Court 4"));

            gameService.updateGame(toAnotherParkWithoutACourt, TestConstants.principal(1L));
            assertThat(game.getPlace()).isEqualTo(named("Another park"));

            assertUpdateThrows(toACourtWithoutAPlace, WrongStateException.class);
        }

        @Test
        void updateGame_nullForASettingThatCannotBeEmpty_isRefused() {
            Map<String, Consumer<UpdateGameRequest>> nulls = Map.of(
                    "metadata", r -> r.setMetadata(ArgumentValue.ofNullable(null)),
                    "visibility", r -> r.setVisibility(ArgumentValue.ofNullable(null)),
                    "statEntryMode", r -> r.setStatEntryMode(ArgumentValue.ofNullable(null)));

            nulls.forEach((field, setNull) -> {
                updatableGame();
                UpdateGameRequest request = createOmittedUpdateRequest(1L);
                setNull.accept(request);

                assertThatThrownBy(() -> gameService.updateGame(request, TestConstants.principal(1L)))
                        .as(field)
                        .isInstanceOf(NullNotAllowedException.class);
            });
            verifyNoInteractions(gameMetadataService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void aPlannedGameMovedToAnotherZone_startsAndEndsAtTheSameClockTimes() {
            Game game = updatableGame();
            game.setEndDate(Instant.parse("2025-06-01T14:00:00Z"));

            moveToLosAngeles();

            assertThat(game.getTimeZone()).isEqualTo("America/Los_Angeles");
            assertThat(game.getStartDate()).isEqualTo(Instant.parse("2025-06-01T19:00:00Z"));
            assertThat(game.getEndDate()).isEqualTo(Instant.parse("2025-06-01T21:00:00Z"));
        }

        @Test
        void aPlannedGameMovedIntoTheHourThatIsSkipped_keepsItsLength() {
            Game game = updatableGame();
            game.setStartDate(Instant.parse("2027-03-14T02:45:00Z"));
            game.setEndDate(Instant.parse("2027-03-14T03:15:00Z"));

            moveToLosAngeles();

            assertThat(game.getStartDate()).isEqualTo(Instant.parse("2027-03-14T10:45:00Z"));
            assertThat(game.getEndDate()).isEqualTo(Instant.parse("2027-03-14T11:15:00Z"));
        }

        @Test
        void aStartedGameMovedToAnotherZone_keepsItsMoments() {
            Game game = updatableGame();
            game.setGameStatus(GameStatus.COMPLETE);
            game.setEndDate(Instant.parse("2025-06-01T14:00:00Z"));

            moveToLosAngeles();

            assertThat(game.getTimeZone()).isEqualTo("America/Los_Angeles");
            assertThat(game.getStartDate()).isEqualTo(Instant.parse("2025-06-01T12:00:00Z"));
            assertThat(game.getEndDate()).isEqualTo(Instant.parse("2025-06-01T14:00:00Z"));
        }

        @Test
        void aPlannedGameMovedToTheNextDay_isStillTwoHoursLong() {
            Game game = updatableGame();
            game.setEndDate(Instant.parse("2025-06-01T14:00:00Z"));
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-02T18:00")));

            gameService.updateGame(request, TestConstants.principal(1L));

            assertThat(game.getStartDate()).isEqualTo(Instant.parse("2025-06-02T18:00:00Z"));
            assertThat(game.getEndDate()).isEqualTo(Instant.parse("2025-06-02T20:00:00Z"));
        }

        @Test
        void aPlannedGameMovedToAnotherZoneAndAnotherStart_isStillTwoHoursLong() {
            Game game = updatableGame();
            game.setEndDate(Instant.parse("2025-06-01T14:00:00Z"));
            UpdateGameRequest request = toLosAngeles();
            request.setLocalStart(ArgumentValue.ofNullable(LocalDateTime.parse("2025-06-02T18:00")));

            gameService.updateGame(request, TestConstants.principal(1L));

            assertThat(game.getStartDate()).isEqualTo(Instant.parse("2025-06-03T01:00:00Z"));
            assertThat(game.getEndDate()).isEqualTo(Instant.parse("2025-06-03T03:00:00Z"));
        }

        private void moveToLosAngeles() {
            gameService.updateGame(toLosAngeles(), TestConstants.principal(1L));
        }

        private UpdateGameRequest toLosAngeles() {
            Point point = new GeometryFactory().createPoint(new Coordinate(-118.24, 34.05));
            when(timeZoneAreaRepository.findTimeZoneAt(point)).thenReturn(Optional.of("America/Los_Angeles"));
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setPlace(ArgumentValue.ofNullable(new Place("A park", null, point, null)));
            return request;
        }

        private Game updatableGame() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            return game;
        }

        private Place named(String name) {
            return new Place(name, null, null, null);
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

        private void assertUpdateThrows(UpdateGameRequest request, Class<? extends RuntimeException> refusal) {
            assertThatThrownBy(() -> gameService.updateGame(request, TestConstants.principal(1L)))
                    .isInstanceOf(refusal);
        }
    }

    @Nested
    class DeleteGame {

        @BeforeEach
        void lockedLoadSeesTheSameGameAsFindById() {
            when(gameWriteGate.lockForWrite(anyLong()))
                    .thenAnswer(inv ->
                            gameRepository.findById(inv.<Long>getArgument(0)).map(GameParentLocks::locked));
        }

        @Test
        void deleteGame_locksBeforeReadCheck_thenRequiresDeleteOfTheLockedGame() {
            LockedGame locked = locked(createGame(1L, 1L));
            doReturn(Optional.of(locked)).when(gameWriteGate).lockForWrite(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);

            assertThat(gameService.deleteGame(1L, TestConstants.principal(1L))).isEqualTo(1L);

            InOrder order = inOrder(gameWriteGate, gameActions, gameCommands, permissionService);
            order.verify(gameWriteGate).lockForWrite(1L);
            order.verify(permissionService).hasPermission(any(), any(PermissionActionsOnResource.class));
            verifyRequired(order, GameAction.DELETE, locked);
            order.verify(gameCommands).deleteGames(List.of(locked));
        }

        @Test
        void delete_readOnly_owner_throwsGameReadOnly_nothingDeleted() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.READ);

            assertReadOnly(() -> gameService.deleteGame(1L, TestConstants.principal(1L)));
            verifyNoInteractions(gameCommands);
        }

        @Test
        void delete_missingGame_throwsResourceNotFound() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class, () -> gameService.deleteGame(999L, TestConstants.principal(1L)));
            verifyNoInteractions(permissionService, gameCommands);
        }
    }

    private Game createGame(Long id, Long createdBy) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setVisibility(GameVisibility.PUBLIC);
        AudienceOfGame.setAudience(game, GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setTimeZone("UTC");
        game.setCreatedBy(createdBy);
        return game;
    }

    private Game readOnlyLeagueGame(Long id) {
        Game game = createGame(id, 1L);
        LeagueOfGame.setLeagueId(game, 7L);
        when(gameRepository.findById(id)).thenReturn(Optional.of(game));
        LockedGame locked = lockedReadOnly(game);
        doReturn(Optional.of(locked)).when(gameWriteGate).lockForWrite(id);
        doThrow(new GameReadOnlyException()).when(gameActions).require(any(), same(locked), any());
        return game;
    }

    private void verifyRequired(InOrder order, GameAction action, LockedGame locked) {
        order.verify(gameActions)
                .require(eq(Set.of(GameQuestion.ofGame(1L, action))), same(locked), eq(TestConstants.principal(1L)));
    }

    private static void assertReadOnly(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(GameReadOnlyException.class);
    }

    private CreateGameRequest createGameRequest() {
        CreateGameRequest request = new CreateGameRequest();
        request.setLocalStart(LocalDateTime.parse("2025-06-01T12:00"));
        request.setTimeZone("UTC");
        request.setMetadata(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        request.setVisibility(GameVisibility.PUBLIC);
        request.setStatEntryMode(StatEntryMode.OPEN);
        return request;
    }

    private UpdateGameRequest createOmittedUpdateRequest(Long id) {
        UpdateGameRequest request = new UpdateGameRequest();
        request.setId(id);
        request.setLocalStart(ArgumentValue.omitted());
        request.setPlace(ArgumentValue.omitted());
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
