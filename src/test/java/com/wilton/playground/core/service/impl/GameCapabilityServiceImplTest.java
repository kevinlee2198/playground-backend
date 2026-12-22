package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.dto.GameCapabilities;
import com.wilton.playground.core.service.impl.GameCapabilityServiceImpl.GameChecks;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameCapabilityServiceImplTest {

    private static final Long VIEWER_ID = 7L;
    private static final Long OWNER_ID = 1L;
    private static final Long GAME_ID = 100L;

    private static final Map<String, Predicate<GameCapabilities>> FLAGS = Map.ofEntries(
            Map.entry("update", GameCapabilities::update),
            Map.entry("delete", GameCapabilities::delete),
            Map.entry("start", GameCapabilities::start),
            Map.entry("end", GameCapabilities::end),
            Map.entry("cancel", GameCapabilities::cancel),
            Map.entry("finalizeResults", GameCapabilities::finalizeResults),
            Map.entry("unfinalizeResults", GameCapabilities::unfinalizeResults),
            Map.entry("manageEditors", GameCapabilities::manageEditors),
            Map.entry("invite", GameCapabilities::invite),
            Map.entry("enterStats", GameCapabilities::enterStats),
            Map.entry("enterOwnStats", GameCapabilities::enterOwnStats),
            Map.entry("join", GameCapabilities::join),
            Map.entry("leave", GameCapabilities::leave),
            Map.entry("addParticipants", GameCapabilities::addParticipants),
            Map.entry("addMedia", GameCapabilities::addMedia),
            Map.entry("moderateMedia", GameCapabilities::moderateMedia));

    private static final List<String> OPEN_FLAGS = List.of("manageEditors", "addMedia", "moderateMedia");

    @Mock
    private GameRepository gameRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameParticipantUserIdResolver gameParticipantUserIdResolver;

    @Mock
    private GameInviteeResolver gameInviteeResolver;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private GamePermissionPrincipals gamePermissionPrincipals;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameResultPresence gameResultPresence;

    private GameCapabilityServiceImpl service;
    private PlaygroundPrincipal viewer;

    private final Set<String> denied = new HashSet<>();

    private final List<PermissionActionsOnResource> captured = new ArrayList<>();

    private final Map<Long, Game> gamesById = new HashMap<>();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameCapabilityServiceImpl(
                gameRepository,
                teamInstanceRepository,
                gameOwnershipResolver,
                gameParticipantUserIdResolver,
                gameInviteeResolver,
                gameMetadataService,
                gamePermissionPrincipals,
                permissionService,
                gameWriteGate,
                gameResultPresence);
        viewer = TestConstants.principal(VIEWER_ID);

        when(gamePermissionPrincipals.build(any(PlaygroundPrincipal.class)))
                .thenReturn(PermissionPrincipal.builder()
                        .id(VIEWER_ID.toString())
                        .roles(Set.of("user"))
                        .attributes(Map.of())
                        .build());
        when(gameOwnershipResolver.resolve(anyLong())).thenReturn(new GameOwnership(OWNER_ID, List.of()));
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong())).thenReturn(Set.of(OWNER_ID));
        when(gameInviteeResolver.resolve(anyLong())).thenReturn(new GameInvitees(List.of(), List.of()));
        when(gameRepository.findAllById(any())).thenAnswer(invocation -> {
            Iterable<Long> ids = invocation.getArgument(0);
            List<Game> found = new ArrayList<>();
            for (Long requested : ids) {
                if (gamesById.containsKey(requested)) {
                    found.add(gamesById.get(requested));
                }
            }
            return found;
        });
        stubParticipation(ParticipationType.TEAM);
        stubTeamRosterSizes(0);
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> requests = invocation.getArgument(1);
                    captured.addAll(requests);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
                    for (PermissionActionsOnResource request : requests) {
                        Map<PlaygroundResourceAction, Boolean> byAction = new HashMap<>();
                        for (PlaygroundResourceAction action : request.getResourceActions()) {
                            byAction.put(
                                    action,
                                    !denied.contains(request.getResource().getKind() + ":" + action)
                                            && !denied.contains(
                                                    request.getResource().getId() + ":" + action));
                        }
                        result.put(request.getResource(), byAction);
                    }
                    return result;
                });
    }

    private void stubParticipation(ParticipationType type) {
        stubParticipation(type, null);
    }

    private void stubParticipation(ParticipationType type, Integer maxTeamSize) {
        BasketballGameMetadata metadata = mock(BasketballGameMetadata.class);
        when(metadata.getParticipationType()).thenReturn(type);
        when(metadata.getMaxTeamSize()).thenReturn(maxTeamSize);
        when(gameMetadataService.getGameMetadata(any(Game.class))).thenReturn(metadata);
    }

    private void stubTeamRosterSizes(int... rosterSizes) {
        Game teamGame = new Game();
        teamGame.setId(GAME_ID);
        List<TeamInstance> teams = new ArrayList<>();
        for (int size : rosterSizes) {
            TeamInstance team = new TeamInstance();
            team.setGame(teamGame);
            Set<PlaygroundUser> roster = new HashSet<>();
            for (int i = 0; i < size; i++) {
                PlaygroundUser member = new PlaygroundUser();
                member.setId(1000L + i);
                roster.add(member);
            }
            team.setRoster(roster);
            teams.add(team);
        }
        when(teamInstanceRepository.findWithRosterByGame_IdIn(any())).thenReturn(teams);
    }

    private Game game(long id, GameStatus status) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(status);
        gamesById.put(id, game);
        return game;
    }

    private List<PermissionActionsOnResource> requestsOfKind(String kind) {
        return captured.stream()
                .filter(r -> r.getResource().getKind().equals(kind))
                .toList();
    }

    private static String stringAttribute(PermissionResource resource, String name) {
        PermissionAttribute attribute = resource.getAttributes().get(name);
        return attribute == null
                ? null
                : attribute.getAttributeValue().toValue().getStringValue();
    }

    @Test
    void anonymous_allFalse_noCerbosCall() {
        Game game = game(GAME_ID, GameStatus.SCHEDULED);

        Map<Long, GameCapabilities> result = service.capabilitiesFor(List.of(GAME_ID, 999L), null);

        assertThat(result).containsOnlyKeys(GAME_ID);
        assertThat(result.get(GAME_ID)).isEqualTo(GameCapabilities.none(game));
        verifyNoInteractions(permissionService);
    }

    @Test
    void singleHasPermissionCallForManyGames() {
        game(1L, GameStatus.SCHEDULED);
        game(2L, GameStatus.IN_PROGRESS);
        game(3L, GameStatus.COMPLETE);

        Map<Long, GameCapabilities> result = service.capabilitiesFor(List.of(1L, 2L, 3L), viewer);

        verify(permissionService, times(1)).hasPermission(any(PermissionPrincipal.class), anyList());
        assertThat(result).containsOnlyKeys(1L, 2L, 3L);
    }

    @Test
    void manyGames_resultsMapToTheirOwnGame_andResourceIdsAreUnique() {
        game(1L, GameStatus.SCHEDULED);
        game(2L, GameStatus.SCHEDULED);
        game(3L, GameStatus.SCHEDULED);
        denied.add("game:1:START");
        denied.add("game:3:START");
        denied.add("game:1:UPDATE");
        denied.add("game:2:UPDATE");

        Map<Long, GameCapabilities> result = service.capabilitiesFor(List.of(1L, 2L, 3L), viewer);

        assertThat(result.get(1L).start()).isFalse();
        assertThat(result.get(2L).start()).isTrue();
        assertThat(result.get(3L).start()).isFalse();
        assertThat(result.get(1L).update()).isFalse();
        assertThat(result.get(2L).update()).isFalse();
        assertThat(result.get(3L).update()).isTrue();
        assertThat(captured.stream()
                        .map(r -> r.getResource().getKind() + "/"
                                + r.getResource().getId())
                        .toList())
                .doesNotHaveDuplicates();
    }

    @Test
    void unknownGameIdsAreOmitted() {
        game(GAME_ID, GameStatus.SCHEDULED);

        assertThat(service.capabilitiesFor(List.of(GAME_ID, 999L), viewer)).containsOnlyKeys(GAME_ID);
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void stateGuards(GameStatus s) {
        game(GAME_ID, s);
        boolean terminal = s == GameStatus.CANCELLED || s == GameStatus.FORFEITED;

        GameCapabilities caps =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(caps.gameStatus()).isEqualTo(s);
        assertThat(caps.start()).isEqualTo(s == GameStatus.SCHEDULED);
        assertThat(caps.end()).isEqualTo(s == GameStatus.IN_PROGRESS);
        assertThat(caps.cancel()).isEqualTo(s == GameStatus.SCHEDULED);
        assertThat(caps.finalizeResults()).isEqualTo(s == GameStatus.COMPLETE);
        assertThat(caps.unfinalizeResults()).isEqualTo(s == GameStatus.FINALIZED);
        assertThat(caps.join()).isEqualTo(!terminal && s != GameStatus.FINALIZED);
        assertThat(caps.update()).isEqualTo(!terminal);
        assertThat(caps.delete()).isEqualTo(!terminal);
        assertThat(caps.addParticipants()).isEqualTo(!terminal);
        assertThat(caps.invite()).isEqualTo(!terminal && s != GameStatus.COMPLETE && s != GameStatus.FINALIZED);
        assertThat(caps.addMedia())
                .isEqualTo(s == GameStatus.IN_PROGRESS || s == GameStatus.COMPLETE || s == GameStatus.FINALIZED);
        assertThat(caps.manageEditors()).isTrue();
        assertThat(caps.moderateMedia()).isTrue();
    }

    @Test
    void cerbosDenial_clearsTheFlag() {
        game(GAME_ID, GameStatus.SCHEDULED);
        denied.add("game:UPDATE");
        denied.add("game:START");

        GameCapabilities caps =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(caps.update()).isFalse();
        assertThat(caps.start()).isFalse();
        assertThat(caps.cancel()).isTrue();
    }

    @Test
    void readDenied_allFlagsFalse_notReadable_andReadIsInTheBatch() {
        Game game = game(GAME_ID, GameStatus.SCHEDULED);
        denied.add("game:READ");

        GameCapabilities caps =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(caps).isEqualTo(GameCapabilities.none(game));
        assertThat(caps.readable()).isFalse();
        assertThat(requestsOfKind("game").get(0).getResourceActions()).contains(PlaygroundResourceAction.READ);
    }

    @Test
    void gameReadCheck_neverCarriesTheLink() {
        game(GAME_ID, GameStatus.COMPLETE).setOrigin(GameOrigin.LOGGED);

        service.capabilitiesFor(List.of(GAME_ID), viewer);

        PermissionResource read = requestsOfKind("game").getFirst().getResource();
        assertThat(stringAttribute(read, "game_origin")).isEqualTo("LOGGED");
        assertThat(read.getAttributes()
                        .get("link_access")
                        .getAttributeValue()
                        .toValue()
                        .getBoolValue())
                .isFalse();
    }

    @Test
    void readAllowed_isReadable() {
        game(GAME_ID, GameStatus.SCHEDULED);

        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .readable())
                .isTrue();
    }

    @Test
    void enterStats_usesStatResourceWithoutTarget_enterOwnStats_usesViewerTarget() {
        game(GAME_ID, GameStatus.IN_PROGRESS);
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong()))
                .thenReturn(Set.of(OWNER_ID, VIEWER_ID));

        service.capabilitiesFor(List.of(GAME_ID), viewer);

        List<PermissionActionsOnResource> statRequests = requestsOfKind("basketball-stats");
        assertThat(statRequests).hasSize(2);
        assertThat(statRequests)
                .allSatisfy(r -> assertThat(r.getResourceActions()).containsExactly(PlaygroundResourceAction.CREATE));
        assertThat(statRequests.stream().map(r -> r.getResource().getId()).distinct())
                .hasSize(2);
        List<String> targets = statRequests.stream()
                .map(r -> stringAttribute(r.getResource(), "target_user_id"))
                .toList();
        assertThat(targets).containsExactlyInAnyOrder(null, VIEWER_ID.toString());
    }

    @Test
    void enterStats_and_enterOwnStats_followTheirOwnStatRequest() {
        game(GAME_ID, GameStatus.IN_PROGRESS);
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong()))
                .thenReturn(Set.of(OWNER_ID, VIEWER_ID));
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> requests = invocation.getArgument(1);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
                    for (PermissionActionsOnResource request : requests) {
                        boolean anyPlayerStat = request.getResource().getKind().equals("basketball-stats")
                                && stringAttribute(request.getResource(), "target_user_id") == null;
                        Map<PlaygroundResourceAction, Boolean> byAction = new HashMap<>();
                        for (PlaygroundResourceAction action : request.getResourceActions()) {
                            byAction.put(action, !anyPlayerStat);
                        }
                        result.put(request.getResource(), byAction);
                    }
                    return result;
                });

        GameCapabilities caps =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(caps.enterStats()).isFalse();
        assertThat(caps.enterOwnStats()).isTrue();
    }

    @Test
    void enterOwnStats_falseForNonParticipant_evenIfCerbosAllows() {
        game(GAME_ID, GameStatus.IN_PROGRESS);

        GameCapabilities caps =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(caps.enterStats()).isTrue();
        assertThat(caps.enterOwnStats()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void statEntryFlags_followTheVerdictInEveryStatus(GameStatus status) {
        game(GAME_ID, status);
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong()))
                .thenReturn(Set.of(OWNER_ID, VIEWER_ID));

        GameCapabilities allowed =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);
        denied.add("basketball-stats:CREATE");
        GameCapabilities refused =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(allowed.enterStats()).isTrue();
        assertThat(allowed.enterOwnStats()).isTrue();
        assertThat(refused.enterStats()).isFalse();
        assertThat(refused.enterOwnStats()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void bothStatRequests_carryTheStatusAndWhetherAResultIsReported(GameStatus status) {
        game(1L, status);
        game(2L, status);
        when(gameResultPresence.gameIdsWithResult(any())).thenReturn(Set.of(2L));

        service.capabilitiesFor(List.of(1L, 2L), viewer);

        List<PermissionResource> statResources = requestsOfKind("basketball-stats").stream()
                .map(PermissionActionsOnResource::getResource)
                .toList();
        assertThat(statResources)
                .allSatisfy(resource ->
                        assertThat(stringAttribute(resource, "game_status")).isEqualTo(status.name()));
        assertThat(statResources)
                .extracting(PermissionResource::getId, GameCapabilityServiceImplTest::resultReported)
                .containsExactlyInAnyOrder(
                        tuple("stats-any:1", false),
                        tuple("stats-own:1", false),
                        tuple("stats-any:2", true),
                        tuple("stats-own:2", true));
        verify(gameResultPresence, times(1)).gameIdsWithResult(List.of(1L, 2L));
    }

    @Test
    void anonymous_noResultLookup() {
        game(GAME_ID, GameStatus.SCHEDULED);

        service.capabilitiesFor(List.of(GAME_ID), null);

        verifyNoInteractions(gameResultPresence);
    }

    private static boolean resultReported(PermissionResource resource) {
        return resource.getAttributes()
                .get("game_result_reported")
                .getAttributeValue()
                .toValue()
                .getBoolValue();
    }

    @Test
    void manageEditors_usesAddEditorAction() {
        game(GAME_ID, GameStatus.SCHEDULED);
        denied.add("game:ADD_EDITOR");

        GameCapabilities caps =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(caps.manageEditors()).isFalse();
        assertThat(caps.update()).isTrue();
        assertThat(requestsOfKind("game").get(0).getResourceActions())
                .containsExactlyInAnyOrder(
                        PlaygroundResourceAction.READ,
                        PlaygroundResourceAction.UPDATE,
                        PlaygroundResourceAction.DELETE,
                        PlaygroundResourceAction.START,
                        PlaygroundResourceAction.END,
                        PlaygroundResourceAction.CANCEL,
                        PlaygroundResourceAction.ADD_EDITOR,
                        PlaygroundResourceAction.SEND_INVITATION);
    }

    @Test
    void join_teamGame_usesTeamInstanceAddUserWithEmptyRoster() {
        game(GAME_ID, GameStatus.SCHEDULED);
        denied.add("team-instance:ADD_USER");

        GameCapabilities caps =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(caps.join()).isFalse();
        assertThat(caps.addParticipants()).isTrue();
        assertThat(requestsOfKind("individual-participant")).isEmpty();
        PermissionResource teamInstance = requestsOfKind("team-instance").get(0).getResource();
        assertThat(teamInstance.getAttributes().get("team_member_ids")).isNotNull();
        assertThat(teamInstance
                        .getAttributes()
                        .get("team_member_ids")
                        .getAttributeValue()
                        .toValue()
                        .getListValue()
                        .getValuesCount())
                .isZero();
        assertThat(stringAttribute(teamInstance, "target_user_id")).isEqualTo(VIEWER_ID.toString());
    }

    @Test
    void join_individualGame_usesIndividualParticipantCreateForViewer() {
        stubParticipation(ParticipationType.INDIVIDUAL);
        game(GAME_ID, GameStatus.SCHEDULED);
        denied.add("individual-participant:CREATE");

        GameCapabilities caps =
                service.capabilitiesFor(List.of(GAME_ID), viewer).get(GAME_ID);

        assertThat(caps.join()).isFalse();
        assertThat(caps.addParticipants()).isTrue();
        PermissionResource individual =
                requestsOfKind("individual-participant").get(0).getResource();
        assertThat(stringAttribute(individual, "participant_user_id")).isEqualTo(VIEWER_ID.toString());
        assertThat(requestsOfKind("team-instance").get(0).getResourceActions())
                .containsExactly(PlaygroundResourceAction.CREATE);
    }

    @Test
    void join_teamGame_falseWithoutAnyTeamInstance() {
        game(GAME_ID, GameStatus.SCHEDULED);
        when(teamInstanceRepository.findWithRosterByGame_IdIn(any())).thenReturn(List.of());

        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .join())
                .isFalse();
    }

    @Test
    void join_teamGame_falseWhenEveryTeamIsFull_trueWhenOneHasRoom() {
        stubParticipation(ParticipationType.TEAM, 2);
        game(GAME_ID, GameStatus.SCHEDULED);

        stubTeamRosterSizes(2, 2);
        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .join())
                .isFalse();

        stubTeamRosterSizes(2, 1);
        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .join())
                .isTrue();
    }

    @Test
    void join_falseWhenViewerAlreadyParticipates() {
        game(GAME_ID, GameStatus.SCHEDULED);
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong()))
                .thenReturn(Set.of(OWNER_ID, VIEWER_ID));

        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .join())
                .isFalse();
    }

    @Test
    void join_falseOnARecordedGame_forAManagerNotOnASide_teamAndSingles() {
        game(GAME_ID, GameStatus.COMPLETE).setResultRecordedAt(Instant.parse("2026-12-01T18:00:00Z"));

        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .join())
                .isFalse();

        stubParticipation(ParticipationType.INDIVIDUAL);
        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .join())
                .isFalse();
    }

    @Test
    void join_unchangedOnAPlannedCompleteGame_forAManagerNotOnASide() {
        game(GAME_ID, GameStatus.COMPLETE);

        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .join())
                .isTrue();

        stubParticipation(ParticipationType.INDIVIDUAL);
        assertThat(service.capabilitiesFor(List.of(GAME_ID), viewer)
                        .get(GAME_ID)
                        .join())
                .isTrue();
    }

    @Test
    void finalizeResults_falseOnARecordedGame_trueOnAPlannedCompleteOne() {
        game(1L, GameStatus.COMPLETE).setResultRecordedAt(Instant.parse("2026-12-01T18:00:00Z"));
        game(2L, GameStatus.COMPLETE);

        Map<Long, GameCapabilities> result = service.capabilitiesFor(List.of(1L, 2L), viewer);

        assertThat(result.get(1L).finalizeResults()).isFalse();
        assertThat(result.get(1L).update()).isTrue();
        assertThat(result.get(2L).finalizeResults()).isTrue();
    }

    @Test
    void mediaRequestIsGameLevel_noMediaCreator() {
        game(GAME_ID, GameStatus.IN_PROGRESS);

        service.capabilitiesFor(List.of(GAME_ID), viewer);

        PermissionActionsOnResource media = requestsOfKind("game_media").get(0);
        assertThat(media.getResourceActions())
                .containsExactlyInAnyOrder(PlaygroundResourceAction.CREATE, PlaygroundResourceAction.DELETE);
        assertThat(media.getResource().getAttributes()).doesNotContainKey("game_media_creator_id");
    }

    @Test
    void everyResourceInTheBatchHasADistinctId() {
        game(GAME_ID, GameStatus.IN_PROGRESS);

        service.capabilitiesFor(List.of(GAME_ID), viewer);

        List<String> keys = captured.stream()
                .map(r -> r.getResource().getKind() + "/" + r.getResource().getId())
                .toList();
        assertThat(keys).doesNotHaveDuplicates();
    }

    @Test
    void everySportWithStatsHasStatResource() {
        Set<SportType> expected = EnumSet.allOf(SportType.class);
        expected.remove(SportType.SOFTBALL);
        expected.remove(SportType.SWIM);

        assertThat(GameCapabilityServiceImpl.STAT_RESOURCE_BY_SPORT.keySet())
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void statResourceNamesExistInCerbosPolicies() throws IOException {
        Pattern resource = Pattern.compile("^\\s*resource:\\s*\"([^\"]+)\"", Pattern.MULTILINE);
        Set<String> policyResources = new HashSet<>();
        try (Stream<Path> files = Files.list(Path.of("cerbos/policies"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".yaml")).toList()) {
                Matcher matcher = resource.matcher(Files.readString(file));
                while (matcher.find()) {
                    policyResources.add(matcher.group(1));
                }
            }
        }

        assertThat(policyResources).containsAll(GameCapabilityServiceImpl.STAT_RESOURCE_BY_SPORT.values());
    }

    @Nested
    class ReadOnlyGames {

        @Test
        void capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag() {
            List<Long> ids = List.of(GAME_ID, 101L, 102L, 103L);
            game(GAME_ID, GameStatus.SCHEDULED);
            game(101L, GameStatus.IN_PROGRESS);
            game(102L, GameStatus.COMPLETE);
            game(103L, GameStatus.FINALIZED);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(101L)).thenReturn(Set.of(OWNER_ID, VIEWER_ID));
            Map<Long, GameCapabilities> writable = service.capabilitiesFor(ids, viewer);
            when(gameWriteGate.readOnlyGameIds(any())).thenReturn(Set.copyOf(ids));

            Map<Long, GameCapabilities> readOnly = service.capabilitiesFor(ids, viewer);

            for (String flag : GameCapabilityServiceImpl.FLAG_KINDS.keySet()) {
                assertThat(writable.values().stream().anyMatch(FLAGS.get(flag)))
                        .as("%s while writable", flag)
                        .isTrue();
                assertThat(readOnly.values().stream().noneMatch(FLAGS.get(flag)))
                        .as("%s while read-only", flag)
                        .isTrue();
            }
            for (Long id : ids) {
                for (String flag : OPEN_FLAGS) {
                    assertThat(FLAGS.get(flag).test(readOnly.get(id)))
                            .as("%s on game %d", flag, id)
                            .isEqualTo(FLAGS.get(flag).test(writable.get(id)));
                }
            }
            assertThat(readOnly.get(101L).addMedia()).isTrue();
            assertThat(readOnly.get(101L).manageEditors()).isTrue();
            assertThat(readOnly.get(101L).moderateMedia()).isTrue();
        }

        @Test
        void toCapabilities_eachMappedFlagFollowsItsOwnKind() {
            assertThat(GameCapabilityServiceImpl.FLAG_KINDS)
                    .containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
                            Map.entry("update", GameWriteKind.EDIT),
                            Map.entry("delete", GameWriteKind.DELETE),
                            Map.entry("start", GameWriteKind.START),
                            Map.entry("end", GameWriteKind.END),
                            Map.entry("cancel", GameWriteKind.CANCEL),
                            Map.entry("finalizeResults", GameWriteKind.FINALIZE),
                            Map.entry("unfinalizeResults", GameWriteKind.UNFINALIZE),
                            Map.entry("invite", GameWriteKind.INVITE),
                            Map.entry("enterStats", GameWriteKind.STATS),
                            Map.entry("enterOwnStats", GameWriteKind.STATS),
                            Map.entry("join", GameWriteKind.ROSTER),
                            Map.entry("addParticipants", GameWriteKind.ROSTER),
                            Map.entry("leave", GameWriteKind.ROSTER)));
            assertThat(GameCapabilityServiceImpl.FLAG_KINDS.values()).doesNotContain(GameWriteKind.SCORES);
            List<GameChecks> states = List.of(
                    teamChecks(1L, GameStatus.SCHEDULED, false),
                    teamChecks(2L, GameStatus.IN_PROGRESS, true),
                    teamChecks(3L, GameStatus.COMPLETE, true),
                    teamChecks(4L, GameStatus.FINALIZED, true));
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed = allowEverything(states);
            for (String flag : GameCapabilityServiceImpl.FLAG_KINDS.keySet()) {
                assertThat(states.stream()
                                .map(state -> GameCapabilityServiceImpl.toCapabilities(state, allowed, false, Set.of()))
                                .anyMatch(FLAGS.get(flag)))
                        .as("%s while writable", flag)
                        .isTrue();
            }

            for (GameChecks state : states) {
                GameCapabilities writable = GameCapabilityServiceImpl.toCapabilities(state, allowed, false, Set.of());
                for (GameWriteKind kind : GameWriteKind.values()) {
                    GameCapabilities frozen =
                            GameCapabilityServiceImpl.toCapabilities(state, allowed, true, EnumSet.of(kind));
                    for (Map.Entry<String, Predicate<GameCapabilities>> flag : FLAGS.entrySet()) {
                        boolean offeredByKind = GameCapabilityServiceImpl.FLAG_KINDS.get(flag.getKey()) == kind;
                        assertThat(flag.getValue().test(frozen))
                                .as(
                                        "%s on a %s game with only %s refused",
                                        flag.getKey(), state.game().getGameStatus(), kind)
                                .isEqualTo(!offeredByKind && flag.getValue().test(writable));
                    }
                }
            }
        }

        @Test
        void finalizeAndUnfinalize_doNotDependOnTheEditKind() {
            GameChecks complete = teamChecks(1L, GameStatus.COMPLETE, false);
            GameChecks finalized = teamChecks(2L, GameStatus.FINALIZED, false);
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed =
                    allowEverything(List.of(complete, finalized));

            GameCapabilities completeEditRefused =
                    GameCapabilityServiceImpl.toCapabilities(complete, allowed, true, EnumSet.of(GameWriteKind.EDIT));
            GameCapabilities finalizedEditRefused =
                    GameCapabilityServiceImpl.toCapabilities(finalized, allowed, true, EnumSet.of(GameWriteKind.EDIT));
            GameCapabilities completeFinalizeRefused = GameCapabilityServiceImpl.toCapabilities(
                    complete, allowed, true, EnumSet.of(GameWriteKind.FINALIZE));

            assertThat(completeEditRefused.update()).isFalse();
            assertThat(completeEditRefused.finalizeResults()).isTrue();
            assertThat(finalizedEditRefused.update()).isFalse();
            assertThat(finalizedEditRefused.unfinalizeResults()).isTrue();
            assertThat(completeFinalizeRefused.update()).isTrue();
            assertThat(completeFinalizeRefused.finalizeResults()).isFalse();
        }

        @Test
        void readOnly_stillOneCerbosBatch() {
            game(1L, GameStatus.SCHEDULED);
            game(2L, GameStatus.SCHEDULED);
            when(gameWriteGate.readOnlyGameIds(any())).thenReturn(Set.of(1L));

            service.capabilitiesFor(List.of(1L, 2L), viewer);

            verify(permissionService, times(1)).hasPermission(any(PermissionPrincipal.class), anyList());
            verify(gameWriteGate, times(1)).readOnlyGameIds(any());
        }

        @Test
        void anonymous_noReadOnlyLookup() {
            game(GAME_ID, GameStatus.SCHEDULED);

            service.capabilitiesFor(List.of(GAME_ID), null);

            verifyNoInteractions(gameWriteGate);
        }

        @Test
        void mixedBatch_onlyTheReadOnlyGameIsFrozen() {
            game(1L, GameStatus.SCHEDULED);
            game(2L, GameStatus.SCHEDULED);
            when(gameWriteGate.readOnlyGameIds(any())).thenReturn(Set.of(1L));

            Map<Long, GameCapabilities> result = service.capabilitiesFor(List.of(1L, 2L), viewer);

            assertThat(result.get(1L).update()).isFalse();
            assertThat(result.get(1L).start()).isFalse();
            assertThat(result.get(1L).manageEditors()).isTrue();
            assertThat(result.get(2L).update()).isTrue();
            assertThat(result.get(2L).start()).isTrue();
        }
    }

    @Nested
    class Leave {

        private boolean viewerMayLeave() {
            return service.capabilitiesFor(List.of(GAME_ID), viewer)
                    .get(GAME_ID)
                    .leave();
        }

        @Test
        void leave_teamGame_viewerOnATeam_trueWhenRemoveUserAllowed_falseWhenReadOnly() {
            game(GAME_ID, GameStatus.SCHEDULED);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong()))
                    .thenReturn(Set.of(OWNER_ID, VIEWER_ID));

            assertThat(viewerMayLeave()).isTrue();
            PermissionActionsOnResource self = requestsOfKind("team-instance").stream()
                    .filter(r -> r.getResource().getId().equals("team-instance:game-" + GAME_ID + ":self"))
                    .findFirst()
                    .orElseThrow();
            assertThat(self.getResourceActions()).containsExactly(PlaygroundResourceAction.REMOVE_USER);
            assertThat(self
                            .getResource()
                            .getAttributes()
                            .get("team_member_ids")
                            .getAttributeValue()
                            .toValue()
                            .getListValue()
                            .getValuesList()
                            .stream()
                            .map(value -> value.getStringValue())
                            .toList())
                    .containsExactly(VIEWER_ID.toString());
            assertThat(stringAttribute(self.getResource(), "target_user_id")).isEqualTo(VIEWER_ID.toString());

            denied.add("team-instance:game-" + GAME_ID + ":self:REMOVE_USER");
            assertThat(viewerMayLeave()).isFalse();

            denied.clear();
            when(gameWriteGate.readOnlyGameIds(any())).thenReturn(Set.of(GAME_ID));
            assertThat(viewerMayLeave()).isFalse();
        }

        @Test
        void leave_individualGame_viewerParticipant_trueWhenDeleteAllowed() {
            stubParticipation(ParticipationType.INDIVIDUAL);
            game(GAME_ID, GameStatus.SCHEDULED);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong()))
                    .thenReturn(Set.of(OWNER_ID, VIEWER_ID));

            assertThat(viewerMayLeave()).isTrue();
            PermissionActionsOnResource individual =
                    requestsOfKind("individual-participant").get(0);
            assertThat(individual.getResourceActions())
                    .containsExactlyInAnyOrder(PlaygroundResourceAction.CREATE, PlaygroundResourceAction.DELETE);
            assertThat(stringAttribute(individual.getResource(), "participant_user_id"))
                    .isEqualTo(VIEWER_ID.toString());
            assertThat(requestsOfKind("team-instance")).hasSize(1);

            denied.add("individual-participant:DELETE");
            assertThat(viewerMayLeave()).isFalse();
        }

        @ParameterizedTest
        @EnumSource(
                value = GameStatus.class,
                names = {"CANCELLED", "FORFEITED"})
        void leave_terminalTeamGame_viewerOnATeam_true(GameStatus terminal) {
            game(GAME_ID, terminal);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong()))
                    .thenReturn(Set.of(OWNER_ID, VIEWER_ID));

            assertThat(viewerMayLeave()).isTrue();
        }

        @Test
        void leave_finalizedGame_trueWhenCerbosAllows() {
            game(GAME_ID, GameStatus.FINALIZED);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(anyLong()))
                    .thenReturn(Set.of(OWNER_ID, VIEWER_ID));
            assertThat(viewerMayLeave()).isTrue();

            stubParticipation(ParticipationType.INDIVIDUAL);
            assertThat(viewerMayLeave()).isTrue();
        }

        @Test
        void leave_viewerNotOnTheGame_false() {
            game(GAME_ID, GameStatus.SCHEDULED);
            assertThat(viewerMayLeave()).isFalse();

            stubParticipation(ParticipationType.INDIVIDUAL);
            assertThat(viewerMayLeave()).isFalse();
        }
    }

    private static GameChecks teamChecks(long gameId, GameStatus status, boolean viewerParticipates) {
        Game game = new Game();
        game.setId(gameId);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(status);
        return new GameChecks(
                game,
                viewerParticipates,
                ParticipationType.TEAM,
                true,
                resource("game", gameId),
                resource("team-instance", gameId),
                resource("team-instance-self", gameId),
                null,
                resource("stats-any", gameId),
                resource("stats-own", gameId),
                resource("game-media", gameId));
    }

    private static PermissionResource resource(String kind, long gameId) {
        return PermissionResource.builder()
                .kind(kind)
                .id(kind + ":" + gameId)
                .attributes(Map.of())
                .build();
    }

    private static Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowEverything(
            List<GameChecks> checks) {
        Map<PlaygroundResourceAction, Boolean> everyAction = new HashMap<>();
        for (PlaygroundResourceAction action : PlaygroundResourceAction.values()) {
            everyAction.put(action, true);
        }
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed = new HashMap<>();
        for (GameChecks c : checks) {
            Stream.of(
                            c.gameResource(),
                            c.teamInstanceResource(),
                            c.selfTeamInstanceResource(),
                            c.statAnyResource(),
                            c.statOwnResource(),
                            c.mediaResource())
                    .forEach(resource -> allowed.put(resource, everyAction));
        }
        return allowed;
    }
}
