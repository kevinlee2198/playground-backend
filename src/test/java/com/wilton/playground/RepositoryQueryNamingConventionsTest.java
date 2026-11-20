package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import java.beans.Introspector;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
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
 * Derived query names must resolve one way (CLAUDE.md, "Repository queries"). For every name-parsed query method
 * declared on a repository interface in {@code src/main}, each property expression in its name (each predicate part
 * and each {@code OrderBy} property) must:
 *
 * <ol>
 *   <li><b>have one reading</b>: exactly one way of cutting it into a property path of the entity resolves. It may
 *       be cut at any camel-case word boundary and must be cut at every {@code _}, so writing a path with {@code _}
 *       is how an ambiguous name is fixed;
 *   <li><b>be read that way by Spring Data</b>: {@link PartTree} resolves it to that same path;
 *   <li><b>not mix {@code _} with camel case</b>: a path written with {@code _} has one at every boundary.
 * </ol>
 *
 * <p>The checks read the entity classes only: no application context, no database.
 */
class RepositoryQueryNamingConventionsTest {

    /**
     * Floors against a vacuous pass: a scanner that finds nothing, or an exclusion that drops every method, would
     * leave nothing to check and the test green. They sit well under the counts of 2026-11-20 (67 repositories, 231
     * derived queries) so that deleting repositories or methods never trips them.
     */
    private static final int MIN_REPOSITORIES = 50;

    private static final int MIN_DERIVED_QUERIES = 150;

    /** Where {@code src/main} classes load from; leaves this test's fixtures and any test-only repository out. */
    private static final URL MAIN_CLASSES =
            PlaygroundApplication.class.getProtectionDomain().getCodeSource().getLocation();

    /** {@code PartTree}'s subject, everything up to the first {@code By} (copied from {@code PartTree} 4.1). */
    private static final Pattern SUBJECT =
            Pattern.compile("^(find|read|get|query|search|stream|count|exists|delete|remove)((\\p{Lu}.*?))??By");

    /** {@code PartTree}'s keyword split: the keyword, followed by the start of the next word. */
    private static final String KEYWORD_SPLIT = "(%s)(?=(\\p{Lu}|\\P{InBASIC_LATIN}))";

    /** {@code OrderBySource}'s split between sort properties. */
    private static final String ORDER_SPLIT = "(?<=Asc|Desc)(?=\\p{Lu})";

    /** A camel-case word, the unit {@code SimplePropertyPath} cuts at. */
    private static final Pattern CAMEL_CASE_WORD = Pattern.compile("\\p{Lu}[\\p{Ll}\\p{Nd}]*|[\\p{Ll}\\p{Nd}]+");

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
            assertThat(violations)
                    .as("Derived query names must resolve one way (CLAUDE.md, \"Repository queries\")")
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
        void explicitUnderscoreNamesPassIncludingThreeSegmentsThroughACollection() {
            assertThat(violationsOf(ExplicitRoomRepository.class)).isEmpty();
        }

        @Test
        void aNameWithTwoReadingsFailsAndNamesBoth() {
            assertThat(violationsOf(AmbiguousTicketRepository.class))
                    .anySatisfy(violation -> assertThat(violation)
                            .startsWith("AmbiguousTicketRepository.findByGameId: \"GameId\" [one reading]")
                            .contains("game.id", "gameId", "Game_Id", "@Query"));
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
                            .contains("members.id.userId", "Members_Id_UserId"));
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

    // ---- the guard ----

    /** Every top-level or nested repository interface compiled from {@code src/main}, by name. */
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
            if (MAIN_CLASSES.equals(
                    repository.getProtectionDomain().getCodeSource().getLocation())) {
                repositories.add(repository);
            }
        }
        repositories.sort(Comparator.comparing(Class::getName));
        return repositories;
    }

    /**
     * The name-parsed query methods {@code repository} declares itself: abstract (not {@code default}, {@code static}
     * or private), without a query annotation ({@code @Query}, {@code @NativeQuery}), and not a redeclared method of
     * the base class. Methods inherited from Spring Data's interfaces are not declared here, and a custom fragment's
     * methods are declared on the fragment interface, so neither is included.
     */
    static List<Method> derivedQueries(Class<?> repository) {
        return Arrays.stream(repository.getDeclaredMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .filter(method -> !AnnotatedElementUtils.hasAnnotation(method, QueryAnnotation.class))
                .filter(method -> !isBaseClassMethod(method))
                .sorted(Comparator.comparing(Method::getName))
                .toList();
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

    /** Every rule violation in the derived queries {@code repository} declares, each naming its method. */
    static List<String> violationsOf(Class<?> repository) {
        Class<?> domainType = AbstractRepositoryMetadata.getMetadata(repository).getDomainType();
        List<String> violations = new ArrayList<>();
        for (Method method : derivedQueries(repository)) {
            violations.addAll(methodViolations(
                    repository.getSimpleName() + "." + method.getName(), method.getName(), domainType));
        }
        return violations;
    }

    /**
     * The checks on every property expression of one method name. When Spring Data rejects the name, that is
     * reported and checks 1 and 3 still run on the text, so the message can say which readings exist.
     */
    private static List<String> methodViolations(String label, String methodName, Class<?> domainType) {
        List<String> expressions = propertyExpressions(methodName);
        List<String> violations = new ArrayList<>();
        List<String> parsedPaths = null;
        try {
            parsedPaths = parsedPaths(methodName, domainType);
        } catch (RuntimeException e) {
            violations.add(label + " [parser agrees]: Spring Data rejects the name: " + e.getMessage());
        }
        if (parsedPaths != null && parsedPaths.size() != expressions.size()) {
            return List.of(label + ": this test reads " + expressions + " but Spring Data parses " + parsedPaths
                    + "; update propertyExpressions() to match PartTree");
        }
        for (int i = 0; i < expressions.size(); i++) {
            String parsedPath = parsedPaths == null ? null : parsedPaths.get(i);
            violations.addAll(expressionViolations(label, expressions.get(i), parsedPath, domainType));
        }
        return violations;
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

    /**
     * The three checks on one property expression. {@code parsedPath} is what Spring Data resolved it to, or null
     * when Spring Data rejected the whole name (already reported).
     */
    private static List<String> expressionViolations(
            String label, String expression, @Nullable String parsedPath, Class<?> domainType) {
        String subject = label + ": \"" + expression + "\"";
        String entity = domainType.getSimpleName();
        List<Reading> readings = readings(expression, domainType);
        if (readings.size() != 1) {
            String parsed = parsedPath == null ? "" : "; Spring Data picks " + parsedPath;
            if (readings.isEmpty()) {
                return List.of(subject
                        + " [one reading]: no cut at its camel-case words and \"_\" is a property path of " + entity
                        + parsed + ". Name a path that exists, camelCase or with \"_\" at every boundary.");
            }
            String found = readings.stream()
                    .map(reading -> reading.dotPath() + " (" + reading.explicit() + ")")
                    .collect(Collectors.joining(", "));
            return List.of(subject + " [one reading]: it reads " + readings.size() + " ways on " + entity + ": " + found
                    + parsed + ". Write the path you mean with \"_\" at every boundary, or rename a property so only"
                    + " one reading is left. A single property (no \"_\" form) can only be queried after a rename or"
                    + " with @Query.");
        }
        Reading reading = readings.getFirst();
        List<String> violations = new ArrayList<>();
        if (parsedPath != null && !parsedPath.equals(reading.dotPath())) {
            violations.add(subject + " [parser agrees]: Spring Data resolves it to " + parsedPath
                    + ", but its only reading on " + entity + " is " + reading.dotPath() + ". Write it as "
                    + reading.explicit() + ".");
        }
        int underscores = StringUtils.countOccurrencesOf(expression, "_");
        if (underscores > 0 && underscores < reading.segments().size() - 1) {
            violations.add(subject + " [no mixed names]: it uses \"_\", but its reading " + reading.dotPath()
                    + " has a boundary without one. Write \"_\" at every boundary (" + reading.explicit()
                    + "), or at none (" + String.join("", reading.segments()) + ") if that reads one way.");
        }
        return violations;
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

    /** The reading {@code segments} name on {@code domainType}, or null if one of them is not a property. */
    private static @Nullable Reading resolve(List<String> segments, Class<?> domainType) {
        TypeInformation<?> owner = TypeInformation.of(domainType);
        List<String> properties = new ArrayList<>();
        for (String segment : segments) {
            String name = propertyName(owner, segment);
            if (name == null) {
                return null;
            }
            properties.add(name);
            owner = owner.getRequiredProperty(name).getRequiredActualType();
        }
        return new Reading(segments, properties);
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

    interface CamelCaseRoomRepository extends Repository<Room, Long> {

        List<Room> findByGameIdAndMembersUserId(Long gameId, Long userId);

        List<Room> findByGameHostId(Long hostId);
    }

    interface ExplicitRoomRepository extends Repository<Room, Long> {

        List<Room> findByMembers_User_Id(Long userId);

        List<Room> findByGame_Host_IdAndGame_Title(Long hostId, String title);
    }

    interface AmbiguousTicketRepository extends Repository<Ticket, Long> {

        List<Ticket> findByGameId(Long gameId);

        List<Ticket> findByTitleOrderByGameIdDesc(String title);
    }

    interface EscapedTicketRepository extends Repository<Ticket, Long> {

        List<Ticket> findByGame_Id(Long gameId);
    }

    interface MixedRoomRepository extends Repository<Room, Long> {

        List<Room> findByMembersId_UserId(Long userId);
    }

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
