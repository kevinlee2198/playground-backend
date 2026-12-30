package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.wilton.playground.core.controller.dto.GameMediaGraphQLDto;
import com.wilton.playground.core.controller.dto.SideScoreGraphQLDto;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.integration.AbstractIntegrationTest;
import graphql.GraphQLContext;
import graphql.TypeResolutionEnvironment;
import graphql.execution.TypeResolutionParameters;
import graphql.language.Definition;
import graphql.language.ObjectTypeDefinition;
import graphql.parser.Parser;
import graphql.schema.GraphQLArgument;
import graphql.schema.GraphQLCompositeType;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLEnumValueDefinition;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLFieldsContainer;
import graphql.schema.GraphQLImplementingType;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLNonNull;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.GraphQLUnionType;
import graphql.schema.TypeResolver;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.RegexPatternTypeFilter;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.objenesis.ObjenesisStd;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.util.ClassUtils;

@Tag("conventions")
class SchemaConventionsTest extends AbstractIntegrationTest {

    static final Map<String, String> LEAGUE_GROUP_COMMUNITY_FIELDS = Map.ofEntries(
            Map.entry("Game.league", "GATED"),
            Map.entry("Game.group", "GATED"),
            Map.entry("Query.league", "GATED"),
            Map.entry("Query.group", "GATED"),
            Map.entry("LeagueArchivedNotification.league", "GATED"),
            Map.entry("MemberRemovedNotification.community", "GATED"),
            Map.entry("Invitation.owner", "GATED"),
            Map.entry("InviteLink.owner", "GATED"),
            Map.entry("Season.league", "PARENT_GATED"),
            Map.entry("GameSeries.group", "PARENT_GATED"),
            Map.entry("CreateLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("UpdateLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("ArchiveLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("CreateGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("UpdateGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("ArchiveGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("LeagueEdge.node", "CONNECTION"),
            Map.entry("GroupEdge.node", "CONNECTION"));

    private static final Set<String> GATED_TYPE_NAMES = Set.of("League", "Group", "Community");

    enum BlockTreatment {
        GAME_USER,
        PERSON,
        NULL_WHEN_HIDDEN,
        LEFT_OUT_WHEN_HIDDEN,
        NOT_REACHABLE_IN_A_BLOCK,
        SHOWN_ON_PURPOSE,
        INTERFACE,
        SHOWN
    }

    record UserFieldRule(BlockTreatment treatment, List<String> pinningTests) {}

    enum TextTreatment {
        ACCOUNT_OWN,
        NOT_AN_ACCOUNT,
        NULL_WHEN_HIDDEN,
        SERVER_VALUE,
        INTERFACE,
        SHOWN
    }

    record TextFieldRule(TextTreatment treatment, List<String> pinningTests) {}

    private static final Set<String> ROOT_TYPE_NAMES = Set.of("Query", "Mutation", "Subscription");

    private static final Set<String> NAME_OR_AUTHORED_TEXT_FIELD_NAMES = Set.of(
            "displayName", "username", "firstName", "lastName", "biography", "note", "reason", "content", "caption");

    private static final String ON_SIDES =
            "GameSidesReadIntegrationTest.OfATeamGame#everyViewer_readsTheSides_withWhoIsShownToThem";

    static final Map<String, TextFieldRule> TEXT_FIELDS = Map.ofEntries(
            text("Person.name", TextTreatment.NULL_WHEN_HIDDEN, ON_SIDES),
            shownText("GameSide.name"),
            shownText("GameSide.description"),
            text("User.username", TextTreatment.ACCOUNT_OWN),
            text("User.displayName", TextTreatment.ACCOUNT_OWN),
            text("User.firstName", TextTreatment.ACCOUNT_OWN),
            text("User.lastName", TextTreatment.ACCOUNT_OWN),
            text("User.biography", TextTreatment.ACCOUNT_OWN),
            text("CurrentUser.username", TextTreatment.ACCOUNT_OWN),
            text("CurrentUser.displayName", TextTreatment.ACCOUNT_OWN),
            text("CurrentUser.firstName", TextTreatment.ACCOUNT_OWN),
            text("CurrentUser.lastName", TextTreatment.ACCOUNT_OWN),
            text("CurrentUser.biography", TextTreatment.ACCOUNT_OWN),
            text("Guest.displayName", TextTreatment.NOT_AN_ACCOUNT),
            text(
                    "GameResultDisputedNotification.note",
                    TextTreatment.NULL_WHEN_HIDDEN,
                    "LeagueNotificationIntegrationTest#dispute_reporterBlockedDisputer_notificationDelivered_noteNull"),
            text("GameMedia.title", TextTreatment.INTERFACE),
            text("GameMedia.url", TextTreatment.INTERFACE),
            text("GameMedia.thumbnailUrl", TextTreatment.INTERFACE),
            text("Community.name", TextTreatment.INTERFACE),
            text("Game.shareToken", TextTreatment.SERVER_VALUE),
            text("GameSeries.rrule", TextTreatment.SERVER_VALUE),
            text("InviteLink.tokenPreview", TextTreatment.SERVER_VALUE),
            text("CreateInviteLinkResponse.token", TextTreatment.SERVER_VALUE),
            text("SendInvitationsResponse.skippedDuplicates", TextTreatment.SERVER_VALUE),
            text("Game.timeZone", TextTreatment.SERVER_VALUE),
            text("League.timezone", TextTreatment.SERVER_VALUE),
            text("Group.timezone", TextTreatment.SERVER_VALUE),
            shownText("GameIssueReportedNotification.note"),
            shownText("GameResultVoidedNotification.reason"),
            shownText("TextChatMessage.content"),
            shownText("MediaChatMessage.caption"),
            shownText("ImageMedia.title"),
            shownText("ImageMedia.url"),
            shownText("ImageMedia.thumbnailUrl"),
            shownText("VideoMedia.title"),
            shownText("VideoMedia.url"),
            shownText("VideoMedia.thumbnailUrl"),
            shownText("VideoMedia.embedUrl"),
            shownText("LinkMedia.title"),
            shownText("LinkMedia.url"),
            shownText("LinkMedia.thumbnailUrl"),
            shownText("GroupChatRoom.name"),
            shownText("Game.description"),
            shownText("Game.court"),
            shownText("GameSeries.name"),
            shownText("GameSeries.court"),
            shownText("Season.name"),
            shownText("Group.name"),
            shownText("Group.description"),
            shownText("Group.sportSubtype"),
            shownText("League.name"),
            shownText("League.description"),
            shownText("League.sportSubtype"),
            shownText("LeagueTeam.name"),
            shownText("LeagueTeam.color"),
            shownText("Organization.name"),
            shownText("Organization.description"),
            shownText("Invitation.email"),
            shownText("InvitePreview.ownerName"),
            shownText("LeagueArchivedNotification.leagueName"),
            shownText("MemberRemovedNotification.communityName"));

    private static Map.Entry<String, TextFieldRule> text(
            String field, TextTreatment treatment, String... pinningTests) {
        return Map.entry(field, new TextFieldRule(treatment, List.of(pinningTests)));
    }

    private static Map.Entry<String, TextFieldRule> shownText(String field) {
        return text(field, TextTreatment.SHOWN);
    }

    private static final String ON_SHARED_GAMES = "BlockedUsersOnSharedGamesIntegrationTest#";

    static final Map<String, UserFieldRule> USER_FIELDS = Map.ofEntries(
            pinned("GameAthlete.person", BlockTreatment.PERSON, ON_SIDES),
            pinned(
                    "Member.person",
                    BlockTreatment.PERSON,
                    "MembersIntegrationTest" + "#somebodyInABlock_isListedWithoutNameAndAccount_onBothSides"),
            pinned(
                    "LeagueTeamRoster.person",
                    BlockTreatment.PERSON,
                    "TypedMembersIntegrationTest" + "#somebodyInABlock_isOnTheTeamWithoutNameAndAccount"),
            pinned("Person.user", BlockTreatment.NULL_WHEN_HIDDEN, ON_SIDES),
            pinned(
                    "GameRecording.recordedBy",
                    BlockTreatment.NULL_WHEN_HIDDEN,
                    ON_SHARED_GAMES + "recorderBlocksViewer_recordedByIsNull"),
            pinned(
                    "Game.selfRemovedUsers",
                    BlockTreatment.LEFT_OUT_WHEN_HIDDEN,
                    ON_SHARED_GAMES + "ownerBlocksLeaver_leftOut_unblockedLeaverStillListed"),
            pinned(
                    "Query.user",
                    BlockTreatment.NOT_REACHABLE_IN_A_BLOCK,
                    "UserIntegrationTest.UserQuery#someoneInABlock_isAnsweredLikeAMissingPerson"),
            pinned(
                    "FollowRequest.requester",
                    BlockTreatment.NOT_REACHABLE_IN_A_BLOCK,
                    "FollowRequestIntegrationTest.BlockWithPendingRequest#blockUserWithPendingRequest_deletesRequest"),
            pinned(
                    "FollowRequest.target",
                    BlockTreatment.NOT_REACHABLE_IN_A_BLOCK,
                    "FollowRequestIntegrationTest.BlockWithPendingRequest#blockUserWithPendingRequest_deletesRequest"),
            pinned(
                    "FollowUserResponse.user",
                    BlockTreatment.NOT_REACHABLE_IN_A_BLOCK,
                    "PeopleActionsIntegrationTest#aBlockedPersonAndAMissingPerson_getTheSameAnswer"),
            pinned(
                    "ViewerFollowingUsers.nodes",
                    BlockTreatment.NOT_REACHABLE_IN_A_BLOCK,
                    "FeedIntegrationTest.ViewerFollowingUsers#viewerBlocksSomeoneTheyFollow_thatPersonIsNotInNodes"),
            mediaAdder("ImageMedia.addedBy"),
            mediaAdder("LinkMedia.addedBy"),
            mediaAdder("VideoMedia.addedBy"),
            pinned(
                    "Follow.follower",
                    BlockTreatment.SHOWN_ON_PURPOSE,
                    "FollowIntegrationTest.FollowListsAcrossABlock#viewerReadsUsersFollowers_personInABlockNotListed",
                    "FollowBlockRaceIntegrationTest#blockHolds_approveWaits_refused_noFollow"),
            pinned(
                    "Follow.following",
                    BlockTreatment.SHOWN_ON_PURPOSE,
                    "FollowIntegrationTest.FollowListsAcrossABlock#viewerReadsUsersFollowing_personInABlockNotListed"),
            pinned(
                    "UserEdge.node",
                    BlockTreatment.SHOWN_ON_PURPOSE,
                    "UserSearchPagingIntegrationTest#theCallerAndBlockedUsers_stayExcludedOnLaterPages"),
            interfaceField("Edge.node"),
            interfaceField("HasUser.user"),
            interfaceField("GameMedia.addedBy"),
            shown("AddedToGameNotification.addedBy"),
            statsUser("BaseballBattingStats.user"),
            statsUser("BaseballFieldingStats.user"),
            statsUser("BaseballPitchingStats.user"),
            statsUser("BasketballStats.user"),
            shown("ChatRoomMember.user"),
            shown("FollowRequestApprovedNotification.approver"),
            shown("FollowRequestReceivedNotification.requester"),
            statsUser("FootballDefensiveStats.user"),
            statsUser("FootballOffensiveStats.user"),
            statsUser("FootballSpecialTeamsStats.user"),
            shown("GameInvitation.invitee"),
            shown("GameInvitation.inviter"),
            shown("GameInvitationReceivedNotification.inviter"),
            shown("GameIssueReportedNotification.reporter"),
            shown("GameMember.user"),
            shown("GameResult.confirmedBy"),
            shown("GameResult.reportedBy"),
            shown("GameResultConfirmedNotification.confirmedBy"),
            shown("GameResultDisputedNotification.disputedBy"),
            shown("GameResultReportedNotification.reporter"),
            shown("GameResultVoidedNotification.voidedBy"),
            shown("Group.createdBy"),
            shown("Invitation.acceptedBy"),
            shown("Invitation.invitedBy"),
            shown("Invitation.invitee"),
            shown("InvitationAcceptedNotification.acceptedBy"),
            shown("InvitationDeclinedNotification.declinedBy"),
            shown("InvitationReceivedNotification.inviter"),
            shown("InviteLink.createdBy"),
            shown("InviteLink.revokedBy"),
            shown("InviteLinkRedeemedNotification.redeemedBy"),
            shown("InvitePreview.displayAdmins"),
            shown("InvitePreview.invitedByUser"),
            shown("League.createdBy"),
            shown("LeagueArchivedNotification.archivedBy"),
            shown("LeagueTeam.captain"),
            shown("MediaChatMessage.user"),
            shown("MemberJoinedChatMessage.member"),
            shown("MemberLeftChatMessage.member"),
            shown("MemberRemovedNotification.removedBy"),
            shown("NewFollowerNotification.follower"),
            shown("Organization.createdBy"),
            statsUser("PickleballStats.user"),
            statsUser("SoccerStats.user"),
            statsUser("TennisStats.user"),
            shown("TextChatMessage.user"),
            shown("UserChatMessage.user"),
            statsUser("VolleyballStats.user"));

    private static final Set<BlockTreatment> HIDING_TREATMENTS =
            Set.of(BlockTreatment.GAME_USER, BlockTreatment.NULL_WHEN_HIDDEN, BlockTreatment.LEFT_OUT_WHEN_HIDDEN);

    private static Map.Entry<String, UserFieldRule> pinned(
            String field, BlockTreatment treatment, String... pinningTests) {
        return Map.entry(field, new UserFieldRule(treatment, List.of(pinningTests)));
    }

    private static Map.Entry<String, UserFieldRule> mediaAdder(String field) {
        return pinned(
                field,
                BlockTreatment.NOT_REACHABLE_IN_A_BLOCK,
                "GameMediaIntegrationTest.Authorization#blockedUserMedia_isExcludedFromGameMedia",
                "GameMediaIntegrationTest.Authorization"
                        + "#aLinkSomeoneElseAdded_isReturnedWithThem_andWithoutAnItemOnceInABlock");
    }

    private static Map.Entry<String, UserFieldRule> statsUser(String field) {
        return pinned(
                field,
                BlockTreatment.GAME_USER,
                "StatsHiddenPlayersGraphQlTest#rowOfSomeoneInABlock_showsTheHandleOfItsGame");
    }

    private static Map.Entry<String, UserFieldRule> shown(String field) {
        return Map.entry(field, new UserFieldRule(BlockTreatment.SHOWN, List.of()));
    }

    private static Map.Entry<String, UserFieldRule> interfaceField(String field) {
        return Map.entry(field, new UserFieldRule(BlockTreatment.INTERFACE, List.of()));
    }

    static final Set<String> EXPLICITLY_RESOLVED = Set.of(
            "SideScore",
            "ChatRoom",
            "ChatMessage",
            "UserChatMessage",
            "SystemChatMessage",
            "GameEvent",
            "Resource",
            "Notification",
            "GameMedia");

    static final Set<String> DEFAULT_RESOLVED_INTERFACES =
            Set.of("Error", "AuthorizationError", "Community", "ChatEvent", "ChatRoomEvent", "ChatMessageEvent");

    static final Set<String> RESULT_SUFFIX_ALLOWLIST = Set.of("GameResult");

    static final Pattern TOKEN_OR_SECRET_FIELD = Pattern.compile("token|secret", Pattern.CASE_INSENSITIVE);

    static final Set<String> TOKEN_OR_SECRET_FIELD_ALLOWLIST = Set.of(
            "InviteLink.tokenPreview", "CreateInviteLinkResponse.token", "Mutation.rotateIcalToken", "Game.shareToken");

    static final Map<String, Supplier<Object>> EXPLICIT_RESOLVER_SAMPLES = Map.of(
            "PointsScore", () -> new SideScoreGraphQLDto.Points(0),
            "SetsScore", () -> new SideScoreGraphQLDto.Sets(0, List.of()),
            "TennisScore", () -> new SideScoreGraphQLDto.Tennis(0, List.of()),
            "ImageMedia", () -> gameMediaOfType(MediaType.IMAGE),
            "VideoMedia", () -> gameMediaOfType(MediaType.VIDEO),
            "LinkMedia", () -> gameMediaOfType(MediaType.LINK));

    static final Map<String, String> SELF_SERVICE_MUTATIONS =
            Map.of("redeemInviteLink", "redeem is granted to any authenticated user with a valid token");

    static final Map<String, String> DENIAL_HANDLED_MUTATIONS = Map.of(
            "createGameFromSeriesOccurrence",
                    "not-found: game_series.yaml read == act, SeriesAccess.lockAsMemberOfActiveGroup ->"
                            + " GameSeriesNotFoundError",
            "reportGameIssue", "not-found: only a game read check, collapsed by GameIssueReportServiceImpl",
            "createScheduledGames",
                    "typed per row: each CreateScheduledGameResult row carries InsufficientLeagueRoleError");

    private static final List<String> LEAGUE_GROUP_INVITE_SCHEMA_DIRECTORIES = List.of("league", "group", "invite");

    private static final String DTO_SUFFIX = "GraphQLDto";

    private static GameMediaGraphQLDto gameMediaOfType(MediaType type) {
        GameMediaGraphQLDto dto = new GameMediaGraphQLDto();
        dto.setType(type);
        return dto;
    }

    @Autowired
    private GraphQlSource graphQlSource;

    private Set<String> fieldsWhoseTypeMatches(Predicate<GraphQLNamedType> fieldType) {
        Set<String> found = new HashSet<>();
        for (GraphQLNamedType type : graphQlSource.schema().getAllTypesAsList()) {
            if (!(type instanceof GraphQLFieldsContainer container)
                    || type.getName().startsWith("__")) {
                continue;
            }
            for (GraphQLFieldDefinition field : container.getFieldDefinitions()) {
                if (fieldType.test(GraphQLTypeUtil.unwrapAll(field.getType()))) {
                    found.add(container.getName() + "." + field.getName());
                }
            }
        }
        return found;
    }

    @Nested
    class ReadGatedFields {

        @Test
        void everyLeagueGroupOrCommunityTypedFieldIsClassified() {
            Set<String> found = fieldsWhoseTypeMatches(type -> GATED_TYPE_NAMES.contains(type.getName()));

            assertThat(found)
                    .as("A League/Group/Community-typed field was added or removed: classify it in"
                            + " LEAGUE_GROUP_COMMUNITY_FIELDS (and gate its resolver if it is GATED)")
                    .containsExactlyInAnyOrderElementsOf(LEAGUE_GROUP_COMMUNITY_FIELDS.keySet());
        }
    }

    @Nested
    class BlockedUsers {

        @Test
        void everyFieldThatCanReturnAUserIsClassified() {
            assertThat(fieldsThatCanReturnAUser())
                    .as("A field that can return a User or a Person was added or removed. Classify it in USER_FIELDS."
                            + " SHOWN is a backlog entry, not a decision that it is safe: let the resolver ask"
                            + " PersonDisplay unless the person cannot be in a block with the viewer there.")
                    .containsExactlyInAnyOrderElementsOf(USER_FIELDS.keySet());
        }

        @Test
        void gameUserFieldsAreUnionsWithHiddenUser() {
            List<String> offenders = fieldsTreatedAs(BlockTreatment.GAME_USER).stream()
                    .filter(name ->
                            !(GraphQLTypeUtil.unwrapAll(fieldNamed(name).getType()) instanceof GraphQLUnionType union
                                    && hasMember(union, "User")
                                    && hasMember(union, "HiddenUser")))
                    .toList();

            assertThat(offenders)
                    .as("GAME_USER fields must return a union of User and HiddenUser")
                    .isEmpty();
        }

        @Test
        void fieldsReturningAPersonAreNeverNull_andNamedAsSuch() {
            assertThat(fieldsTreatedAs(BlockTreatment.PERSON))
                    .as("A field that returns a Person must be classified PERSON, and no other field")
                    .containsExactlyInAnyOrderElementsOf(fieldsWhoseTypeMatches(BlockedUsers::isPerson))
                    .allSatisfy(name -> assertThat(
                                    GraphQLTypeUtil.simplePrint(fieldNamed(name).getType()))
                            .as("%s: what is not shown is null inside the Person, not the Person", name)
                            .isEqualTo("Person!"));
        }

        @Test
        void person_hasExactlyANameAndAUser_bothNullable() {
            assertThat(graphQlSource.schema().getObjectType("Person").getFieldDefinitions())
                    .as("Nothing on a Person tells why a name is missing, and no id says who it is")
                    .extracting(field -> field.getName() + ": " + GraphQLTypeUtil.simplePrint(field.getType()))
                    .containsExactlyInAnyOrder("name: String", "user: User");
        }

        @Test
        void nullWhenHiddenFieldsAreNullable() {
            List<String> offenders = fieldsTreatedAs(BlockTreatment.NULL_WHEN_HIDDEN).stream()
                    .filter(name -> !GraphQLTypeUtil.simplePrint(
                                    fieldNamed(name).getType())
                            .equals("User"))
                    .toList();

            assertThat(offenders)
                    .as("NULL_WHEN_HIDDEN fields must be a nullable User")
                    .isEmpty();
        }

        @Test
        void leftOutFieldsAreLists() {
            List<String> offenders = fieldsTreatedAs(BlockTreatment.LEFT_OUT_WHEN_HIDDEN).stream()
                    .filter(name -> !GraphQLTypeUtil.isList(
                            GraphQLTypeUtil.unwrapNonNull(fieldNamed(name).getType())))
                    .toList();

            assertThat(offenders)
                    .as("LEFT_OUT_WHEN_HIDDEN fields must be lists")
                    .isEmpty();
        }

        @Test
        void hiddenUserIsOnlyInGameUserUnions() {
            List<String> unionsWithHiddenUser = graphQlSource.schema().getAllTypesAsList().stream()
                    .filter(type -> type instanceof GraphQLUnionType union && hasMember(union, "HiddenUser"))
                    .map(GraphQLNamedType::getName)
                    .toList();

            assertThat(unionsWithHiddenUser).containsExactly("GameUser");
            assertThat(fieldsWhoseTypeMatches(fieldType -> fieldType.getName().equals("HiddenUser")))
                    .as("HiddenUser is only reached through a union with User; these fields return it directly")
                    .isEmpty();
        }

        @Test
        void fieldsReturningAUnionWithHiddenUserAreGameUser() {
            List<String> offenders =
                    fieldsWhoseTypeMatches(fieldType ->
                                    fieldType instanceof GraphQLUnionType union && hasMember(union, "HiddenUser"))
                            .stream()
                            .filter(name -> !USER_FIELDS.containsKey(name)
                                    || USER_FIELDS.get(name).treatment() != BlockTreatment.GAME_USER)
                            .sorted()
                            .toList();

            assertThat(offenders)
                    .as("A field that returns a union with HiddenUser must be classified GAME_USER")
                    .isEmpty();
        }

        @Test
        void fieldsDocumentingABlockHaveAHidingTreatment() {
            List<String> offenders = USER_FIELDS.entrySet().stream()
                    .filter(entry ->
                            !HIDING_TREATMENTS.contains(entry.getValue().treatment()))
                    .map(Map.Entry::getKey)
                    .filter(this::saysThatSomeoneCanBeHidden)
                    .sorted()
                    .toList();

            assertThat(offenders)
                    .as("A field whose description says \"in a block\" or \"not shown to you\" must be classified"
                            + " GAME_USER, NULL_WHEN_HIDDEN or LEFT_OUT_WHEN_HIDDEN")
                    .isEmpty();
        }

        @Test
        void hiddenUser_hasExactlyTheIdField() {
            GraphQLSchema schema = graphQlSource.schema();

            assertThat(schema.getObjectType("HiddenUser").getFieldDefinitions())
                    .extracting(GraphQLFieldDefinition::getName)
                    .containsExactly("id");
            assertThat(((GraphQLUnionType) schema.getType("GameUser")).getTypes())
                    .extracting(GraphQLNamedType::getName)
                    .containsExactlyInAnyOrder("User", "HiddenUser");
        }

        @Test
        void hiddenFieldsDocumentTheBlock() {
            List<String> offenders = USER_FIELDS.entrySet().stream()
                    .filter(entry -> HIDING_TREATMENTS.contains(entry.getValue().treatment()))
                    .map(Map.Entry::getKey)
                    .filter(name -> !saysThatSomeoneCanBeHidden(name))
                    .toList();

            assertThat(offenders)
                    .as("A field that hides someone must say \"in a block\" or \"not shown to you\" in its description")
                    .isEmpty();
        }

        private boolean saysThatSomeoneCanBeHidden(String field) {
            String description = fieldNamed(field).getDescription();
            return description != null
                    && (description.contains("in a block") || description.contains("not shown to you"));
        }

        @Test
        void everyPinnedTreatmentNamesAnExistingTest() {
            Map<String, List<String>> pins = new HashMap<>();
            USER_FIELDS.forEach((field, rule) -> {
                if (rule.treatment() != BlockTreatment.SHOWN && rule.treatment() != BlockTreatment.INTERFACE) {
                    pins.put(field, rule.pinningTests());
                }
            });
            TEXT_FIELDS.forEach((field, rule) -> {
                if (rule.treatment() == TextTreatment.NULL_WHEN_HIDDEN) {
                    pins.put(field, rule.pinningTests());
                }
            });
            Map<String, Class<?>> testClasses = testClassesNamed(pins.values().stream()
                    .flatMap(List::stream)
                    .map(test -> test.split("[.#]")[0])
                    .collect(Collectors.toSet()));

            List<String> offenders = pins.entrySet().stream()
                    .filter(entry -> entry.getValue().isEmpty()
                            || !entry.getValue().stream().allMatch(test -> namesAnExistingTest(test, testClasses)))
                    .map(Map.Entry::getKey)
                    .sorted()
                    .toList();

            assertThat(offenders)
                    .as(
                            "Every user field rule other than SHOWN or INTERFACE, and every NULL_WHEN_HIDDEN text field, names"
                                    + " existing tests as Outer.Inner#method")
                    .isEmpty();
        }

        @Test
        void interfaceTreatmentIsOnlyOnInterfaceFields() {
            Stream<String> textInterfaceFields = TEXT_FIELDS.entrySet().stream()
                    .filter(entry -> entry.getValue().treatment() == TextTreatment.INTERFACE)
                    .map(Map.Entry::getKey);
            List<String> offenders = Stream.concat(
                            fieldsTreatedAs(BlockTreatment.INTERFACE).stream(), textInterfaceFields)
                    .filter(name ->
                            !(graphQlSource.schema().getType(name.split("\\.")[0]) instanceof GraphQLInterfaceType))
                    .toList();

            assertThat(offenders)
                    .as("INTERFACE labels a field declared on an interface; its implementers are classified one by one")
                    .isEmpty();
        }

        @Test
        void everyTextFieldNearAPersonOrNamedLikeAName_isClassified() {
            Set<String> typesWithAUserField = nonRootTypesOf(fieldsThatCanReturnAUser());
            Set<String> typesCarryingAPerson = new HashSet<>(typesWithAUserField);
            typesCarryingAPerson.addAll(nonRootTypesOf(fieldsWhoseTypeMatches(fieldType ->
                    typesWithAUserField.contains(nodeTypeIfConnection(fieldType).getName()))));
            Set<String> found = new HashSet<>();
            for (GraphQLNamedType type : graphQlSource.schema().getAllTypesAsList()) {
                if (type instanceof GraphQLFieldsContainer container
                        && !type.getName().startsWith("__")
                        && !isAnError(type)) {
                    boolean carriesAPerson = typesCarryingAPerson.contains(type.getName());
                    container.getFieldDefinitions().stream()
                            .filter(field -> NAME_OR_AUTHORED_TEXT_FIELD_NAMES.contains(field.getName())
                                    || carriesAPerson
                                            && isString(field)
                                            && !field.getName().equals("cursor"))
                            .forEach(field -> found.add(type.getName() + "." + field.getName()));
                }
            }

            assertThat(found)
                    .as("A String field on a type that carries a person (in a field of its own, or one step out through"
                            + " an object, list or connection), or a field named like a name or authored text, was added"
                            + " or removed. Classify it in TEXT_FIELDS. SHOWN is a backlog entry, not a decision that"
                            + " the text is safe to show someone in a block with its author.")
                    .containsExactlyInAnyOrderElementsOf(TEXT_FIELDS.keySet());
        }

        @Test
        void nullWhenHiddenTextFieldsAreNullable() {
            List<String> offenders = TEXT_FIELDS.entrySet().stream()
                    .filter(entry -> entry.getValue().treatment() == TextTreatment.NULL_WHEN_HIDDEN)
                    .map(Map.Entry::getKey)
                    .filter(name -> fieldNamed(name).getType() instanceof GraphQLNonNull)
                    .toList();

            assertThat(offenders)
                    .as("NULL_WHEN_HIDDEN text fields must be nullable")
                    .isEmpty();
        }

        private Set<String> fieldsThatCanReturnAUser() {
            Set<String> userInterfaces = graphQlSource.schema().getObjectType("User").getInterfaces().stream()
                    .map(GraphQLNamedType::getName)
                    .collect(Collectors.toSet());
            return fieldsWhoseTypeMatches(fieldType -> fieldType.getName().equals("User")
                    || isPerson(fieldType)
                    || fieldType instanceof GraphQLUnionType union && hasMember(union, "User")
                    || fieldType instanceof GraphQLInterfaceType && userInterfaces.contains(fieldType.getName()));
        }

        private static boolean isPerson(GraphQLNamedType type) {
            return type.getName().equals("Person");
        }

        private static Set<String> nonRootTypesOf(Set<String> qualifiedFields) {
            return qualifiedFields.stream()
                    .map(field -> field.split("\\.")[0])
                    .filter(type -> !ROOT_TYPE_NAMES.contains(type))
                    .collect(Collectors.toSet());
        }

        private static GraphQLNamedType nodeTypeIfConnection(GraphQLNamedType type) {
            if (!(type instanceof GraphQLObjectType object) || !implementsInterface(object, "Connection")) {
                return type;
            }
            GraphQLFieldsContainer edge = (GraphQLFieldsContainer)
                    GraphQLTypeUtil.unwrapAll(object.getFieldDefinition("edges").getType());
            return GraphQLTypeUtil.unwrapAll(edge.getFieldDefinition("node").getType());
        }

        private static boolean isString(GraphQLFieldDefinition field) {
            return GraphQLTypeUtil.unwrapAll(field.getType()).getName().equals("String");
        }

        private static boolean isAnError(GraphQLNamedType type) {
            return type.getName().equals("Error")
                    || type instanceof GraphQLImplementingType implementing
                            && implementsInterface(implementing, "Error");
        }

        private static boolean implementsInterface(GraphQLImplementingType type, String interfaceName) {
            return type.getInterfaces().stream()
                    .anyMatch(anInterface -> anInterface.getName().equals(interfaceName));
        }

        private static boolean hasMember(GraphQLUnionType union, String memberName) {
            return union.getTypes().stream().anyMatch(member -> member.getName().equals(memberName));
        }

        private static List<String> fieldsTreatedAs(BlockTreatment treatment) {
            return USER_FIELDS.entrySet().stream()
                    .filter(entry -> entry.getValue().treatment() == treatment)
                    .map(Map.Entry::getKey)
                    .toList();
        }

        private GraphQLFieldDefinition fieldNamed(String qualifiedName) {
            String[] typeAndField = qualifiedName.split("\\.");
            GraphQLFieldsContainer container =
                    (GraphQLFieldsContainer) graphQlSource.schema().getType(typeAndField[0]);
            return container.getFieldDefinition(typeAndField[1]);
        }

        private static boolean namesAnExistingTest(String pinningTest, Map<String, Class<?>> testClasses) {
            if (!pinningTest.contains("#")) {
                return false;
            }
            String[] classAndMethod = pinningTest.split("#", 2);
            String[] classNames = classAndMethod[0].split("\\.");
            Class<?> testClass = testClasses.get(classNames[0]);
            for (int i = 1; i < classNames.length && testClass != null; i++) {
                String nestedName = classNames[i];
                testClass = Arrays.stream(testClass.getDeclaredClasses())
                        .filter(nested -> nested.getSimpleName().equals(nestedName))
                        .findFirst()
                        .orElse(null);
            }
            return testClass != null
                    && Arrays.stream(testClass.getDeclaredMethods())
                            .anyMatch(method -> method.getName().equals(classAndMethod[1])
                                    && (method.isAnnotationPresent(Test.class)
                                            || method.isAnnotationPresent(ParameterizedTest.class)));
        }

        private Map<String, Class<?>> testClassesNamed(Set<String> simpleNames) {
            ClassPathScanningCandidateComponentProvider scanner =
                    new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter((reader, factory) -> {
                String className = reader.getClassMetadata().getClassName();
                return simpleNames.contains(className.substring(className.lastIndexOf('.') + 1));
            });
            Map<String, Class<?>> bySimpleName = new HashMap<>();
            for (BeanDefinition candidate : scanner.findCandidateComponents("com.wilton.playground")) {
                Class<?> clazz;
                try {
                    clazz = Class.forName(
                            candidate.getBeanClassName(), false, getClass().getClassLoader());
                } catch (ClassNotFoundException e) {
                    throw new IllegalStateException(e);
                }
                if (clazz.getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .getPath()
                        .contains("/test/")) {
                    bySimpleName.put(clazz.getSimpleName(), clazz);
                }
            }
            return bySimpleName;
        }
    }

    @Nested
    class NotificationObjects {

        private static final Set<String> REACHED_FROM_A_NOTIFICATION = Set.of("NotificationEvent", "GameInvitation");

        @Test
        void objectFieldsOnNotificationsAreNullable() {
            GraphQLSchema schema = graphQlSource.schema();
            List<String> offenders = Stream.concat(
                            schema.getImplementations(schema.getTypeAs("Notification")).stream(),
                            REACHED_FROM_A_NOTIFICATION.stream().map(schema::getObjectType))
                    .flatMap(type -> type.getFieldDefinitions().stream()
                            .filter(field -> field.getType() instanceof GraphQLNonNull nonNull
                                    && nonNull.getWrappedType() instanceof GraphQLCompositeType)
                            .map(field -> type.getName() + "." + field.getName()))
                    .filter(name -> !USER_FIELDS.containsKey(name))
                    .sorted()
                    .toList();

            assertThat(offenders)
                    .as("An object a notification points to can be deleted or stop being readable. A non-null field"
                            + " then loses the whole notification list or ends the live stream. Make it nullable and"
                            + " say when it is null.")
                    .isEmpty();
        }
    }

    @Nested
    class SportDefaults {

        @Test
        void createLeagueInputRequiresGameDefaults() {
            GraphQLInputObjectType input = graphQlSource.schema().getTypeAs("CreateLeagueInput");

            assertThat(GraphQLTypeUtil.isNonNull(
                            input.getFieldDefinition("gameDefaults").getType()))
                    .isTrue();
        }
    }

    @Nested
    class Enums {

        private static final Set<String> WITHOUT_A_JAVA_ENUM_OF_OUR_OWN = Set.of("DayOfWeek", "SortDirection");

        private static final Map<String, String> UNDER_ANOTHER_NAME_IN_JAVA = Map.of("MemberRole", "MembershipRole");

        @Test
        void everyEnum_hasTheValuesOfTheJavaEnumOfItsName() {
            Map<String, Set<String>> valuesInJava = valuesOfJavaEnums();
            List<String> offenders = new ArrayList<>();
            for (GraphQLNamedType type : graphQlSource.schema().getAllTypesAsList()) {
                String name = type.getName();
                if (!(type instanceof GraphQLEnumType enumType)
                        || name.startsWith("__")
                        || name.endsWith("StatField")
                        || WITHOUT_A_JAVA_ENUM_OF_OUR_OWN.contains(name)) {
                    continue;
                }
                Set<String> values = enumType.getValues().stream()
                        .map(GraphQLEnumValueDefinition::getName)
                        .collect(Collectors.toCollection(TreeSet::new));
                Set<String> javaValues = valuesInJava.get(UNDER_ANOTHER_NAME_IN_JAVA.getOrDefault(name, name));
                if (!values.equals(javaValues)) {
                    offenders.add("%s: schema %s, Java %s".formatted(name, values, javaValues));
                }
            }

            assertThat(offenders)
                    .as("Give an enum the same name and values in the schema and in Java. Java null: there is no enum"
                            + " of that name; if there should be none, add the name to WITHOUT_A_JAVA_ENUM_OF_OUR_OWN,"
                            + " or to UNDER_ANOTHER_NAME_IN_JAVA."
                            + " StatsSaveSchemaTest compares the StatField enums with the sheets.")
                    .isEmpty();
        }

        private static Map<String, Set<String>> valuesOfJavaEnums() {
            ClassPathScanningCandidateComponentProvider scanner =
                    new ClassPathScanningCandidateComponentProvider(false) {
                        @Override
                        protected boolean isCandidateComponent(AnnotatedBeanDefinition candidate) {
                            return true;
                        }
                    };
            scanner.addIncludeFilter((reader, factory) ->
                    Enum.class.getName().equals(reader.getClassMetadata().getSuperClassName())
                            && ImportOption.Predefined.DO_NOT_INCLUDE_TESTS.includes(
                                    Location.of(reader.getResource().getURL())));
            Map<String, Set<String>> valuesByName = new HashMap<>();
            for (BeanDefinition candidate : scanner.findCandidateComponents("com.wilton.playground")) {
                Class<?> javaEnum = ClassUtils.resolveClassName(candidate.getBeanClassName(), null);
                valuesByName.put(
                        javaEnum.getSimpleName().replaceFirst("(Input)?" + DTO_SUFFIX + "$", ""),
                        Arrays.stream(javaEnum.getEnumConstants())
                                .map(constant -> ((Enum<?>) constant).name())
                                .collect(Collectors.toCollection(TreeSet::new)));
            }
            return valuesByName;
        }
    }

    @Nested
    class Actions {

        private static final String SUFFIX = "Action";

        @Test
        void whatAPersonMayDo_isAskedWithTheEnumOfThatType() {
            List<String> offenders = typesWithCan()
                    .filter(type -> !signatureOf(type.getFieldDefinition("can"))
                            .equals("(action: %s!): Boolean!".formatted(actionEnumOf(type))))
                    .map(type -> type.getName() + ".can" + signatureOf(type.getFieldDefinition("can")))
                    .sorted()
                    .toList();

            assertThat(offenders)
                    .as(
                            "Write can(action: <Type>Action!): Boolean!, with an enum of the type's own that holds only what"
                                    + " can be asked about it. The name leaves out Room: ChatRoom takes ChatAction.")
                    .isEmpty();
        }

        @Test
        void anEnumOfActions_isForTheCanOfOneType() {
            Set<String> actionEnums = graphQlSource.schema().getAllTypesAsList().stream()
                    .filter(type -> type instanceof GraphQLEnumType)
                    .map(GraphQLNamedType::getName)
                    .filter(name -> name.endsWith(SUFFIX))
                    .collect(Collectors.toSet());

            assertThat(actionEnums)
                    .as("An enum that ends in Action lists what can be asked about one type with a can field")
                    .containsExactlyInAnyOrderElementsOf(
                            typesWithCan().map(Actions::actionEnumOf).toList());
            assertThat(placesThatTakeOrReturn(actionEnums))
                    .as("Only can takes an enum that ends in Action. Give this one a type of its own.")
                    .isEmpty();
        }

        private Stream<GraphQLFieldsContainer> typesWithCan() {
            return fieldsContainers()
                    .filter(type -> type.getFieldDefinition("can") != null)
                    .filter(type -> !(type instanceof GraphQLImplementingType implementing
                            && implementing.getInterfaces().stream()
                                    .anyMatch(parent ->
                                            ((GraphQLInterfaceType) parent).getFieldDefinition("can") != null)));
        }

        private Stream<GraphQLFieldsContainer> fieldsContainers() {
            return graphQlSource.schema().getAllTypesAsList().stream()
                    .filter(GraphQLFieldsContainer.class::isInstance)
                    .map(GraphQLFieldsContainer.class::cast);
        }

        private static String actionEnumOf(GraphQLFieldsContainer type) {
            return type.getName().replace("Room", "") + SUFFIX;
        }

        private static String signatureOf(GraphQLFieldDefinition field) {
            return field.getArguments().stream()
                            .map(argument ->
                                    argument.getName() + ": " + GraphQLTypeUtil.simplePrint(argument.getType()))
                            .collect(Collectors.joining(", ", "(", "): "))
                    + GraphQLTypeUtil.simplePrint(field.getType());
        }

        private List<String> placesThatTakeOrReturn(Set<String> enums) {
            Stream<String> fields = fieldsContainers()
                    .flatMap(type -> type.getFieldDefinitions().stream()
                            .filter(field -> !field.getName().equals("can"))
                            .filter(field -> Stream.concat(
                                            Stream.of(field.getType()),
                                            field.getArguments().stream().map(GraphQLArgument::getType))
                                    .anyMatch(used -> isOneOf(enums, used)))
                            .map(field -> type.getName() + "." + field.getName()));
            Stream<String> inputFields = graphQlSource.schema().getAllTypesAsList().stream()
                    .filter(GraphQLInputObjectType.class::isInstance)
                    .map(GraphQLInputObjectType.class::cast)
                    .flatMap(input -> input.getFieldDefinitions().stream()
                            .filter(field -> isOneOf(enums, field.getType()))
                            .map(field -> input.getName() + "." + field.getName()));
            return Stream.concat(fields, inputFields).sorted().toList();
        }

        private static boolean isOneOf(Set<String> names, GraphQLType type) {
            return names.contains(GraphQLTypeUtil.unwrapAll(type).getName());
        }
    }

    @Nested
    class CommunityInterface {

        @Test
        void communityIsImplementedExactlyByLeagueGroupAndOrganization() {
            GraphQLSchema schema = graphQlSource.schema();
            assertThat(schema.getType("Community")).isInstanceOf(GraphQLInterfaceType.class);
            List<String> implementations =
                    schema.getImplementations((GraphQLInterfaceType) schema.getType("Community")).stream()
                            .map(GraphQLObjectType::getName)
                            .toList();
            assertThat(implementations).containsExactlyInAnyOrder("League", "Group", "Organization");
        }

        @Test
        void invitationOwnerArchivedIsNonNullBooleanWithDoc() {
            var field = graphQlSource.schema().getObjectType("Invitation").getFieldDefinition("ownerArchived");

            assertThat(GraphQLTypeUtil.simplePrint(field.getType())).isEqualTo("Boolean!");
            assertThat(field.getDescription())
                    .contains("InvitationOwnerArchivedError")
                    .contains("owner` stays null");
        }

        @Test
        void invitationAndInviteLinkExposeOwnerInsteadOfOwnerId() {
            GraphQLSchema schema = graphQlSource.schema();
            for (String typeName : List.of("Invitation", "InviteLink")) {
                GraphQLObjectType type = schema.getObjectType(typeName);
                assertThat(type.getFieldDefinition("ownerId"))
                        .as(typeName + ".ownerId")
                        .isNull();
                assertThat(GraphQLTypeUtil.simplePrint(
                                type.getFieldDefinition("owner").getType()))
                        .as(typeName + ".owner")
                        .isEqualTo("Community");
            }
        }
    }

    @Nested
    class Secrets {

        @Test
        void noObjectTypeExposesATokenOrSecretField() {
            List<String> offenders = new ArrayList<>();
            for (GraphQLNamedType type : graphQlSource.schema().getAllTypesAsList()) {
                if (!(type instanceof GraphQLObjectType objectType)) {
                    continue;
                }
                for (GraphQLFieldDefinition field : objectType.getFieldDefinitions()) {
                    String path = objectType.getName() + "." + field.getName();
                    if (TOKEN_OR_SECRET_FIELD.matcher(field.getName()).find()
                            && !TOKEN_OR_SECRET_FIELD_ALLOWLIST.contains(path)) {
                        offenders.add(path);
                    }
                }
            }
            assertThat(offenders)
                    .as("A credential is never a readable field. If a new field is deliberately safe or"
                            + " one-time, add it to TOKEN_OR_SECRET_FIELD_ALLOWLIST with the reason.")
                    .isEmpty();
        }

        @Test
        void rotateIcalToken_docSaysPublicFeedsKeepWorking() {
            String doc = graphQlSource
                    .schema()
                    .getMutationType()
                    .getFieldDefinition("rotateIcalToken")
                    .getDescription()
                    .replaceAll("\\s+", " ");
            assertThat(doc)
                    .contains("PUBLIC league feeds are tokenless and keep working")
                    .doesNotContain("go empty on their next refresh")
                    .doesNotContain("with the new token");
        }
    }

    @Nested
    class UploadSchema {

        @Test
        void uploadUrlIsNonNull() {
            GraphQLObjectType type = graphQlSource.schema().getObjectType("RequestUploadResponse");

            assertThat(GraphQLTypeUtil.simplePrint(
                            type.getFieldDefinition("uploadUrl").getType()))
                    .isEqualTo("String!");
        }

        @Test
        void uploadHeadersIsNonNullListOfNonNull() {
            GraphQLObjectType type = graphQlSource.schema().getObjectType("RequestUploadResponse");

            assertThat(GraphQLTypeUtil.simplePrint(
                            type.getFieldDefinition("uploadHeaders").getType()))
                    .isEqualTo("[UploadHeader!]!");
        }

        @Test
        void requestUploadResult_hasExactlyTheDeclaredMembers() {
            GraphQLUnionType union = (GraphQLUnionType) graphQlSource.schema().getType("RequestUploadResult");

            assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                    .containsExactlyInAnyOrder(
                            "RequestUploadResponse",
                            "RequestVideoUploadResponse",
                            "RefusedError",
                            "InputError",
                            "RateLimitedError");
        }

        @Test
        void onlyAPartAndTheCompletionOfAVideoUploadCanBeSigned() {
            GraphQLInputObjectType input =
                    (GraphQLInputObjectType) graphQlSource.schema().getType("SignVideoUploadInput");

            assertThat(input.getFieldDefinitions().stream().map(GraphQLInputObjectField::getName))
                    .as("An address that throws parts away must not exist: a page being left would use it")
                    .containsExactlyInAnyOrder("part", "completion");
        }

        @Test
        void confirmUploadResult_hasExactlyTheDeclaredMembers() {
            GraphQLUnionType union = (GraphQLUnionType) graphQlSource.schema().getType("ConfirmUploadResult");

            assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                    .containsExactlyInAnyOrder("ConfirmUploadResponse", "RefusedError", "InputError");
        }

        @Test
        void deleteResourceResult_hasExactlyTheDeclaredMembers() {
            GraphQLUnionType union = (GraphQLUnionType) graphQlSource.schema().getType("DeleteResourceResult");

            assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                    .containsExactlyInAnyOrder("DeleteResourceResponse", "RefusedError");
        }

        @Test
        void invalidUploadContextErrorIsGone() {
            assertThat(graphQlSource.schema().getType("InvalidUploadContextError"))
                    .isNull();
        }

        @Test
        void uploadContextInputsEndInInput() {
            GraphQLInputObjectType context = graphQlSource.schema().getTypeAs("UploadContextInput");

            assertThat(context.getFieldDefinitions())
                    .isNotEmpty()
                    .allSatisfy(field -> assertThat(
                                    GraphQLTypeUtil.unwrapAll(field.getType()).getName())
                            .endsWith("Input"));
        }

        @Test
        void uploadContextInput_hasTheThreeLogoArms() {
            GraphQLSchema schema = graphQlSource.schema();
            GraphQLInputObjectType context = schema.getTypeAs("UploadContextInput");
            Map<String, String[]> arms = Map.of(
                    "leagueLogo", new String[] {"LeagueLogoUploadContextInput", "leagueId"},
                    "groupLogo", new String[] {"GroupLogoUploadContextInput", "groupId"},
                    "organizationLogo", new String[] {"OrganizationLogoUploadContextInput", "organizationId"});

            arms.forEach((arm, typeAndIdField) -> {
                assertThat(context.getFieldDefinition(arm)).as(arm).isNotNull();
                assertThat(GraphQLTypeUtil.simplePrint(
                                context.getFieldDefinition(arm).getType()))
                        .as(arm)
                        .isEqualTo(typeAndIdField[0]);
                GraphQLInputObjectType input = schema.getTypeAs(typeAndIdField[0]);
                assertThat(input.getFieldDefinitions()).as(typeAndIdField[0]).hasSize(1);
                assertThat(GraphQLTypeUtil.simplePrint(
                                input.getFieldDefinition(typeAndIdField[1]).getType()))
                        .as(typeAndIdField[0] + "." + typeAndIdField[1])
                        .isEqualTo("ID!");
            });
        }
    }

    @Nested
    class RequestIds {

        @Test
        void whatIsCreated_isRefusedWithoutARequestId() {
            assertThat(List.of(
                            "SendTextChatMessageInput",
                            "SendMediaChatMessageInput",
                            "CreateGroupChatInput",
                            "CreateLeagueInput",
                            "CreateGroupInput",
                            "CreateOrganizationInput",
                            "CreateSeasonInput",
                            "CreateGameInput",
                            "LogGameInput",
                            "AddSideInput",
                            "AddAthleteInput"))
                    .allSatisfy(name -> {
                        GraphQLInputObjectType input = graphQlSource.schema().getTypeAs(name);
                        assertThat(GraphQLTypeUtil.simplePrint(
                                        input.getFieldDefinition("requestId").getType()))
                                .isEqualTo("ID!");
                    });
        }
    }

    @Nested
    class Naming {

        @Test
        void noObjectOrInputTypeEndsInResultOutsideAllowlist() {
            List<String> offenders = new ArrayList<>();
            for (GraphQLNamedType type : graphQlSource.schema().getAllTypesAsList()) {
                boolean objectOrInput = type instanceof GraphQLObjectType || type instanceof GraphQLInputObjectType;
                if (objectOrInput
                        && !type.getName().startsWith("__")
                        && type.getName().endsWith("Result")
                        && !RESULT_SUFFIX_ALLOWLIST.contains(type.getName())) {
                    offenders.add(type.getName());
                }
            }
            assertThat(offenders)
                    .as("`*Result` is reserved for result unions; name object/input types `*Outcome`, `*Row` or"
                            + " `*Response`")
                    .isEmpty();
        }

        @Test
        void createScheduledGameRowOutcomeReplacesTheResultSuffixedType() {
            assertThat(graphQlSource.schema().getObjectType("CreateScheduledGameRowOutcome"))
                    .isNotNull();
        }
    }

    @Nested
    class ResultUnions {

        @Test
        void everyResultUnionHasAnErrorMember() {
            GraphQLSchema schema = graphQlSource.schema();
            GraphQLInterfaceType error = (GraphQLInterfaceType) schema.getType("Error");
            Set<String> errorTypes = schema.getImplementations(error).stream()
                    .map(GraphQLObjectType::getName)
                    .collect(Collectors.toSet());

            List<String> withoutError = new ArrayList<>();
            int unionCount = 0;
            for (GraphQLNamedType type : schema.getAllTypesAsList()) {
                if (type instanceof GraphQLUnionType union && union.getName().endsWith("Result")) {
                    unionCount++;
                    boolean hasError =
                            union.getTypes().stream().anyMatch(member -> errorTypes.contains(member.getName()));
                    if (!hasError) {
                        withoutError.add(union.getName());
                    }
                }
            }
            assertThat(unionCount).as("result unions were found").isPositive();
            assertThat(withoutError)
                    .as("Every `*Result` union needs a member implementing Error")
                    .isEmpty();
        }
    }

    @Nested
    class MutationAuthentication {

        @Test
        void everyMutationMappingCarriesPreAuthorize() {
            ClassPathScanningCandidateComponentProvider scanner =
                    new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
            List<String> missing = new ArrayList<>();
            int mutationCount = 0;
            for (BeanDefinition candidate : scanner.findCandidateComponents("com.wilton.playground")) {
                Class<?> controller = loadClass(candidate.getBeanClassName());
                for (Method method : controller.getDeclaredMethods()) {
                    if (!method.isAnnotationPresent(MutationMapping.class)) {
                        continue;
                    }
                    mutationCount++;
                    if (!method.isAnnotationPresent(PreAuthorize.class)) {
                        missing.add(controller.getSimpleName() + "." + method.getName());
                    }
                }
            }
            assertThat(mutationCount).as("controllers were scanned").isPositive();
            assertThat(missing)
                    .as("Every @MutationMapping needs @PreAuthorize(\"isAuthenticated()\")")
                    .isEmpty();
        }

        private Class<?> loadClass(String name) {
            try {
                return Class.forName(name);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Nested
    class AuthorizationErrors {

        private static final Pattern INSUFFICIENT_ROLE_ERROR = Pattern.compile("Insufficient\\w*RoleError");

        @Test
        void everyInsufficientRoleErrorImplementsAuthorizationError() {
            GraphQLSchema schema = graphQlSource.schema();
            GraphQLInterfaceType authorizationError = (GraphQLInterfaceType) schema.getType("AuthorizationError");
            assertThat(authorizationError).isNotNull();
            Set<String> implementers = schema.getImplementations(authorizationError).stream()
                    .map(GraphQLObjectType::getName)
                    .collect(Collectors.toSet());

            List<String> mustImplement = schema.getAllTypesAsList().stream()
                    .map(GraphQLNamedType::getName)
                    .filter(name -> INSUFFICIENT_ROLE_ERROR.matcher(name).matches()
                            || name.equals("InvitationRecipientMismatchError"))
                    .toList();

            assertThat(mustImplement).isNotEmpty();
            assertThat(implementers).containsAll(mustImplement);
        }

        @Test
        void everyLeagueGroupInviteMutationUnionAnswersACallerWithoutRights() {
            GraphQLSchema schema = graphQlSource.schema();
            Set<String> authorizationErrors = authorizationErrorNames(schema);

            List<String> offenders = new ArrayList<>();
            int checked = 0;
            for (GraphQLFieldDefinition mutation : leagueGroupInviteMutations(schema)) {
                checked++;
                String name = mutation.getName();
                if (SELF_SERVICE_MUTATIONS.containsKey(name) || DENIAL_HANDLED_MUTATIONS.containsKey(name)) {
                    continue;
                }
                if (!(GraphQLTypeUtil.unwrapAll(mutation.getType()) instanceof GraphQLUnionType union)
                        || union.getTypes().stream()
                                .map(GraphQLNamedType::getName)
                                .noneMatch(member ->
                                        member.equals("RefusedError") || authorizationErrors.contains(member))) {
                    offenders.add(name);
                }
            }

            assertThat(checked).as("league/group/invite mutations were found").isPositive();
            assertThat(offenders)
                    .as("Every league/group/invite mutation's result union needs RefusedError or an AuthorizationError"
                            + " member (e.g. InsufficientLeagueRoleError). Only the two permanent exemption maps may skip"
                            + " it; B4-B8 add no entries")
                    .isEmpty();
        }

        @Test
        void everyExemptedMutationStillExists() {
            Set<String> existing = leagueGroupInviteMutations(graphQlSource.schema()).stream()
                    .map(GraphQLFieldDefinition::getName)
                    .collect(Collectors.toSet());

            Map<String, String> exemptions = new HashMap<>(SELF_SERVICE_MUTATIONS);
            exemptions.putAll(DENIAL_HANDLED_MUTATIONS);
            List<String> stale = exemptions.entrySet().stream()
                    .filter(entry -> !existing.contains(entry.getKey()))
                    .map(entry -> entry.getKey() + " (" + entry.getValue() + ")")
                    .toList();

            assertThat(stale)
                    .as("Remove exemptions whose mutation no longer exists in a league/, group/ or invite/ schema")
                    .isEmpty();
        }

        private Set<String> authorizationErrorNames(GraphQLSchema schema) {
            GraphQLInterfaceType authorizationError = (GraphQLInterfaceType) schema.getType("AuthorizationError");
            return schema.getImplementations(authorizationError).stream()
                    .map(GraphQLObjectType::getName)
                    .collect(Collectors.toSet());
        }

        private List<GraphQLFieldDefinition> leagueGroupInviteMutations(GraphQLSchema schema) {
            Set<String> declared = mutationNamesDeclaredUnderLeagueGroupInvite();
            return schema.getMutationType().getFieldDefinitions().stream()
                    .filter(field -> declared.contains(field.getName()))
                    .toList();
        }

        /**
         * Spring GraphQL parses the schema files without a source name, so {@code SourceLocation.sourceName}
         * is null; read the {@code league/}, {@code group/} and {@code invite/} SDL files directly instead.
         */
        private Set<String> mutationNamesDeclaredUnderLeagueGroupInvite() {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Set<String> names = new HashSet<>();
            for (String directory : LEAGUE_GROUP_INVITE_SCHEMA_DIRECTORIES) {
                Resource[] files;
                try {
                    files = resolver.getResources("classpath*:graphql/" + directory + "/*.graphqls");
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                assertThat(files).as("schema files under graphql/" + directory).isNotEmpty();
                for (Resource file : files) {
                    String sdl;
                    try {
                        sdl = file.getContentAsString(StandardCharsets.UTF_8);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    for (Definition<?> definition :
                            new Parser().parseDocument(sdl).getDefinitions()) {
                        if (definition instanceof ObjectTypeDefinition type
                                && type.getName().equals("Mutation")) {
                            type.getFieldDefinitions().forEach(field -> names.add(field.getName()));
                        }
                    }
                }
            }
            return names;
        }
    }

    @Nested
    class LogoSchema {

        @Test
        void noTypeOrInputDeclaresLogoResourceId() {
            List<String> offenders = new ArrayList<>();
            for (GraphQLNamedType type : graphQlSource.schema().getAllTypesAsList()) {
                if (type.getName().startsWith("__")) {
                    continue;
                }
                if (type instanceof GraphQLFieldsContainer container) {
                    for (GraphQLFieldDefinition field : container.getFieldDefinitions()) {
                        if (field.getName().equals("logoResourceId")) {
                            offenders.add(type.getName() + "." + field.getName());
                        }
                    }
                } else if (type instanceof GraphQLInputObjectType input) {
                    input.getFieldDefinitions().forEach(field -> {
                        if (field.getName().equals("logoResourceId")) {
                            offenders.add(type.getName() + "." + field.getName());
                        }
                    });
                }
            }
            assertThat(offenders)
                    .as("logoResourceId was an unvalidated pointer; logos come from the upload system")
                    .isEmpty();
        }

        @Test
        void leagueGroupOrganizationAndCommunityDeclareLogoAsNullableResource() {
            GraphQLSchema schema = graphQlSource.schema();
            for (String typeName : List.of("League", "Group", "Organization", "Community")) {
                GraphQLFieldDefinition logo =
                        ((GraphQLFieldsContainer) schema.getType(typeName)).getFieldDefinition("logo");
                assertThat(logo).as(typeName + ".logo").isNotNull();
                assertThat(GraphQLTypeUtil.simplePrint(logo.getType()))
                        .as(typeName + ".logo")
                        .isEqualTo("Resource");
            }
        }
    }

    @Nested
    class ArchivedFreeze {

        @Test
        void joinUnions_carryTheArchivedAnswer() {
            GraphQLSchema schema = graphQlSource.schema();
            Map<String, List<String>> archivedErrorsByUnion = Map.of(
                    "AddOrganizationAdminResult", List.of("OrganizationArchivedError"),
                    "AcceptInvitationResult", List.of("InvitationOwnerArchivedError"),
                    "RedeemInviteLinkResult", List.of("InvitationOwnerArchivedError"));

            archivedErrorsByUnion.forEach((unionName, errorNames) -> {
                GraphQLUnionType union = (GraphQLUnionType) schema.getType(unionName);
                assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                        .as(unionName)
                        .containsAll(errorNames);
            });
        }

        @Test
        void invitationOwnerArchivedError_hasNoIdField() {
            GraphQLObjectType error = graphQlSource.schema().getObjectType("InvitationOwnerArchivedError");

            assertThat(error).isNotNull();
            assertThat(error.getFieldDefinitions().stream().map(GraphQLFieldDefinition::getName))
                    .containsExactlyInAnyOrder("message", "ownerType");
        }

        @Test
        void invitationAdminUnions_carryTheArchivedAnswers() {
            GraphQLSchema schema = graphQlSource.schema();
            List.of("SendInvitationsResult", "CreateInviteLinkResult", "ResendInvitationResult")
                    .forEach(unionName -> {
                        GraphQLUnionType union = (GraphQLUnionType) schema.getType(unionName);
                        assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                                .as(unionName)
                                .contains("LeagueArchivedError", "GroupArchivedError");
                    });
        }

        @Test
        void competitionWriteUnions_carryLeagueArchivedError() {
            GraphQLSchema schema = graphQlSource.schema();
            List<String> unions = List.of(
                    "ConfirmGameResultResult",
                    "DisputeGameResultResult",
                    "VoidGameResultResult",
                    "ForfeitGameResult",
                    "RefreshSideResult",
                    "CreateScheduledGameResult",
                    "CreateLeagueTeamResult",
                    "UpdateLeagueTeamResult",
                    "SetLeagueTeamCaptainResult",
                    "DeleteLeagueTeamResult",
                    "CopyTeamsFromPreviousSeasonResult",
                    "AddLeaguePlayerToTeamResult",
                    "RemoveLeaguePlayerFromTeamResult",
                    "SwapLeagueTeamPlayerResult");

            unions.forEach(unionName -> {
                GraphQLUnionType union = (GraphQLUnionType) schema.getType(unionName);
                assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                        .as(unionName)
                        .contains("LeagueArchivedError");
            });
        }

        @Test
        void groupGameWriteUnions_carryGroupArchivedError() {
            List<String> unions = List.of("CreateGameFromSeriesOccurrenceResult", "CreateGameSeriesResult");

            assertThat(unions)
                    .as("unions without GroupArchivedError")
                    .filteredOn(unionName -> !memberNames(unionName).contains("GroupArchivedError"))
                    .isEmpty();
        }

        @Test
        void reportGameIssueResult_staysOpen() {
            GraphQLUnionType union = (GraphQLUnionType) graphQlSource.schema().getType("ReportGameIssueResult");

            assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                    .isNotEmpty()
                    .doesNotContain("LeagueArchivedError", "GroupArchivedError");
        }

        @Test
        void archivedErrorDocs_areGeneric() {
            GraphQLSchema schema = graphQlSource.schema();

            for (String errorName : List.of("LeagueArchivedError", "GroupArchivedError", "OrganizationArchivedError")) {
                String description = schema.getObjectType(errorName).getDescription();
                assertThat(description)
                        .as(errorName)
                        .isNotNull()
                        .endsWith("is archived and cannot accept the requested mutation.");
            }
        }

        private List<String> memberNames(String unionName) {
            GraphQLUnionType union = (GraphQLUnionType) graphQlSource.schema().getType(unionName);
            assertThat(union).as(unionName).isNotNull();
            return union.getTypes().stream().map(GraphQLNamedType::getName).toList();
        }
    }

    @Nested
    class OwnedGuests {

        @Test
        void ownedGuestFields_stayOffSharedTypes() {
            GraphQLSchema schema = graphQlSource.schema();

            assertThat(schema.getObjectType("Guest").getFieldDefinition("gameCount"))
                    .isNull();
            assertThat(schema.getObjectType("User").getFieldDefinition("guests"))
                    .isNull();
            GraphQLFieldDefinition guests = schema.getObjectType("CurrentUser").getFieldDefinition("guests");
            assertThat(guests).isNotNull();
            assertThat(GraphQLTypeUtil.simplePrint(guests.getType())).isEqualTo("OwnedGuestConnection!");
        }
    }

    @Nested
    class TypeResolution {

        private final Map<String, Class<?>> classesBySchemaTypeName = scanMainClasses();

        @Test
        void everyDefaultResolvedInterfaceExists() {
            GraphQLSchema schema = graphQlSource.schema();
            for (String name : DEFAULT_RESOLVED_INTERFACES) {
                assertThat(schema.getType(name)).as(name).isInstanceOf(GraphQLInterfaceType.class);
            }
        }

        @Test
        void everyDefaultResolvedAbstractTypeResolvesEachMember() {
            GraphQLSchema schema = graphQlSource.schema();
            List<String> failures = new ArrayList<>();
            for (GraphQLNamedType type : schema.getAllTypesAsList()) {
                boolean defaultResolved = type instanceof GraphQLUnionType
                                && !EXPLICITLY_RESOLVED.contains(type.getName())
                        || type instanceof GraphQLInterfaceType && DEFAULT_RESOLVED_INTERFACES.contains(type.getName());
                if (defaultResolved) {
                    checkEachMemberResolves(type, schema, failures);
                }
            }
            assertThat(failures)
                    .as("Name the Java class <SchemaType> or <SchemaType>GraphQLDto")
                    .isEmpty();
        }

        @Test
        void everyImplementerOfAnExplicitlyResolvedTypeIsReturnedForSomeDto() {
            GraphQLSchema schema = graphQlSource.schema();
            List<String> failures = new ArrayList<>();
            for (String name : EXPLICITLY_RESOLVED) {
                checkEachMemberResolves((GraphQLNamedType) schema.getType(name), schema, failures);
            }
            assertThat(failures)
                    .as("Add a sample to EXPLICIT_RESOLVER_SAMPLES or fix the explicit resolver")
                    .isEmpty();
        }

        private List<GraphQLObjectType> membersOf(GraphQLNamedType abstractType, GraphQLSchema schema) {
            return switch (abstractType) {
                case GraphQLUnionType union ->
                    union.getTypes().stream().map(GraphQLObjectType.class::cast).toList();
                case GraphQLInterfaceType iface -> schema.getImplementations(iface);
                default -> throw new IllegalArgumentException(abstractType.getName() + " is not abstract");
            };
        }

        private TypeResolver resolverOf(GraphQLNamedType abstractType, GraphQLSchema schema) {
            return switch (abstractType) {
                case GraphQLUnionType union -> schema.getCodeRegistry().getTypeResolver(union);
                case GraphQLInterfaceType iface -> schema.getCodeRegistry().getTypeResolver(iface);
                default -> throw new IllegalArgumentException(abstractType.getName() + " is not abstract");
            };
        }

        private void checkEachMemberResolves(
                GraphQLNamedType abstractType, GraphQLSchema schema, List<String> failures) {
            for (GraphQLObjectType member : membersOf(abstractType, schema)) {
                Object sample = sampleFor(member.getName());
                if (sample == null) {
                    failures.add(abstractType.getName() + " -> " + member.getName() + ": no Java class");
                    continue;
                }
                TypeResolutionEnvironment env = TypeResolutionParameters.newParameters()
                        .value(sample)
                        .fieldType(abstractType)
                        .schema(schema)
                        .graphQLContext(GraphQLContext.getDefault())
                        .build();
                GraphQLObjectType resolved = resolverOf(abstractType, schema).getType(env);
                String resolvedName = resolved == null ? null : resolved.getName();
                if (!member.getName().equals(resolvedName)) {
                    failures.add(abstractType.getName() + " -> " + member.getName() + ": resolved " + resolvedName);
                }
            }
        }

        private Object sampleFor(String schemaTypeName) {
            Supplier<Object> explicit = EXPLICIT_RESOLVER_SAMPLES.get(schemaTypeName);
            if (explicit != null) {
                return explicit.get();
            }
            Class<?> dtoClass = classesBySchemaTypeName.get(schemaTypeName);
            return dtoClass == null ? null : new ObjenesisStd().newInstance(dtoClass);
        }

        private Map<String, Class<?>> scanMainClasses() {
            ClassPathScanningCandidateComponentProvider scanner =
                    new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter((reader, factory) -> true);
            scanner.addExcludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*\\.domain\\..*")));
            Map<String, Class<?>> byName = new HashMap<>();
            for (BeanDefinition candidate : scanner.findCandidateComponents("com.wilton.playground")) {
                Class<?> clazz;
                try {
                    clazz = Class.forName(
                            candidate.getBeanClassName(), false, getClass().getClassLoader());
                } catch (ClassNotFoundException e) {
                    throw new IllegalStateException(e);
                }
                if (clazz.getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .getPath()
                        .contains("/test/")) {
                    continue;
                }
                String simpleName = clazz.getSimpleName();
                String schemaName = simpleName.endsWith(DTO_SUFFIX)
                        ? simpleName.substring(0, simpleName.length() - DTO_SUFFIX.length())
                        : simpleName;
                byName.putIfAbsent(schemaName, clazz);
            }
            return byName;
        }
    }
}
