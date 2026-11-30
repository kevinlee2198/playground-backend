package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.controller.dto.GameMediaGraphQLDto;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.integration.AbstractIntegrationTest;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import com.wilton.playground.resource.domain.UploadRejectionReason;
import graphql.GraphQLContext;
import graphql.TypeResolutionEnvironment;
import graphql.execution.TypeResolutionParameters;
import graphql.language.Definition;
import graphql.language.ObjectTypeDefinition;
import graphql.parser.Parser;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLEnumValueDefinition;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLFieldsContainer;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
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
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.objenesis.ObjenesisStd;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

/** Structural conventions every schema change must keep, checked against the loaded schema. */
class SchemaConventionsTest extends AbstractIntegrationTest {

    /**
     * Every object/interface field whose unwrapped type is {@code League}, {@code Group} or {@code Owner},
     * keyed {@code "Type.field"}, with why its value is safe to return:
     *
     * <ul>
     *   <li>{@code GATED} — the resolver runs the owner's read check itself and returns null when denied.
     *   <li>{@code PARENT_GATED} — the parent is only reachable through the owner, so it is already read.
     *   <li>{@code MUTATION_RESPONSE} — the mutation that produced it authorized the caller on the owner.
     *   <li>{@code CONNECTION} — the connection's owner-level query already filtered the nodes.
     * </ul>
     */
    static final Map<String, String> LEAGUE_GROUP_OWNER_FIELDS = Map.ofEntries(
            Map.entry("Game.league", "GATED"),
            Map.entry("Game.group", "GATED"),
            Map.entry("LeagueMembership.league", "GATED"),
            Map.entry("GroupMembership.group", "GATED"),
            Map.entry("Query.league", "GATED"),
            Map.entry("Query.group", "GATED"),
            Map.entry("LeagueMemberAddedNotification.league", "GATED"),
            Map.entry("LeagueMemberRemovedNotification.league", "GATED"),
            Map.entry("LeagueArchivedNotification.league", "GATED"),
            Map.entry("GroupMemberAddedNotification.group", "GATED"),
            Map.entry("GroupMemberRemovedNotification.group", "GATED"),
            Map.entry("Invitation.owner", "GATED"),
            Map.entry("InviteLink.owner", "GATED"),
            Map.entry("Season.league", "PARENT_GATED"),
            Map.entry("LeaguePlayer.league", "PARENT_GATED"),
            Map.entry("GameSeries.group", "PARENT_GATED"),
            Map.entry("GroupPlayer.group", "PARENT_GATED"),
            Map.entry("CreateLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("UpdateLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("ArchiveLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("CreateGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("UpdateGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("ArchiveGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("LeagueEdge.node", "CONNECTION"),
            Map.entry("GroupEdge.node", "CONNECTION"));

    private static final Set<String> GATED_TYPE_NAMES = Set.of("League", "Group", "Owner");

    /** Abstract types whose resolver is wired explicitly in {@code GraphQLConfig}. */
    static final Set<String> EXPLICITLY_RESOLVED = Set.of(
            "GameParticipant",
            "ParticipantMetadata",
            "GameMetadata",
            "ChatRoom",
            "ChatMessage",
            "UserChatMessage",
            "SystemChatMessage",
            "GameEvent",
            "ChatEvent",
            "ChatMessageEvent",
            "Resource",
            "Notification",
            "GameMedia");

    /** Interfaces (besides every union) resolved by the name-based default type resolver. */
    static final Set<String> DEFAULT_RESOLVED_INTERFACES = Set.of("Error", "AuthorizationError", "Owner");

    /** Object/input types allowed to end in {@code Result}; the suffix is otherwise reserved for result unions. */
    static final Set<String> RESULT_SUFFIX_ALLOWLIST = Set.of("GameResult", "SendGameInvitationItemResult");

    /** Object-type field names that look like a credential. */
    static final Pattern TOKEN_OR_SECRET_FIELD = Pattern.compile("token|secret", Pattern.CASE_INSENSITIVE);

    /** {@code "Type.field"} entries of {@link #TOKEN_OR_SECRET_FIELD} that are safe to expose, and why. */
    static final Set<String> TOKEN_OR_SECRET_FIELD_ALLOWLIST = Set.of(
            // Last 6 characters only; the full token is never returned again.
            "InviteLink.tokenPreview",
            // The plaintext invite-link token, returned exactly once to the Admin who minted it.
            "CreateInviteLinkResponse.token",
            // The mutation's name, not data; its response exposes no secret.
            "Mutation.rotateIcalToken");

    /** Schema type to a sample DTO, for implementers whose DTO is not named {@code <Type>GraphQLDto}. */
    static final Map<String, Supplier<Object>> EXPLICIT_RESOLVER_SAMPLES = Map.of(
            "ImageMedia", () -> gameMediaOfType(MediaType.IMAGE),
            "VideoMedia", () -> gameMediaOfType(MediaType.VIDEO),
            "LivestreamMedia", () -> gameMediaOfType(MediaType.LIVESTREAM),
            "LinkMedia", () -> gameMediaOfType(MediaType.LINK));

    /** Union members with no Java class at all (dead members); each needs a comment saying why. */
    static final Set<String> UNION_MEMBERS_WITHOUT_DTO = Set.of(
            // Declared in the schema but no *Error class exists yet; only the *Exception is thrown today.
            "SeasonHasReferencedGamesError", "SeasonNotMutableError", "SportTypeImmutableError");

    private static final String NOT_FOUND_SERIES_ACCESS =
            "not-found: game_series.yaml read == act, SeriesAccess.lockAsMember -> GameSeriesNotFoundError";

    /**
     * Permanent exemption (PO-approved): league/group/invite mutations no role can deny, keyed
     * mutation name to why.
     */
    static final Map<String, String> SELF_SERVICE_MUTATIONS = Map.of(
            "createGroup", "group.yaml create: roles: [user]",
            "createOrganization", "organization.yaml create: roles: [user]",
            "leaveLeague", "identity rule userId == P.id; last-admin is a state error",
            "leaveGroup", "identity rule userId == P.id; last-admin is a state error",
            "leaveOrganization", "identity rule userId == P.id; last-admin is a state error",
            "redeemInviteLink", "redeem is granted to any authenticated user with a valid token");

    /**
     * Permanent exemption (PO-approved): league/group/invite mutations whose denial already collapses
     * to not-found or is typed per row, keyed mutation name to why.
     */
    static final Map<String, String> DENIAL_HANDLED_MUTATIONS = Map.of(
            "upsertOccurrenceRsvp", NOT_FOUND_SERIES_ACCESS,
            "removeOccurrenceRsvp", NOT_FOUND_SERIES_ACCESS,
            "withdrawFromOccurrence", NOT_FOUND_SERIES_ACCESS,
            "upsertStandingRsvp", NOT_FOUND_SERIES_ACCESS,
            "removeStandingRsvp", NOT_FOUND_SERIES_ACCESS,
            "createGameFromSeriesOccurrence", NOT_FOUND_SERIES_ACCESS,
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

    @Nested
    class ReadGatedFields {

        @Test
        void everyLeagueGroupOrOwnerTypedFieldIsClassified() {
            Set<String> found = new HashSet<>();
            for (GraphQLNamedType type : graphQlSource.schema().getAllTypesAsList()) {
                if (!(type instanceof GraphQLFieldsContainer container)
                        || type.getName().startsWith("__")) {
                    continue;
                }
                for (GraphQLFieldDefinition field : container.getFieldDefinitions()) {
                    String fieldType =
                            GraphQLTypeUtil.unwrapAll(field.getType()).getName();
                    if (GATED_TYPE_NAMES.contains(fieldType)) {
                        found.add(container.getName() + "." + field.getName());
                    }
                }
            }

            assertThat(found)
                    .as("A League/Group/Owner-typed field was added or removed: classify it in"
                            + " LEAGUE_GROUP_OWNER_FIELDS (and gate its resolver if it is GATED)")
                    .containsExactlyInAnyOrderElementsOf(LEAGUE_GROUP_OWNER_FIELDS.keySet());
        }
    }

    @Nested
    class SportDefaults {

        @Test
        void everySportTypeInTheSchemaSupportsGameDefaults() {
            GraphQLEnumType sportType = graphQlSource.schema().getTypeAs("SportType");
            Set<String> supported =
                    GameDefaults.SUPPORTED_SPORTS.stream().map(Enum::name).collect(Collectors.toSet());

            assertThat(sportType.getValues().stream().map(GraphQLEnumValueDefinition::getName))
                    .as("SportType's SDL doc promises every value supports gameDefaults")
                    .isSubsetOf(supported);
        }

        @Test
        void createLeagueInputRequiresGameDefaults() {
            GraphQLInputObjectType input = graphQlSource.schema().getTypeAs("CreateLeagueInput");

            assertThat(GraphQLTypeUtil.isNonNull(
                            input.getFieldDefinition("gameDefaults").getType()))
                    .isTrue();
        }
    }

    @Nested
    class OwnerInterface {

        @Test
        void ownerIsImplementedExactlyByLeagueAndGroup() {
            GraphQLSchema schema = graphQlSource.schema();
            assertThat(schema.getType("Owner")).isInstanceOf(GraphQLInterfaceType.class);
            List<String> implementations =
                    schema.getImplementations((GraphQLInterfaceType) schema.getType("Owner")).stream()
                            .map(GraphQLObjectType::getName)
                            .toList();
            assertThat(implementations).containsExactlyInAnyOrder("League", "Group");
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
                        .isEqualTo("Owner");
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
                            "InvalidInputError",
                            "UploadTargetNotFoundError",
                            "UploadNotPermittedError",
                            "RateLimitedError");
        }

        @Test
        void confirmUploadResult_hasExactlyTheDeclaredMembers() {
            GraphQLUnionType union = (GraphQLUnionType) graphQlSource.schema().getType("ConfirmUploadResult");

            assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                    .containsExactlyInAnyOrder(
                            "ConfirmUploadResponse",
                            "ResourceNotFoundError",
                            "UploadRejectedError",
                            "UploadTargetNotFoundError",
                            "UploadNotPermittedError",
                            "InvalidInputError");
        }

        @Test
        void deleteResourceResult_hasExactlyTheDeclaredMembers() {
            GraphQLUnionType union = (GraphQLUnionType) graphQlSource.schema().getType("DeleteResourceResult");

            assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                    .containsExactlyInAnyOrder(
                            "DeleteResourceResponse", "ResourceNotFoundError", "UploadNotPermittedError");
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

        @Test
        void uploadNotPermittedError_isAnAuthorizationError() {
            GraphQLSchema schema = graphQlSource.schema();
            GraphQLInterfaceType authorizationError = (GraphQLInterfaceType) schema.getType("AuthorizationError");

            assertThat(schema.getImplementations(authorizationError).stream().map(GraphQLObjectType::getName))
                    .contains("UploadNotPermittedError");
        }

        @Test
        void confirmUnions_carryUploadRejectedError() {
            GraphQLSchema schema = graphQlSource.schema();

            for (String unionName :
                    List.of("ConfirmUploadResult", "ConfirmGameMediaUploadResult", "SendChatMessageResult")) {
                GraphQLUnionType union = (GraphQLUnionType) schema.getType(unionName);
                assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                        .as(unionName)
                        .contains("UploadRejectedError");
            }
        }

        @Test
        void uploadRejectionReason_sdlValuesEqualTheJavaEnum() {
            GraphQLEnumType sdl = graphQlSource.schema().getTypeAs("UploadRejectionReason");

            assertThat(sdl.getValues().stream().map(GraphQLEnumValueDefinition::getName))
                    .containsExactlyInAnyOrderElementsOf(Arrays.stream(UploadRejectionReason.values())
                            .map(Enum::name)
                            .toList());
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
        void everyLeagueGroupInviteMutationUnionHasAnAuthorizationErrorMember() {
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
                                .noneMatch(member -> authorizationErrors.contains(member.getName()))) {
                    offenders.add(name);
                }
            }

            assertThat(checked).as("league/group/invite mutations were found").isPositive();
            assertThat(offenders)
                    .as("Every league/group/invite mutation's result union needs an AuthorizationError member"
                            + " (e.g. InsufficientLeagueRoleError). Only the two permanent exemption maps may skip"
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
        void leagueGroupOrganizationAndOwnerDeclareLogoAsNullableResource() {
            GraphQLSchema schema = graphQlSource.schema();
            for (String typeName : List.of("League", "Group", "Organization", "Owner")) {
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
        void writeUnions_carryTheirAggregatesArchivedError() {
            GraphQLSchema schema = graphQlSource.schema();
            Map<String, String> archivedErrorByUnion = Map.of(
                    "UpdateLeagueResult", "LeagueArchivedError",
                    "UpdateGroupResult", "GroupArchivedError",
                    "UpdateOrganizationResult", "OrganizationArchivedError",
                    "CreateLeagueResult", "OrganizationArchivedError");

            archivedErrorByUnion.forEach((unionName, errorName) -> {
                GraphQLUnionType union = (GraphQLUnionType) schema.getType(unionName);
                assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                        .as(unionName)
                        .contains(errorName);
            });
        }

        @Test
        void joinUnions_carryTheArchivedAnswer() {
            GraphQLSchema schema = graphQlSource.schema();
            Map<String, List<String>> archivedErrorsByUnion = Map.of(
                    "AddLeagueMemberResult", List.of("LeagueArchivedError"),
                    "AddGroupMemberResult", List.of("GroupArchivedError"),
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

        /** A recipient or link holder may not be able to read the owner, so the answer names only its type. */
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
                    "ReportGameResultResult",
                    "ReportGameResultWithScoreResult",
                    "ConfirmGameResultResult",
                    "DisputeGameResultResult",
                    "VoidGameResultResult",
                    "RescheduleGameResult",
                    "ForfeitGameResult",
                    "RefreshTeamInstanceResult",
                    "CreateScheduledGameResult",
                    "CreateSeasonResult",
                    "UpdateSeasonResult",
                    "SetSeasonStatusResult",
                    "DeleteSeasonResult",
                    "CreateLeagueTeamResult",
                    "UpdateLeagueTeamResult",
                    "SetLeagueTeamCaptainResult",
                    "DeleteLeagueTeamResult",
                    "CopyTeamsFromPreviousSeasonResult",
                    "CreateLeaguePlaceholderPlayerResult",
                    "UpdateLeaguePlaceholderPlayerResult",
                    "DeleteLeaguePlaceholderPlayerResult",
                    "AddLeaguePlayerToTeamResult",
                    "RemoveLeaguePlayerFromTeamResult",
                    "SwapLeagueTeamPlayerResult",
                    "RemoveLeaguePlayerResult");

            unions.forEach(unionName -> {
                GraphQLUnionType union = (GraphQLUnionType) schema.getType(unionName);
                assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                        .as(unionName)
                        .contains("LeagueArchivedError");
            });
        }

        @Test
        void groupPlayerWriteUnions_carryGroupArchivedError() {
            GraphQLSchema schema = graphQlSource.schema();
            List<String> unions = List.of(
                    "CreateGroupPlaceholderPlayerResult",
                    "UpdateGroupPlaceholderPlayerResult",
                    "DeleteGroupPlaceholderPlayerResult",
                    "RemoveGroupPlayerResult");

            unions.forEach(unionName -> {
                GraphQLUnionType union = (GraphQLUnionType) schema.getType(unionName);
                assertThat(union.getTypes().stream().map(GraphQLNamedType::getName))
                        .as(unionName)
                        .contains("GroupArchivedError");
            });
        }

        /** Opening a series or a game from one, and withdrawing from its occurrence, answer with the group's error. */
        @Test
        void groupGameWriteUnions_carryGroupArchivedError() {
            List<String> unions = List.of(
                    "CreateGameFromSeriesOccurrenceResult", "WithdrawFromOccurrenceResult", "CreateGameSeriesResult");

            assertThat(unions)
                    .as("unions without GroupArchivedError")
                    .filteredOn(unionName -> !memberNames(unionName).contains("GroupArchivedError"))
                    .isEmpty();
        }

        /** Reporting an issue with a game stays open on an archived league or group. */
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

        /** The game writes refused on a game of an archived League or Group. */
        @Test
        void gameWriteUnions_carryGameReadOnlyError() {
            List<String> unions = List.of(
                    "StartGameResult",
                    "EndGameResult",
                    "FinalizeGameResultsResult",
                    "UnfinalizeGameResultsResult",
                    "CancelGameResult",
                    "UpdateGameResult",
                    "DeleteGameResult",
                    "UpdateGameParticipantResult",
                    "UpdateGameParticipantsResult",
                    "AddGameParticipantResult",
                    "AddGameParticipantsResult",
                    "RemoveGameParticipantResult",
                    "RemoveGameParticipantsResult",
                    "AddUserToTeamInstanceResult",
                    "AddUsersToTeamInstanceResult",
                    "AddGuestToTeamInstanceResult",
                    "RemoveUserFromTeamInstanceResult",
                    "RemoveUsersFromTeamInstanceResult",
                    "SendGameInvitationResult",
                    "SendGameInvitationsResult",
                    "SaveBasketballStatsResult",
                    "SaveBasketballStatsBulkResult",
                    "SaveFootballOffensiveStatsResult",
                    "SaveFootballOffensiveStatsBulkResult",
                    "SaveFootballDefensiveStatsResult",
                    "SaveFootballDefensiveStatsBulkResult",
                    "SaveFootballSpecialTeamsStatsResult",
                    "SaveFootballSpecialTeamsStatsBulkResult",
                    "SavePickleballStatsResult",
                    "SavePickleballStatsBulkResult",
                    "SaveTennisStatsResult",
                    "SaveTennisStatsBulkResult",
                    "SaveBaseballBattingStatsResult",
                    "SaveBaseballBattingStatsBulkResult",
                    "SaveBaseballPitchingStatsResult",
                    "SaveBaseballPitchingStatsBulkResult",
                    "SaveBaseballFieldingStatsResult",
                    "SaveBaseballFieldingStatsBulkResult",
                    "SaveVolleyballStatsResult",
                    "SaveVolleyballStatsBulkResult");

            assertThat(unions)
                    .as("unions without GameReadOnlyError")
                    .filteredOn(unionName -> !memberNames(unionName).contains("GameReadOnlyError"))
                    .isEmpty();
        }

        /**
         * A caller who can read the game may not be able to read its League or Group, so the answer names only the
         * game.
         */
        @Test
        void gameReadOnlyError_namesOnlyTheGame() {
            GraphQLObjectType error = graphQlSource.schema().getObjectType("GameReadOnlyError");

            assertThat(error).isNotNull();
            assertThat(error.getFieldDefinitions().stream().map(GraphQLFieldDefinition::getName))
                    .containsExactlyInAnyOrder("message", "gameId");
            assertThat(error.getDescription()).startsWith("This Game is read-only");
        }

        /**
         * The game writes that stay open on an archived League or Group: create, editors, invitation answers, media.
         */
        @Test
        void openGameWriteUnions_stayWithoutGameReadOnlyError() {
            List<String> unions = List.of(
                    "CreateGameResult",
                    "AddGameEditorResult",
                    "RemoveGameEditorResult",
                    "TransferGameOwnershipResult",
                    "AcceptGameInvitationResult",
                    "DeclineGameInvitationResult",
                    "CancelGameInvitationResult",
                    "AddGameMediaLinkResult",
                    "DeleteGameMediaResult",
                    "StartLivestreamResult",
                    "EndLivestreamResult",
                    "UpdateLivestreamResult",
                    "LivestreamHeartbeatResult",
                    "ConfirmGameMediaUploadResult",
                    "ReportGameIssueResult");

            unions.forEach(unionName -> assertThat(memberNames(unionName))
                    .as(unionName)
                    .isNotEmpty()
                    .doesNotContain("GameReadOnlyError"));
        }

        private List<String> memberNames(String unionName) {
            GraphQLUnionType union = (GraphQLUnionType) graphQlSource.schema().getType(unionName);
            assertThat(union).as(unionName).isNotNull();
            return union.getTypes().stream().map(GraphQLNamedType::getName).toList();
        }
    }

    @Nested
    class DirectAddBlocking {

        /** The user-initiated adds of accounts, and only they, can refuse an account that is not addable. */
        @Test
        void theSixAddUnionsCarryPlayerNotAddableError_andNoOtherUnionDoes() {
            GraphQLSchema schema = graphQlSource.schema();
            List<String> unionsWithIt = schema.getAllTypesAsList().stream()
                    .filter(type -> type instanceof GraphQLUnionType union
                            && union.getTypes().stream()
                                    .anyMatch(member -> member.getName().equals("PlayerNotAddableError")))
                    .map(GraphQLNamedType::getName)
                    .toList();

            assertThat(unionsWithIt)
                    .containsExactlyInAnyOrder(
                            "AddGameParticipantResult",
                            "AddGameParticipantsResult",
                            "UpdateGameParticipantResult",
                            "UpdateGameParticipantsResult",
                            "AddUserToTeamInstanceResult",
                            "AddUsersToTeamInstanceResult");

            GraphQLObjectType error = schema.getObjectType("PlayerNotAddableError");
            assertThat(error.getInterfaces())
                    .extracting(GraphQLNamedType::getName)
                    .containsExactly("Error");
            assertThat(error.getFieldDefinitions())
                    .extracting(GraphQLFieldDefinition::getName)
                    .containsExactlyInAnyOrder("message", "userIds");
            assertThat(GraphQLTypeUtil.simplePrint(
                            error.getFieldDefinition("message").getType()))
                    .isEqualTo("String!");
            assertThat(GraphQLTypeUtil.simplePrint(
                            error.getFieldDefinition("userIds").getType()))
                    .isEqualTo("[ID!]!");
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
                    .as("Name the Java class <SchemaType> or <SchemaType>GraphQLDto, or list the member in"
                            + " UNION_MEMBERS_WITHOUT_DTO")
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
                    if (!UNION_MEMBERS_WITHOUT_DTO.contains(member.getName())) {
                        failures.add(abstractType.getName() + " -> " + member.getName() + ": no Java class");
                    }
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
