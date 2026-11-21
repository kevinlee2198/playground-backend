package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import java.beans.Introspector;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.data.annotation.QueryAnnotation;
import org.springframework.data.core.PropertyPath;
import org.springframework.data.core.TypeInformation;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.RepositoryDefinition;
import org.springframework.data.repository.core.support.AbstractRepositoryMetadata;
import org.springframework.data.repository.query.parser.Part;
import org.springframework.data.repository.query.parser.PartTree;
import org.springframework.util.ClassUtils;
import org.springframework.util.StringUtils;

/**
 * Derived query names must resolve one way (CLAUDE.md, "Repository queries"). For every name-parsed query method of a
 * repository interface in {@code src/main}, each property expression in its name (each predicate part and each
 * {@code OrderBy} property) must:
 *
 * <ol>
 *   <li><b>have one reading</b>: exactly one way of cutting it into a property path of the entity resolves. It may
 *       be cut at any camel-case word boundary and must be cut at every {@code _}, so writing a path with {@code _}
 *       is how an ambiguous name is fixed;
 *   <li><b>be read that way by Spring Data</b>: {@link PartTree} resolves it to that same path;
 *   <li><b>not mix {@code _} with camel case</b>: a path written with {@code _} has one at every boundary;
 *   <li><b>use {@code _} only where it is needed</b>: written in camelCase, the same path would have another reading
 *       or Spring Data would not read it as that path. {@link #LEGACY_UNNEEDED_UNDERSCORE} lists the methods that
 *       predate this rule.
 * </ol>
 *
 * <p>Each failure is one line, {@code Repository.method: "Expression" [check]: what is wrong. What to write
 * instead.}, and every failure of every method is reported together.
 *
 * <p>The checks read the entity classes only: no application context, no database.
 *
 * <p>Known limits (none of these exists in this codebase today):
 *
 * <ul>
 *   <li>A derived query whose name and erased parameter types match a {@link SimpleJpaRepository} method, such as
 *       {@code findById(UUID)} on a {@code Long}-id repository, is taken for a base-class method and not checked.
 *   <li>{@code @Procedure} methods and methods backed by a JPA {@code @NamedQuery} are checked as derived queries,
 *       and fail.
 *   <li>A custom {@code repositoryBaseClass} would need its own base-class rule in {@link #isBaseClassMethod}.
 *   <li>Value types outside {@code java.*} that JPA cannot traverse either (a JTS {@code Point}, a JSON-mapped
 *       record) are still traversed here. That can only raise a false second reading, never hide one.
 *   <li>A method on an application super-interface that does not extend {@code Repository} and has no
 *       implementation is parsed by Spring Data as a derived query, but skipped here as a fragment method.
 * </ul>
 */
class RepositoryQueryNamingConventionsTest {

    /**
     * Floors against discovery silently losing a module: a scanner or filter change, or repositories compiled
     * somewhere the scan no longer sees, would leave fewer methods checked and the test still green. They sit just
     * under the counts of 2026-11-20 (67 repositories, 231 derived queries); lower them deliberately when repositories
     * or queries are really removed.
     */
    private static final int MIN_REPOSITORIES = 60;

    private static final int MIN_DERIVED_QUERIES = 200;

    /**
     * Methods exempt from check 4 because they predate it. The list only shrinks: rename a method and delete its
     * entry, never add one. When the test reports an entry as stale (renamed, fixed or removed), delete the entry.
     */
    static final Set<String> LEGACY_UNNEEDED_UNDERSCORE = Set.of(
            "GameMediaRepository.findByAddedBy_IdAndGame_IdAndType",
            "GameMediaRepository.findByGame_Id",
            "GameMediaRepository.findByGame_IdAndType",
            "GameMediaRepository.findByResource_Id",
            "GameMediaRepository.findByUrlAndGame_Id",
            "IndividualParticipantRepository.findByGame_Id",
            "IndividualParticipantRepository.findByGame_IdAndUserId",
            "NotificationRepository.findByIdInAndUser_Id",
            "NotificationRepository.findByUser_Id",
            "TeamInstanceRepository.existsByGame_IdAndRoster_Id",
            "TeamInstanceRepository.existsByIdAndRoster_Id",
            "TeamInstanceRepository.findByGame_Id",
            "TeamInstanceRepository.findByGame_IdIn",
            "TeamInstanceRepository.findWithRosterByGame_IdIn");

    /** The tag of a check-4 violation, the only kind {@link #LEGACY_UNNEEDED_UNDERSCORE} exempts. */
    private static final String UNNEEDED_UNDERSCORE = "[_ only where needed]";

    /** Where this test's own classes load from; its fixtures and any other test-only repository are left out. */
    private static final URL TEST_CLASSES = RepositoryQueryNamingConventionsTest.class
            .getProtectionDomain()
            .getCodeSource()
            .getLocation();

    /** {@code PartTree}'s subject, everything up to the first {@code By} (copied from {@code PartTree} 4.1). */
    private static final Pattern SUBJECT =
            Pattern.compile("^(find|read|get|query|search|stream|count|exists|delete|remove)((\\p{Lu}.*?))??By");

    /** {@code PartTree}'s keyword split: the keyword, followed by the start of the next word. */
    private static final String KEYWORD_SPLIT = "(%s)(?=(\\p{Lu}|\\P{InBASIC_LATIN}))";

    /** {@code OrderBySource}'s split between sort properties. */
    private static final String ORDER_SPLIT = "(?<=Asc|Desc)(?=\\p{Lu})";

    /** A camel-case word, the unit {@code SimplePropertyPath} cuts at. */
    private static final Pattern CAMEL_CASE_WORD = Pattern.compile("\\p{Lu}[\\p{Ll}\\p{Nd}]*|[\\p{Ll}\\p{Nd}]+");

    /** A spelling a failure suggests: {@code Write it as X.}, or {@code (write X)} for one of several readings. */
    private static final Pattern SUGGESTED_SPELLING = Pattern.compile("Write it as (\\w+)\\.|\\(write (\\w+)\\)");

    @Nested
    class ApplicationRepositories {

        @Test
        void everyDerivedQueryNameResolvesOneWay() {
            List<Class<?>> repositories = mainRepositories();
            List<String> violations = new ArrayList<>();
            int derivedQueries = 0;
            for (Class<?> repository : repositories) {
                derivedQueries += derivedQueries(repository).size();
                violations.addAll(violationsOf(repository));
            }

            assertThat(repositories)
                    .as("repository interfaces found under com.wilton.playground")
                    .hasSizeGreaterThanOrEqualTo(MIN_REPOSITORIES);
            assertThat(derivedQueries).as("derived query methods found").isGreaterThanOrEqualTo(MIN_DERIVED_QUERIES);
            assertThat(withoutLegacy(violations, LEGACY_UNNEEDED_UNDERSCORE))
                    .as("Derived query names must resolve one way (CLAUDE.md, \"Repository queries\")")
                    .isEmpty();
            assertThat(staleEntries(LEGACY_UNNEEDED_UNDERSCORE, violations))
                    .as("These LEGACY_UNNEEDED_UNDERSCORE entries no longer have an unneeded \"_\" (renamed, fixed or"
                            + " removed): delete them")
                    .isEmpty();
        }
    }

    /** The guard pointed at fixture repositories, so each kind of name it must pass or fail stays proven. */
    @Nested
    class Guard {

        @Test
        void camelCaseNestedNamesPass() {
            assertThat(violationsOf(CamelCaseRoomRepository.class)).isEmpty();
        }

        @Test
        void aNeededUnderscorePathPassesIncludingThreeSegmentsThroughACollection() {
            assertThat(violationsOf(NeededUnderscoreTeamRepository.class)).isEmpty();
        }

        @Test
        void aNameWithTwoReadingsFailsAndNamesBoth() {
            assertThat(violationsOf(AmbiguousTicketRepository.class))
                    .anySatisfy(violation -> assertThat(violation)
                            .startsWith("AmbiguousTicketRepository.findByGameId: \"GameId\" [one reading]")
                            .contains("game.id (write Game_Id)", "gameId (no spelling of its own)", "@Query"));
        }

        @Test
        void anOrderByPropertyWithTwoReadingsFailsToo() {
            assertThat(violationsOf(AmbiguousTicketRepository.class))
                    .anySatisfy(violation -> assertThat(violation)
                            .startsWith(
                                    "AmbiguousTicketRepository.findByTitleOrderByGameIdDesc: \"GameId\" [one reading]")
                            .contains("game.id", "gameId"));
        }

        @Test
        void everyFailingMethodIsReportedNotOnlyTheFirst() {
            assertThat(violationsOf(AmbiguousTicketRepository.class)).hasSize(2);
        }

        @Test
        void theSameAmbiguousPathWrittenWithUnderscoresPasses() {
            assertThat(violationsOf(EscapedTicketRepository.class)).isEmpty();
        }

        @Test
        void aNameWithNoReadingFails() {
            assertThat(violationsOf(SurrogateRoomRepository.class))
                    .anySatisfy(violation -> assertThat(violation)
                            .startsWith("SurrogateRoomRepository.findByMembersId_UserId: \"MembersId_UserId\""
                                    + " [one reading]: no cut"));
        }

        /**
         * {@code MembersId_UserId} has one reading, {@code members.id.userId}, so check 1 passes; it fails check 3
         * because {@code Members|Id} is a boundary without {@code _}. Spring Data 4.1.1 also reads it as
         * {@code members.user.id} (spring-data-commons #3533), which check 2 reports as well; 4.1.2 reads it
         * correctly, so check 3 is the one that holds on every version.
         */
        @Test
        void aNameMixingUnderscoreWithCamelCaseFails() {
            assertThat(violationsOf(MixedRoomRepository.class))
                    .anySatisfy(violation -> assertThat(violation)
                            .startsWith("MixedRoomRepository.findByMembersId_UserId: \"MembersId_UserId\""
                                    + " [no mixed names]")
                            .contains("members.id.userId"));
        }

        /**
         * A mixed name is told one spelling, the same in every message about it (check 3, and check 2 on 4.1.1): the
         * camelCase form when that reads one way, else the {@code _} form.
         */
        @Test
        void aMixedNameIsToldTheOneSpellingThatPasses() {
            assertThat(violationsOf(MixedMembersUserRoomRepository.class))
                    .isNotEmpty()
                    .allSatisfy(violation -> assertThat(violation).endsWith("Write it as MembersUserId."))
                    .anySatisfy(violation -> assertThat(violation).contains("[no mixed names]"));
            assertThat(violationsOf(MixedSeatsPlayerTeamRepository.class))
                    .isNotEmpty()
                    .allSatisfy(violation -> assertThat(violation).endsWith("Write it as Seats_Player_Id."))
                    .anySatisfy(violation -> assertThat(violation).contains("[no mixed names]"));
        }

        /** Every spelling a fixture's failure suggests, checked on its own, passes all four checks. */
        @Test
        void everySuggestedSpellingPassesAllFourChecks() {
            List<String> suggestions = new ArrayList<>();
            List<String> failures = new ArrayList<>();
            for (Class<?> repository : fixtureRepositories()) {
                Class<?> domainType =
                        AbstractRepositoryMetadata.getMetadata(repository).getDomainType();
                for (String violation : violationsOf(repository)) {
                    Matcher suggested = SUGGESTED_SPELLING.matcher(violation);
                    while (suggested.find()) {
                        String spelling = suggested.group(1) != null ? suggested.group(1) : suggested.group(2);
                        suggestions.add(spelling);
                        failures.addAll(expressionViolations(
                                repository.getSimpleName() + " suggests " + spelling,
                                spelling,
                                parseAlone(spelling, domainType),
                                domainType));
                    }
                }
            }
            assertThat(suggestions)
                    .as("spellings suggested by the fixtures' failures")
                    .hasSizeGreaterThan(5);
            assertThat(failures).isEmpty();
        }

        @Test
        void aCustomFragmentsMethodsAreNotDerivedQueries() {
            assertThat(derivedQueries(FragmentRoomRepository.class))
                    .extracting(Method::getName)
                    .containsExactly("findByGameId");
            assertThat(violationsOf(FragmentRoomRepository.class)).isEmpty();
        }

        @Test
        void aRejectionNoSingleExpressionExplainsIsReportedForTheName() {
            assertThat(violationsOf(DoubleOrderByTicketRepository.class))
                    .singleElement()
                    .satisfies(
                            violation -> assertThat(violation)
                                    .startsWith(
                                            "DoubleOrderByTicketRepository.findByTitleOrderByIdOrderByTitle [parser agrees]:"
                                                    + " Spring Data rejects the name: OrderBy must not be used more than once"));
        }

        @Test
        void aNameSpringDataRejectsFailsWithItsSpelling() {
            assertThat(violationsOf(ZipCodePersonRepository.class))
                    .anySatisfy(violation -> assertThat(violation)
                            .startsWith("ZipCodePersonRepository.findByAddressZipCode: \"AddressZipCode\""
                                    + " [parser agrees]: Spring Data rejects it")
                            .endsWith("Write it as Address_ZipCode."));
        }

        @Test
        void anUnderscoreSpringDataNeedsPasses() {
            assertThat(violationsOf(EscapedZipCodePersonRepository.class)).isEmpty();
        }

        @Test
        void anUnneededUnderscoreFails() {
            assertThat(violationsOf(UnneededUnderscoreRoomRepository.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation)
                            .startsWith("UnneededUnderscoreRoomRepository.findByGame_Host_Id: \"Game_Host_Id\" "
                                    + UNNEEDED_UNDERSCORE)
                            .endsWith("Write it as GameHostId."));
        }

        @Test
        void aLegacyEntryExemptsOnlyItsUnneededUnderscore() {
            List<String> unneeded = violationsOf(UnneededUnderscoreRoomRepository.class);
            Set<String> legacy = Set.of("UnneededUnderscoreRoomRepository.findByGame_Host_Id");
            assertThat(withoutLegacy(unneeded, legacy)).isEmpty();
            assertThat(staleEntries(legacy, unneeded)).isEmpty();

            List<String> ambiguous = violationsOf(AmbiguousTicketRepository.class);
            assertThat(withoutLegacy(ambiguous, Set.of("AmbiguousTicketRepository.findByGameId")))
                    .hasSize(2);
        }

        @Test
        void aLegacyEntryThatNoLongerViolatesOrNoLongerExistsIsStale() {
            assertThat(staleEntries(
                            Set.of("EscapedTicketRepository.findByGame_Id", "EscapedTicketRepository.findByGone_Id"),
                            violationsOf(EscapedTicketRepository.class)))
                    .containsExactly("EscapedTicketRepository.findByGame_Id", "EscapedTicketRepository.findByGone_Id");
        }

        @Test
        void enumAndJdkTypesAreNotTraversed() {
            assertThat(violationsOf(JdkTypedBookingRepository.class)).isEmpty();
        }

        @Test
        void derivedQueriesOfAnApplicationBaseInterfaceAreCheckedForEachRepository() {
            assertThat(derivedQueries(RoomGameLinkedRepository.class))
                    .extracting(Method::getName)
                    .containsExactly("findByGameId");
            assertThat(violationsOf(RoomGameLinkedRepository.class)).isEmpty();
            assertThat(violationsOf(TicketGameLinkedRepository.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation)
                            .startsWith("TicketGameLinkedRepository.findByGameId: \"GameId\" [one reading]"));
        }

        @Test
        void aNestedOrderByPropertyPasses() {
            assertThat(violationsOf(OrderedRoomRepository.class)).isEmpty();
        }

        @Test
        void queryAnnotatedAndBaseClassMethodsAreNotDerivedQueries() {
            assertThat(derivedQueries(IgnoredRoomRepository.class))
                    .extracting(Method::getName)
                    .containsExactly("findByGameId");
            assertThat(violationsOf(IgnoredRoomRepository.class)).isEmpty();
        }

        /** No fixture name reaches this on Spring Data 4.1.2, where the parser reads every one-reading path right. */
        @Test
        void aPathSpringDataResolvesDifferentlyFails() {
            assertThat(expressionViolations("X.findByGameId", "GameId", new Parse("game.title", null), Room.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation)
                            .startsWith("X.findByGameId: \"GameId\" [parser agrees]: Spring Data resolves it to"
                                    + " game.title"));
        }

        /** Defensive: fires only if {@link #propertyExpressions} stops matching {@code PartTree}. */
        @Test
        void aPartCountDifferentFromPartTreesIsReported() {
            assertThat(checkExpressions(
                            "X.findByGameIdAndId",
                            List.of("GameId", "Id"),
                            List.of(new Parse("game.id", null)),
                            Room.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation).contains("update propertyExpressions()"));
        }

        @Test
        void readingsCutAtCamelCaseWordsAndAlwaysAtUnderscores() {
            assertThat(readings("GameId", Ticket.class))
                    .extracting(Reading::dotPath)
                    .containsExactlyInAnyOrder("gameId", "game.id");
            assertThat(readings("Game_Id", Ticket.class))
                    .extracting(Reading::dotPath)
                    .containsExactly("game.id");
            assertThat(readings("MembersId_UserId", Room.class))
                    .extracting(Reading::dotPath)
                    .containsExactly("members.id.userId");
            assertThat(readings("MembersUserId", Room.class))
                    .extracting(Reading::dotPath)
                    .containsExactly("members.user.id");
        }
    }

    /** {@link #propertyExpressions} repeats part of {@code PartTree}'s split; these pin it. */
    @Nested
    class PropertyExpressions {

        @Test
        void skipsTheSubjectAndSplitsAndOrAndOrderBy() {
            assertThat(propertyExpressions(
                            "findTop3WithUserByLeagueIdAndDepartedAtIsNullOrRoleNotOrderByAcceptedAtAscIdDesc"))
                    .containsExactly("LeagueId", "DepartedAt", "Role", "AcceptedAt", "Id");
        }

        @Test
        void keepsUnderscoresAndStripsKeywords() {
            assertThat(propertyExpressions("existsByAddedBy_IdAndGame_IdInAndUrlNotLike"))
                    .containsExactly("AddedBy_Id", "Game_Id", "Url");
        }

        @Test
        void stripsIgnoreCase() {
            assertThat(propertyExpressions("findByNameContainingIgnoreCase")).containsExactly("Name");
            assertThat(propertyExpressions("findByNameAndCityAllIgnoreCase")).containsExactly("Name", "City");
        }

        @Test
        void readsAnOrderByWithoutAPredicate() {
            assertThat(propertyExpressions("findAllByOrderByCreatedAtDesc")).containsExactly("CreatedAt");
        }
    }

    // ---- discovery ----

    /** Every repository interface under {@code com.wilton.playground} outside this test's own output, by name. */
    private static List<Class<?>> mainRepositories() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                return definition.getMetadata().isInterface();
            }
        };
        scanner.addIncludeFilter(new AssignableTypeFilter(Repository.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(RepositoryDefinition.class));
        scanner.addExcludeFilter(new AnnotationTypeFilter(NoRepositoryBean.class));
        List<Class<?>> repositories = new ArrayList<>();
        for (BeanDefinition candidate : scanner.findCandidateComponents("com.wilton.playground")) {
            Class<?> repository =
                    ClassUtils.resolveClassName(candidate.getBeanClassName(), ClassUtils.getDefaultClassLoader());
            if (!TEST_CLASSES.equals(
                    repository.getProtectionDomain().getCodeSource().getLocation())) {
                repositories.add(repository);
            }
        }
        repositories.sort(Comparator.comparing(Class::getName));
        return repositories;
    }

    /** The fixture repositories nested in this class, by name. */
    private static List<Class<?>> fixtureRepositories() {
        return Arrays.stream(RepositoryQueryNamingConventionsTest.class.getDeclaredClasses())
                .filter(type -> type.isInterface()
                        && Repository.class.isAssignableFrom(type)
                        && !type.isAnnotationPresent(NoRepositoryBean.class))
                .sorted(Comparator.comparing(Class::getName))
                .toList();
    }

    /**
     * The name-parsed query methods of {@code repository}: declared on it or on an application base interface (a
     * {@code @NoRepositoryBean} parent, checked here against this repository's entity), abstract (not {@code default},
     * {@code static} or private), without a query annotation ({@code @Query}, {@code @NativeQuery}), and not a
     * redeclared method of the base class. Spring Data's own interfaces are skipped, and so is a custom fragment
     * interface, which does not extend {@link Repository}.
     */
    static List<Method> derivedQueries(Class<?> repository) {
        return Arrays.stream(repository.getMethods())
                .filter(method -> isApplicationRepositoryMethod(method, repository))
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .filter(method -> !AnnotatedElementUtils.hasAnnotation(method, QueryAnnotation.class))
                .filter(method -> !isBaseClassMethod(method))
                .sorted(Comparator.comparing(Method::getName))
                .toList();
    }

    private static boolean isApplicationRepositoryMethod(Method method, Class<?> repository) {
        Class<?> declaring = method.getDeclaringClass();
        return declaring == repository
                || (Repository.class.isAssignableFrom(declaring)
                        && !declaring.getName().startsWith("org.springframework."));
    }

    /**
     * Spring Data sends a redeclared CRUD method ({@code save}, {@code findById}) to the repository base class instead
     * of parsing its name. The class that decides this ({@code DefaultRepositoryInformation}) is package-private, so
     * this repeats its rule against {@link SimpleJpaRepository}.
     */
    private static boolean isBaseClassMethod(Method method) {
        return Arrays.stream(SimpleJpaRepository.class.getMethods())
                .anyMatch(base -> base.getName().equals(method.getName()) && accepts(base, method));
    }

    private static boolean accepts(Method base, Method method) {
        Class<?>[] baseTypes = base.getParameterTypes();
        Class<?>[] types = method.getParameterTypes();
        if (baseTypes.length != types.length) {
            return false;
        }
        for (int i = 0; i < types.length; i++) {
            if (!ClassUtils.isAssignable(baseTypes[i], types[i])) {
                return false;
            }
        }
        return true;
    }

    // ---- the legacy list ----

    /** {@code violations} without the check-4 reports of the methods listed in {@code legacy}. */
    static List<String> withoutLegacy(List<String> violations, Set<String> legacy) {
        return violations.stream()
                .filter(violation -> legacy.stream().noneMatch(entry -> isUnneededUnderscoreOf(violation, entry)))
                .toList();
    }

    /** The entries of {@code legacy} that no check-4 report in {@code violations} matches any more, sorted. */
    static List<String> staleEntries(Set<String> legacy, List<String> violations) {
        return legacy.stream()
                .filter(entry -> violations.stream().noneMatch(violation -> isUnneededUnderscoreOf(violation, entry)))
                .sorted()
                .toList();
    }

    private static boolean isUnneededUnderscoreOf(String violation, String method) {
        return violation.startsWith(method + ": ") && violation.contains(UNNEEDED_UNDERSCORE);
    }

    // ---- the checks ----

    /** Every rule violation in the derived queries of {@code repository}, each naming the repository and method. */
    static List<String> violationsOf(Class<?> repository) {
        Class<?> domainType = AbstractRepositoryMetadata.getMetadata(repository).getDomainType();
        List<String> violations = new ArrayList<>();
        for (Method method : derivedQueries(repository)) {
            violations.addAll(methodViolations(
                    repository.getSimpleName() + "." + method.getName(), method.getName(), domainType));
        }
        return violations;
    }

    /** What Spring Data made of one property expression: the path it resolved, or why it rejected it. */
    record Parse(@Nullable String path, @Nullable String rejection) {}

    /**
     * The checks on every property expression of one method name. {@link PartTree} does not say which part it
     * rejected, so when it rejects the name each expression is parsed alone to find the one Spring Data cannot read.
     */
    private static List<String> methodViolations(String label, String methodName, Class<?> domainType) {
        List<String> expressions = propertyExpressions(methodName);
        List<Parse> parses;
        String nameRejection = null;
        try {
            parses = parsedPaths(methodName, domainType).stream()
                    .map(path -> new Parse(path, null))
                    .toList();
        } catch (RuntimeException e) {
            nameRejection = e.getMessage();
            parses = expressions.stream()
                    .map(expression -> parseAlone(expression, domainType))
                    .toList();
        }
        List<String> violations = new ArrayList<>(checkExpressions(label, expressions, parses, domainType));
        if (nameRejection != null && parses.stream().allMatch(parse -> parse.rejection() == null)) {
            violations.add(label + " [parser agrees]: Spring Data rejects the name: " + nameRejection);
        }
        return violations;
    }

    /** What Spring Data makes of {@code expression} on its own, the way {@link Part} resolves one part. */
    private static Parse parseAlone(String expression, Class<?> domainType) {
        try {
            return new Parse(PropertyPath.from(expression, domainType).toDotPath(), null);
        } catch (RuntimeException e) {
            return new Parse(null, e.getMessage());
        }
    }

    /** The property paths {@link PartTree} resolves, predicate parts first, then {@code OrderBy} properties. */
    private static List<String> parsedPaths(String methodName, Class<?> domainType) {
        PartTree tree = new PartTree(methodName, domainType);
        List<String> paths = new ArrayList<>();
        for (Part part : tree.getParts()) {
            paths.add(part.getProperty().toDotPath());
        }
        for (Sort.Order order : tree.getSort()) {
            paths.add(order.getProperty());
        }
        return paths;
    }

    /** Checks each expression against what Spring Data made of it; the two lists must line up one to one. */
    static List<String> checkExpressions(
            String label, List<String> expressions, List<Parse> parses, Class<?> domainType) {
        if (parses.size() != expressions.size()) {
            return List.of(label + ": this test reads " + expressions + " but Spring Data parses "
                    + parses.stream().map(Parse::path).toList() + "; update propertyExpressions() to match PartTree");
        }
        List<String> violations = new ArrayList<>();
        for (int i = 0; i < expressions.size(); i++) {
            violations.addAll(expressionViolations(label, expressions.get(i), parses.get(i), domainType));
        }
        return violations;
    }

    /** The four checks on one property expression, given what Spring Data made of it. */
    static List<String> expressionViolations(String label, String expression, Parse parse, Class<?> domainType) {
        String subject = label + ": \"" + expression + "\"";
        List<Reading> readings = readings(expression, domainType);
        if (readings.size() != 1) {
            return List.of(subject + " [one reading]: " + readingsProblem(readings, parse, domainType));
        }
        Reading reading = readings.getFirst();
        String path = reading.dotPath();
        String camelCase = String.join("", reading.segments());
        // Never null here: the "_" form of an expression's only reading has that reading only.
        String writeIt = " Write it as " + suggestedSpelling(reading, domainType) + ".";
        List<String> violations = new ArrayList<>();
        if (!path.equals(parse.path())) {
            String springData = parse.rejection() != null
                    ? "rejects it (" + parse.rejection() + ")"
                    : "resolves it to " + parse.path();
            violations.add(subject + " [parser agrees]: Spring Data " + springData + ", but its only reading on "
                    + domainType.getSimpleName() + " is " + path + "." + writeIt);
        }
        int underscores = StringUtils.countOccurrencesOf(expression, "_");
        if (underscores > 0 && underscores < reading.segments().size() - 1) {
            violations.add(subject + " [no mixed names]: it uses \"_\", but its reading " + path
                    + " has a boundary without one." + writeIt);
        } else if (underscores > 0 && readsOnlyAs(camelCase, path, domainType)) {
            violations.add(subject + " " + UNNEEDED_UNDERSCORE + ": " + camelCase + " already reads only as " + path
                    + ", and Spring Data reads it so too, so the \"_\" is not needed." + writeIt);
        }
        return violations;
    }

    /** Check 1's report for an expression with no reading or with several. */
    private static String readingsProblem(List<Reading> readings, Parse parse, Class<?> domainType) {
        String entity = domainType.getSimpleName();
        String parsed = parse.path() != null
                ? "; Spring Data picks " + parse.path()
                : "; Spring Data rejects it (" + parse.rejection() + ")";
        if (readings.isEmpty()) {
            return "no cut at its camel-case words and \"_\" is a property path of " + entity + parsed
                    + ". Name a path that exists, camelCase or with \"_\" at every boundary.";
        }
        String found = readings.stream()
                .map(reading -> {
                    String spelling = suggestedSpelling(reading, domainType);
                    return reading.dotPath()
                            + (spelling == null ? " (no spelling of its own)" : " (write " + spelling + ")");
                })
                .collect(Collectors.joining(", "));
        return "it reads " + readings.size() + " ways on " + entity + ": " + found + parsed
                + ". Write the path you mean as shown, or rename a property so only one reading is left; a path with no"
                + " spelling of its own can only be queried after a rename or with @Query.";
    }

    /**
     * The one spelling every message suggests for {@code reading}, chosen so that it passes all four checks: the
     * camelCase form when it has this reading only and Spring Data reads it so, else the {@code _} form when that has
     * this reading only, else none.
     */
    private static @Nullable String suggestedSpelling(Reading reading, Class<?> domainType) {
        String camelCase = String.join("", reading.segments());
        if (readsOnlyAs(camelCase, reading.dotPath(), domainType)) {
            return camelCase;
        }
        return readings(reading.explicit(), domainType).size() == 1 ? reading.explicit() : null;
    }

    /** Whether {@code camelCase} has {@code path} as its only reading and Spring Data resolves it to that path. */
    private static boolean readsOnlyAs(String camelCase, String path, Class<?> domainType) {
        List<Reading> readings = readings(camelCase, domainType);
        return readings.size() == 1
                && readings.getFirst().dotPath().equals(path)
                && path.equals(parseAlone(camelCase, domainType).path());
    }

    /**
     * The source text of each property expression in a derived query name: predicate parts first, then
     * {@code OrderBy} properties, in the order {@link PartTree} reports their resolved paths. Spring Data exposes only
     * the resolved paths, so this repeats {@code PartTree}'s split on the subject, {@code OrderBy}, {@code Or},
     * {@code And} and {@code IgnoreCase} (patterns copied from 4.1) and leaves each part's keyword to
     * {@link Part.Type}. If it ever disagrees with {@code PartTree} on the number of parts, the check reports it.
     */
    static List<String> propertyExpressions(String methodName) {
        Matcher subject = SUBJECT.matcher(methodName);
        String predicate = subject.find() ? methodName.substring(subject.end()) : methodName;
        String[] whereAndOrderBy = split(predicate.replaceFirst("AllIgnor(ing|e)Case", ""), "OrderBy");
        List<String> expressions = new ArrayList<>();
        for (String orPart : split(whereAndOrderBy[0], "Or")) {
            for (String part : split(orPart, "And")) {
                if (!part.isEmpty()) {
                    String withoutIgnoreCase = part.replaceFirst("Ignor(ing|e)Case", "");
                    expressions.add(StringUtils.capitalize(
                            Part.Type.fromProperty(withoutIgnoreCase).extractProperty(withoutIgnoreCase)));
                }
            }
        }
        if (whereAndOrderBy.length > 1) {
            for (String order : whereAndOrderBy[1].split(ORDER_SPLIT)) {
                expressions.add(order.replaceFirst("(Asc|Desc)$", ""));
            }
        }
        return expressions;
    }

    private static String[] split(String text, String keyword) {
        return Pattern.compile(KEYWORD_SPLIT.formatted(keyword)).split(text);
    }

    // ---- readings ----

    /**
     * Every way of cutting {@code expression} into a property path of {@code domainType}: at any camel-case word
     * boundary, and always at a {@code _}. Spring Data commits to the first cut that resolves and has no API for the
     * alternatives, so this enumeration is the one piece of the check this test owns.
     */
    static List<Reading> readings(String expression, Class<?> domainType) {
        List<Reading> readings = new ArrayList<>();
        for (List<String> segments : cuts(expression)) {
            Reading reading = resolve(segments, domainType);
            if (reading != null) {
                readings.add(reading);
            }
        }
        return readings;
    }

    /**
     * Every way of cutting {@code expression} into segments, built word by word: the first word after the start or a
     * {@code _} begins a new segment; any other word either joins the segment before it or begins a new one.
     */
    private static List<List<String>> cuts(String expression) {
        List<List<String>> cuts = List.of(List.of());
        for (String piece : expression.split("_", -1)) {
            List<String> words = CAMEL_CASE_WORD
                    .matcher(piece)
                    .results()
                    .map(MatchResult::group)
                    .toList();
            if (words.isEmpty()) {
                return List.of();
            }
            for (int i = 0; i < words.size(); i++) {
                String word = words.get(i);
                List<List<String>> longer = new ArrayList<>();
                for (List<String> cut : cuts) {
                    if (i > 0) {
                        List<String> joined = new ArrayList<>(cut);
                        joined.set(joined.size() - 1, joined.getLast() + word);
                        longer.add(joined);
                    }
                    longer.add(Stream.concat(cut.stream(), Stream.of(word)).toList());
                }
                cuts = longer;
            }
        }
        return cuts;
    }

    /**
     * The reading {@code segments} name on {@code domainType}, or null if one of them is not a property. A path ends at
     * an enum or JDK type: their private fields ({@code String.value}, {@code Enum.name}, {@code LocalDateTime.time})
     * look like properties, but JPA cannot traverse them.
     */
    private static @Nullable Reading resolve(List<String> segments, Class<?> domainType) {
        TypeInformation<?> owner = TypeInformation.of(domainType);
        List<String> properties = new ArrayList<>();
        for (String segment : segments) {
            if (!properties.isEmpty() && isLeafType(owner.getType())) {
                return null;
            }
            String name = propertyName(owner, segment);
            if (name == null) {
                return null;
            }
            properties.add(name);
            owner = owner.getRequiredProperty(name).getRequiredActualType();
        }
        return new Reading(segments, properties);
    }

    private static boolean isLeafType(Class<?> type) {
        return type.isEnum() || type.getName().startsWith("java.");
    }

    /** The property {@code segment} names on {@code owner}, looked up as {@code SimplePropertyPath} does. */
    private static @Nullable String propertyName(TypeInformation<?> owner, String segment) {
        for (String name : List.of(Introspector.decapitalize(segment), StringUtils.uncapitalize(segment))) {
            if (owner.getProperty(name) != null) {
                return name;
            }
        }
        return null;
    }

    /**
     * One way of cutting an expression into a property path: the cut text ({@code Members}, {@code User},
     * {@code Id}) and the properties it names ({@code members.user.id}).
     */
    record Reading(List<String> segments, List<String> properties) {

        String dotPath() {
            return String.join(".", properties);
        }

        /** The expression written with {@code _} at every boundary. */
        String explicit() {
            return String.join("_", segments);
        }
    }

    // ---- fixtures: never Spring beans, only read by the guard ----

    static class Player {
        Long id;
        String name;
    }

    static class Game {
        Long id;
        String title;
        Player host;
    }

    static class MemberKey {
        Long roomId;
        Long userId;
    }

    static class Member {
        MemberKey id;
        Player user;
    }

    static class Room {
        Long id;
        Game game;
        Set<Member> members;
    }

    /** Has both a {@code game} association and a scalar {@code gameId}, so {@code GameId} reads two ways. */
    static class Ticket {
        Long id;
        String title;
        Game game;
        Long gameId;
    }

    /** Has both a {@code player} association and a scalar {@code playerId}. */
    static class Seat {
        Long id;
        Player player;
        Long playerId;
    }

    /** Reaches {@link Seat} through a collection, so {@code SeatsPlayerId} reads two ways. */
    static class Team {
        Long id;
        Set<Seat> seats;
    }

    static class SurrogateMember {
        Long id;
        Player user;
    }

    /** Its members have a surrogate {@code Long} id, the shape of today's {@code ChatRoom}. */
    static class SurrogateRoom {
        Long id;
        Set<SurrogateMember> members;
    }

    static class Address {
        String zipCode;
    }

    /**
     * The reference documentation's example: {@code addressZip} captures {@code AddressZipCode}, and Spring Data
     * does not back off once a head resolves, so it rejects the name although {@code address.zipCode} exists.
     */
    static class Person {
        Long id;
        Address address;
        String addressZip;
    }

    enum Status {
        OPEN,
        CLOSED
    }

    /**
     * An enum and {@code java.time} properties next to scalars named after them: the JDK types' private fields
     * ({@code Enum.name}, {@code LocalDateTime.time}) look like properties but JPA cannot traverse them.
     */
    static class Booking {
        Long id;
        Status status;
        String statusName;
        LocalDateTime start;
        LocalTime startTime;
    }

    interface CamelCaseRoomRepository extends Repository<Room, Long> {

        List<Room> findByGameIdAndMembersUserId(Long gameId, Long userId);

        List<Room> findByGameHostId(Long hostId);
    }

    interface NeededUnderscoreTeamRepository extends Repository<Team, Long> {

        List<Team> findBySeats_Player_Id(Long playerId);
    }

    interface AmbiguousTicketRepository extends Repository<Ticket, Long> {

        List<Ticket> findByGameId(Long gameId);

        List<Ticket> findByTitleOrderByGameIdDesc(String title);
    }

    interface EscapedTicketRepository extends Repository<Ticket, Long> {

        List<Ticket> findByGame_Id(Long gameId);
    }

    interface SurrogateRoomRepository extends Repository<SurrogateRoom, Long> {

        List<SurrogateRoom> findByMembersId_UserId(Long userId);
    }

    interface MixedRoomRepository extends Repository<Room, Long> {

        List<Room> findByMembersId_UserId(Long userId);
    }

    /** Its camelCase form {@code MembersUserId} reads one way, so that is the spelling to suggest. */
    interface MixedMembersUserRoomRepository extends Repository<Room, Long> {

        List<Room> findByMembersUser_Id(Long userId);
    }

    /** Its camelCase form {@code SeatsPlayerId} reads two ways, so the {@code _} form is the spelling to suggest. */
    interface MixedSeatsPlayerTeamRepository extends Repository<Team, Long> {

        List<Team> findBySeatsPlayer_Id(Long playerId);
    }

    /** A custom fragment: it does not extend {@link Repository}, and its implementation, not the parser, serves it. */
    interface RoomSearchFragment {

        /** Not a property path, so it would fail if it were parsed. */
        List<Room> findByNoSuchProperty();
    }

    interface FragmentRoomRepository extends Repository<Room, Long>, RoomSearchFragment {

        List<Room> findByGameId(Long gameId);
    }

    /** Each expression parses alone; only the whole name breaks a rule ({@code OrderBy} twice). */
    interface DoubleOrderByTicketRepository extends Repository<Ticket, Long> {

        List<Ticket> findByTitleOrderByIdOrderByTitle(String title);
    }

    interface ZipCodePersonRepository extends Repository<Person, Long> {

        List<Person> findByAddressZipCode(String zipCode);
    }

    interface EscapedZipCodePersonRepository extends Repository<Person, Long> {

        List<Person> findByAddress_ZipCode(String zipCode);
    }

    interface UnneededUnderscoreRoomRepository extends Repository<Room, Long> {

        List<Room> findByGame_Host_Id(Long hostId);
    }

    interface JdkTypedBookingRepository extends Repository<Booking, Long> {

        List<Booking> findByStatusName(String statusName);

        List<Booking> findByStartTime(LocalTime startTime);
    }

    @NoRepositoryBean
    interface GameLinkedRepository<T> extends Repository<T, Long> {

        List<T> findByGameId(Long gameId);
    }

    interface RoomGameLinkedRepository extends GameLinkedRepository<Room> {}

    interface TicketGameLinkedRepository extends GameLinkedRepository<Ticket> {}

    interface OrderedRoomRepository extends Repository<Room, Long> {

        List<Room> findByGameIdOrderByGameHostNameAsc(Long gameId);
    }

    interface IgnoredRoomRepository extends CrudRepository<Room, Long> {

        /** Not a property path, so it would fail if it were parsed. */
        @Query("select r from Room r")
        List<Room> findByNoSuchProperty();

        @Override
        Optional<Room> findById(Long id);

        default List<Room> findByNothingElse() {
            return List.of();
        }

        List<Room> findByGameId(Long gameId);
    }
}
