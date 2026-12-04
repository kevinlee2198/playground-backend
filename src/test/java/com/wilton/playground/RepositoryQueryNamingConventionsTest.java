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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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

class RepositoryQueryNamingConventionsTest {

    private static final int MIN_REPOSITORIES = 60;

    private static final int MIN_DERIVED_QUERIES = 200;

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

    private static final Pattern SUGGESTION =
            Pattern.compile("Spring Data reads it as ([\\w.]+)\\. Write it as (\\w+)\\.$");

    @Nested
    class ApplicationRepositories {

        @Test
        void everyDerivedQueryNamePutsUnderscoreAtEveryStepIntoANestedObject() {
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
                    .as("Derived query names put \"_\" at every step into a nested object (CLAUDE.md, \"Repository"
                            + " queries\")")
                    .isEmpty();
        }
    }

    @Nested
    class Guard {

        @Test
        void camelCaseIntoARelationFailsAndNamesTheUnderscoreSpelling() {
            assertThat(violationsOf(CamelCaseRoomRepository.class))
                    .containsExactly(
                            "CamelCaseRoomRepository.findByGameHostId: \"GameHostId\" [one property per piece]: Room"
                                    + " has no property \"gameHostId\"; Spring Data reads it as game.host.id. Write it"
                                    + " as Game_Host_Id.",
                            "CamelCaseRoomRepository.findByGameIdAndMembersUserId: \"GameId\" [one property per"
                                    + " piece]: Room has no property \"gameId\"; Spring Data reads it as game.id. Write"
                                    + " it as Game_Id.",
                            "CamelCaseRoomRepository.findByGameIdAndMembersUserId: \"MembersUserId\" [one property"
                                    + " per piece]: Room has no property \"membersUserId\"; Spring Data reads it as"
                                    + " members.user.id. Write it as Members_User_Id.");
        }

        @Test
        void underscoreAtEveryStepPassesTwoAndThreeStepsDeepIncludingThroughACollection() {
            assertThat(violationsOf(UnderscoreRoomRepository.class)).isEmpty();
        }

        /**
         * {@code MembersId_UserId}'s first piece is not one property, whatever Spring Data makes of it: 4.1.1 reads it
         * as {@code members.user.id} (spring-data-commons #3533), 4.1.2 rejects it. Only the part of the message both
         * versions share is pinned for it.
         */
        @Test
        void aNameMixingUnderscoreWithACamelCaseStepFails() {
            assertThat(violationsOf(MixedRoomRepository.class))
                    .hasSize(3)
                    .contains(
                            "MixedRoomRepository.findByGame_HostId: \"Game_HostId\" [one property per piece]: Game has"
                                    + " no property \"hostId\"; Spring Data reads it as game.host.id. Write it as"
                                    + " Game_Host_Id.",
                            "MixedRoomRepository.findByMembers_UserId: \"Members_UserId\" [one property per piece]:"
                                    + " Member has no property \"userId\"; Spring Data reads it as members.user.id."
                                    + " Write it as Members_User_Id.")
                    .anySatisfy(violation -> assertThat(violation)
                            .startsWith("MixedRoomRepository.findByMembersId_UserId: \"MembersId_UserId\" [one property"
                                    + " per piece]: Room has no property \"membersId\"; "));
        }

        @Test
        void plainFieldsPassWithoutUnderscore() {
            assertThat(violationsOf(PlainEnrollmentRepository.class)).isEmpty();
        }

        @Test
        void anUnderscoreInsideAPlainFieldsNameFailsAndNothingIsSuggestedWhenSpringDataCannotReadIt() {
            assertThat(violationsOf(UnderscoreEnrollmentRepository.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation)
                            .startsWith("UnderscoreEnrollmentRepository.findByLeague_Id: \"League_Id\" [one property"
                                    + " per piece]: Enrollment has no property \"league\"; Spring Data cannot read it"
                                    + " either (")
                            .endsWith("Name a path that exists, with \"_\" at every step into a nested object and"
                                    + " nowhere else.")
                            .doesNotContain("Write it as"));
        }

        @Test
        void anEntityWithBothARelationAndAPlainFieldTakesBothSpellingsEachReadOneWay() {
            assertThat(violationsOf(BothTicketRepository.class)).isEmpty();
            assertThat(parsedPaths("findByGameId", Ticket.class)).containsExactly("gameId");
            assertThat(parsedPaths("findByGame_Id", Ticket.class)).containsExactly("game.id");
        }

        @Test
        void anEmbeddedValueNeedsUnderscore() {
            assertThat(violationsOf(ZipCodeCustomerRepository.class))
                    .containsExactly("ZipCodeCustomerRepository.findByAddressZipCode: \"AddressZipCode\" [one property"
                            + " per piece]: Customer has no property \"addressZipCode\"; Spring Data reads it as"
                            + " address.zipCode. Write it as Address_ZipCode.");
        }

        @Test
        void anEmbeddedIdNeedsUnderscore() {
            assertThat(violationsOf(EmbeddedIdRoomRepository.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation)
                            .startsWith("EmbeddedIdRoomRepository.findByMembersIdUserId: \"MembersIdUserId\"")
                            .endsWith("Spring Data reads it as members.id.userId. Write it as Members_Id_UserId."));
        }

        @Test
        void orderByPropertiesFollowTheSameRule() {
            assertThat(violationsOf(OrderedRoomRepository.class))
                    .containsExactly("OrderedRoomRepository.findByGame_IdOrderByIdAscGameHostNameDesc: \"GameHostName\""
                            + " [one property per piece]: Room has no property \"gameHostName\"; Spring Data reads it"
                            + " as game.host.name. Write it as Game_Host_Name.");
        }

        @Test
        void aPropertyNameWithASecondUpperCaseLetterIsLowerCasedAsSpringDataDoes() {
            assertThat(parsedPaths("findByQCodeAndURL", Coded.class)).containsExactly("qCode", "URL");
            assertThat(parsedPaths("findByAGame_Id", Coded.class)).containsExactly("aGame.id");
            assertThat(violationsOf(CodedRepository.class))
                    .containsExactly("CodedRepository.findByAGameId: \"AGameId\" [one property per piece]: Coded has no"
                            + " property \"aGameId\"; Spring Data reads it as aGame.id. Write it as AGame_Id.");
        }

        @Test
        void everySuggestedSpellingPassesAndKeepsThePathSpringDataReadsToday() {
            List<String> suggestions = new ArrayList<>();
            List<String> failures = new ArrayList<>();
            for (Class<?> repository : fixtureRepositories()) {
                Class<?> domainType =
                        AbstractRepositoryMetadata.getMetadata(repository).getDomainType();
                for (String violation : violationsOf(repository)) {
                    Matcher suggested = SUGGESTION.matcher(violation);
                    if (suggested.find()) {
                        String path = suggested.group(1);
                        String spelling = suggested.group(2);
                        suggestions.add(spelling);
                        Parse parse = parseAlone(spelling, domainType);
                        if (!path.equals(parse.path())) {
                            failures.add(spelling + " reads as " + parse + ", not " + path);
                        }
                        failures.addAll(expressionViolations(
                                repository.getSimpleName() + " suggests " + spelling, spelling, parse, domainType));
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
                    .containsExactly("findByGame_Id");
            assertThat(violationsOf(FragmentRoomRepository.class)).isEmpty();
        }

        @Test
        void queryAnnotatedAndBaseClassMethodsAreNotDerivedQueries() {
            assertThat(derivedQueries(IgnoredRoomRepository.class))
                    .extracting(Method::getName)
                    .containsExactly("findByGame_Id");
            assertThat(violationsOf(IgnoredRoomRepository.class)).isEmpty();
        }

        @Test
        void derivedQueriesOfAnApplicationBaseInterfaceAreCheckedForEachRepository() {
            assertThat(derivedQueries(RoomGameLinkedRepository.class))
                    .extracting(Method::getName)
                    .containsExactly("findByGameId");
            assertThat(violationsOf(TicketGameLinkedRepository.class)).isEmpty();
            assertThat(violationsOf(RoomGameLinkedRepository.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation)
                            .startsWith("RoomGameLinkedRepository.findByGameId: \"GameId\" [one property per piece]"));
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
        void aPathSpringDataResolvesDifferentlyFails() {
            assertThat(expressionViolations("X.findByGame_Id", "Game_Id", new Parse("game.title", null), Room.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation)
                            .startsWith("X.findByGame_Id: \"Game_Id\" [parser agrees]: Spring Data resolves it to"
                                    + " game.title, but its pieces name game.id on Room."));
        }

        @Test
        void aPartCountDifferentFromPartTreesIsReported() {
            assertThat(checkExpressions(
                            "X.findByGame_IdAndId",
                            List.of("Game_Id", "Id"),
                            List.of(new Parse("game.id", null)),
                            Room.class))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation).contains("update propertyExpressions()"));
        }
    }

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

    private static List<Class<?>> fixtureRepositories() {
        return Arrays.stream(RepositoryQueryNamingConventionsTest.class.getDeclaredClasses())
                .filter(type -> type.isInterface()
                        && Repository.class.isAssignableFrom(type)
                        && !type.isAnnotationPresent(NoRepositoryBean.class))
                .sorted(Comparator.comparing(Class::getName))
                .toList();
    }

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

    static List<String> violationsOf(Class<?> repository) {
        Class<?> domainType = AbstractRepositoryMetadata.getMetadata(repository).getDomainType();
        List<String> violations = new ArrayList<>();
        for (Method method : derivedQueries(repository)) {
            violations.addAll(methodViolations(
                    repository.getSimpleName() + "." + method.getName(), method.getName(), domainType));
        }
        return violations;
    }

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

    private static Parse parseAlone(String expression, Class<?> domainType) {
        try {
            return new Parse(PropertyPath.from(expression, domainType).toDotPath(), null);
        } catch (RuntimeException e) {
            return new Parse(null, e.getMessage());
        }
    }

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

    static List<String> expressionViolations(String label, String expression, Parse parse, Class<?> domainType) {
        String subject = label + ": \"" + expression + "\"";
        Pieces pieces = pieces(expression, domainType);
        if (pieces.problem() != null) {
            String instead = parse.path() != null
                    ? "Spring Data reads it as " + parse.path() + ". Write it as " + underscoreSpelling(parse.path())
                            + "."
                    : "Spring Data cannot read it either (" + parse.rejection() + "). Name a path that exists, with"
                            + " \"_\" at every step into a nested object and nowhere else.";
            return List.of(subject + " [one property per piece]: " + pieces.problem() + "; " + instead);
        }
        if (!pieces.path().equals(parse.path())) {
            String springData = parse.rejection() != null
                    ? "rejects it (" + parse.rejection() + ")"
                    : "resolves it to " + parse.path();
            return List.of(subject + " [parser agrees]: Spring Data " + springData + ", but its pieces name "
                    + pieces.path() + " on " + domainType.getSimpleName() + ". Spring Data has changed how it reads"
                    + " \"_\": find out how before renaming, and write the query with @Query meanwhile.");
        }
        return List.of();
    }

    private static Pieces pieces(String expression, Class<?> domainType) {
        TypeInformation<?> owner = TypeInformation.of(domainType);
        List<String> properties = new ArrayList<>();
        for (String piece : expression.split("_", -1)) {
            String name = propertyName(owner, piece);
            if (name == null) {
                return new Pieces(
                        "",
                        owner.getType().getSimpleName() + " has no property \"" + StringUtils.uncapitalize(piece)
                                + "\"");
            }
            properties.add(name);
            owner = owner.getRequiredProperty(name).getRequiredActualType();
        }
        return new Pieces(String.join(".", properties), null);
    }

    record Pieces(String path, @Nullable String problem) {}

    /** The property {@code piece} names on {@code owner}, looked up as {@code SimplePropertyPath} does. */
    private static @Nullable String propertyName(TypeInformation<?> owner, String piece) {
        for (String name : List.of(Introspector.decapitalize(piece), StringUtils.uncapitalize(piece))) {
            if (owner.getProperty(name) != null) {
                return name;
            }
        }
        return null;
    }

    private static String underscoreSpelling(String path) {
        return Arrays.stream(path.split("\\.")).map(StringUtils::capitalize).collect(Collectors.joining("_"));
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

    static class Ticket {
        Long id;
        String title;
        Game game;
        Long gameId;
    }

    static class Enrollment {
        Long id;
        Long leagueId;
        Long userId;
    }

    static class Address {
        String zipCode;
    }

    static class Customer {
        Long id;
        Address address;
    }

    static class Coded {
        Long id;
        String qCode;
        String URL;
        String uRL;
        Game aGame;
    }

    interface CamelCaseRoomRepository extends Repository<Room, Long> {

        List<Room> findByGameIdAndMembersUserId(Long gameId, Long userId);

        List<Room> findByGameHostId(Long hostId);
    }

    interface UnderscoreRoomRepository extends Repository<Room, Long> {

        List<Room> findByGame_IdAndMembers_User_Id(Long gameId, Long userId);

        List<Room> findByGame_Host_Id(Long hostId);
    }

    interface MixedRoomRepository extends Repository<Room, Long> {

        List<Room> findByGame_HostId(Long hostId);

        List<Room> findByMembers_UserId(Long userId);

        List<Room> findByMembersId_UserId(Long userId);
    }

    interface PlainEnrollmentRepository extends Repository<Enrollment, Long> {

        List<Enrollment> findByLeagueIdAndUserId(Long leagueId, Long userId);
    }

    interface UnderscoreEnrollmentRepository extends Repository<Enrollment, Long> {

        List<Enrollment> findByLeague_Id(Long leagueId);
    }

    interface BothTicketRepository extends Repository<Ticket, Long> {

        List<Ticket> findByGameId(Long gameId);

        List<Ticket> findByGame_Id(Long gameId);
    }

    interface ZipCodeCustomerRepository extends Repository<Customer, Long> {

        List<Customer> findByAddressZipCode(String zipCode);

        List<Customer> findByAddress_ZipCode(String zipCode);
    }

    interface CodedRepository extends Repository<Coded, Long> {

        List<Coded> findByQCodeAndURL(String qCode, String url);

        List<Coded> findByAGame_Id(Long gameId);

        List<Coded> findByAGameId(Long gameId);
    }

    interface EmbeddedIdRoomRepository extends Repository<Room, Long> {

        List<Room> findByMembersIdUserId(Long userId);

        List<Room> findByMembers_Id_UserId(Long userId);
    }

    interface OrderedRoomRepository extends Repository<Room, Long> {

        List<Room> findByGame_IdOrderByGame_Host_NameAscIdDesc(Long gameId);

        List<Room> findByGame_IdOrderByIdAscGameHostNameDesc(Long gameId);
    }

    interface RoomSearchFragment {

        List<Room> findByNoSuchProperty();
    }

    interface FragmentRoomRepository extends Repository<Room, Long>, RoomSearchFragment {

        List<Room> findByGame_Id(Long gameId);
    }

    interface IgnoredRoomRepository extends CrudRepository<Room, Long> {

        @Query("select r from Room r")
        List<Room> findByNoSuchProperty();

        @Override
        Optional<Room> findById(Long id);

        default List<Room> findByNothingElse() {
            return List.of();
        }

        List<Room> findByGame_Id(Long gameId);
    }

    @NoRepositoryBean
    interface GameLinkedRepository<T> extends Repository<T, Long> {

        List<T> findByGameId(Long gameId);
    }

    interface RoomGameLinkedRepository extends GameLinkedRepository<Room> {}

    interface TicketGameLinkedRepository extends GameLinkedRepository<Ticket> {}

    interface DoubleOrderByTicketRepository extends Repository<Ticket, Long> {

        List<Ticket> findByTitleOrderByIdOrderByTitle(String title);
    }
}
