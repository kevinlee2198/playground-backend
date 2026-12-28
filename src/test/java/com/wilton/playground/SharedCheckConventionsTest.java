package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("conventions")
class SharedCheckConventionsTest {

    private static final Path MAIN = Path.of("src/main/java");

    private static final String VALUE = "(?<![\\w.])(\\w+(?:\\(\\))?(?:\\.\\w+(?:\\(\\))?)*)";

    private static final String IS_NULL_OR = VALUE + "\\s*==\\s*null\\s*\\|\\|\\s*\\1\\s*\\.";

    private static final String IS_NOT_NULL_AND = VALUE + "\\s*!=\\s*null\\s*&&\\s*";

    private static final String ANONYMOUS_USER = "SecurityUtil(?:\\.getAnonymousUser\\(\\)|::getAnonymousUser)";

    private static final String ANONYMOUS_ID = "SecurityConstants\\.ANONYMOUS_USER_ID";

    private static final String CONSTANT = "(?:\"[^\"]*\"|-?\\d[\\w.]*|true|false"
            + "|(?:[A-Z]\\w*\\.)*[A-Z]\\w*(?:\\.(?:of|empty\\w*)\\(\\))?)(?![\\w.(])";

    private static final String NEVER_NULL = "(?:new\\s|" + CONSTANT + ")";

    private static final SharedCheck EMPTY = new SharedCheck(
            "CollectionUtils.isEmpty(x) for a collection or a map, StringUtils.hasLength(x) for a text"
                    + " (org.springframework.util)",
            IS_NULL_OR + "(?:isEmpty\\(\\)|(?:size|length)\\(\\)\\s*==\\s*0)",
            IS_NOT_NULL_AND + "(?:!\\s*\\1\\s*\\.isEmpty\\(\\)|\\1\\s*\\.(?:size|length)\\(\\)\\s*(?:>|!=)\\s*0)");

    private static final SharedCheck BLANK = new SharedCheck(
            "StringUtils.hasText(x) (org.springframework.util)",
            IS_NULL_OR + "(?:isBlank\\(\\)|(?:strip|trim)\\(\\)\\s*\\.isEmpty\\(\\))",
            IS_NOT_NULL_AND + "!\\s*\\1\\s*\\.(?:isBlank\\(\\)|(?:strip|trim)\\(\\)\\s*\\.isEmpty\\(\\))");

    private static final SharedCheck DEFAULT = new SharedCheck(
            "Objects.requireNonNullElse(x, fallback), or Objects.requireNonNullElseGet(x, () -> fallback) where the"
                    + " fallback is costly to make (java.util)",
            VALUE + "\\s*!=\\s*null\\s*\\?\\s*\\1\\s*:\\s*" + NEVER_NULL,
            VALUE + "\\s*==\\s*null\\s*\\?\\s*" + NEVER_NULL + "[^?:;]*:\\s*\\1(?=\\s*[;,)])",
            "if\\s*\\(" + VALUE + "\\s*==\\s*null\\)\\s*\\{\\s*\\1\\s*=\\s*" + CONSTANT + "\\s*;\\s*\\}(?!\\s*else)",
            "Optional\\s*\\.ofNullable\\(" + VALUE + "\\)\\s*\\.orElse\\(" + NEVER_NULL);

    private static final SharedCheck PERSON = new SharedCheck(
            "SecurityUtil.orAnonymous(principal) (com.wilton.playground.common.security)",
            VALUE + "\\s*!=\\s*null\\s*\\?\\s*\\1(?:\\s*:\\s*" + ANONYMOUS_USER + "|\\.id\\(\\)\\s*:\\s*" + ANONYMOUS_ID
                    + ")",
            VALUE + "\\s*==\\s*null\\s*\\?\\s*(?:" + ANONYMOUS_USER + "\\s*:\\s*\\1|" + ANONYMOUS_ID
                    + "\\s*:\\s*\\1\\.id\\(\\))(?=\\s*[;,)])",
            "if\\s*\\(" + VALUE + "\\s*==\\s*null\\)\\s*\\{\\s*\\1\\s*=\\s*" + ANONYMOUS_USER,
            "if\\s*\\(" + VALUE + "\\s*==\\s*null\\)\\s*\\{\\s*return\\s+" + ANONYMOUS_USER
                    + "\\s*;\\s*\\}\\s*return\\s+\\1\\s*;",
            "requireNonNullElse(?:Get)?\\([^,;]*,\\s*" + ANONYMOUS_USER,
            "ofNullable\\(" + VALUE + "\\)\\s*\\.orElse(?:Get)?\\(" + ANONYMOUS_USER);

    private static final SharedCheck REFUSAL = new SharedCheck(
            "SecurityUtil.logDenied(log, principal, kind, id, action, outcome) (com.wilton.playground.common.security)",
            "\\blog\\s*\\.\\w+\\(\\s*\"authz_denied");

    private static final SharedCheck CONTEXT_PRINCIPAL = new SharedCheck(
            "SecurityUtil.principalIn(context), or SecurityUtil.PRINCIPAL_CONTEXT_KEY where only the key is needed"
                    + " (com.wilton.playground.common.security)",
            "(?<!public static final String PRINCIPAL_CONTEXT_KEY = )\"principal\"");

    private static final List<SharedCheck> SHARED_CHECKS =
            List.of(EMPTY, BLANK, DEFAULT, PERSON, REFUSAL, CONTEXT_PRINCIPAL);

    @Test
    void aCheckWithASharedWayToWriteItIsNotWrittenByHand() throws IOException {
        List<Path> sources;
        try (Stream<Path> files = Files.walk(MAIN)) {
            sources = files.filter(file -> file.toString().endsWith(".java")).toList();
        }

        List<String> violations = new ArrayList<>();
        for (Path source : sources) {
            violations.addAll(violationsIn(MAIN.relativize(source).toString(), Files.readString(source)));
        }

        assertThat(sources).as("source files under %s", MAIN).isNotEmpty();
        assertThat(violations)
                .as("These checks are written by hand, but the code base has one shared way to write each: use the"
                        + " call that its line names")
                .isEmpty();
    }

    @Nested
    class Guard {

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "if (ids == null || ids.isEmpty()) {",
                    "if (ids == null || ids.size() == 0) {",
                    "boolean any = ids != null && !ids.isEmpty();",
                    "boolean any = ids != null && ids.size() > 0;",
                    "if (request.getStatuses() != null && !request.getStatuses().isEmpty()) {",
                    ".filter(t -> request.teamIds() == null\n        || request.teamIds().isEmpty()\n        || last)"
                })
        void aNullOrEmptyCheckByHandNamesTheHelpers(String source) {
            assertNamesOnly(EMPTY, source);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "if (name == null || name.isBlank()) {",
                    "if (name == null || name.trim().isEmpty()) {",
                    "return token != null && !token.isBlank();",
                    "return token != null && !token.strip().isEmpty();"
                })
        void aNullOrBlankCheckByHandNamesTheHelper(String source) {
            assertNamesOnly(BLANK, source);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "int limit = first == null ? DEFAULT_FIRST : first;",
                    "String path = uri.getPath() != null ? uri.getPath() : \"\";",
                    "Role role = input.role() == null\n        ? Role.MEMBER\n        : input.role();",
                    "return ids != null ? ids : List.of();",
                    "return ids != null ? ids : new ArrayList<>();",
                    "if (visibility == null) {\n    visibility = GameVisibility.PUBLIC;\n}",
                    "if (input == null) {\n    input = Filter.empty();\n}",
                    "return Optional.ofNullable(role).orElse(Role.MEMBER);",
                    "return userId != null ? userId : SecurityConstants.ANONYMOUS_USER_ID;"
                })
        void aNullDefaultByHandNamesTheMethod(String source) {
            assertNamesOnly(DEFAULT, source);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "return principal != null ? principal : SecurityUtil.getAnonymousUser();",
                    "build(principal == null ? SecurityUtil.getAnonymousUser() : principal);",
                    "viewer = Objects.requireNonNullElse(principal, SecurityUtil.getAnonymousUser());",
                    "viewer = Objects.requireNonNullElseGet(principal, SecurityUtil::getAnonymousUser);",
                    "viewer = Optional.ofNullable(principal).orElseGet(SecurityUtil::getAnonymousUser);",
                    "if (principal == null) {\n    principal = SecurityUtil.getAnonymousUser();\n}",
                    "if (principal == null) {\n    return SecurityUtil.getAnonymousUser();\n}\nreturn principal;",
                    "Long id = principal != null ? principal.id() : SecurityConstants.ANONYMOUS_USER_ID;"
                })
        void aMissingPersonByHandNamesTheMethod(String source) {
            assertNamesOnly(PERSON, source);
        }

        @Test
        void aRefusalLoggedByHandNamesTheMethod() {
            assertNamesOnly(
                    REFUSAL, "log.warn(\n        \"authz_denied principalId={} kind={}\", principal.id(), kind);");
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "private static final String PRINCIPAL_CONTEXT_KEY = \"principal\";",
                    "environment.<GraphQLContext>getContext().get(\"principal\")"
                })
        void aPrincipalKeyByHandNamesTheMethod(String source) {
            assertNamesOnly(CONTEXT_PRINCIPAL, source);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "return id == null ? null : id.toString();",
                    "return game != null ? toDto(game) : null;",
                    "return byDay == null ? Set.of() : Set.copyOf(byDay);",
                    "return search == null ? \"\" : search.strip();",
                    "return name == null ? \"\" : name + \" \";",
                    "return claim != null ? claim : stored;",
                    "return claim != null ? claim : Claims.lookup(key);",
                    "if (userId == null || gameIds.isEmpty()) {",
                    "if (rule.maxTeamSize() != null && !newcomers.isEmpty()) {",
                    "if (id == null || id.length() > 4) {",
                    "if (twoPointers == null) {\n    twoPointers = new GenericShotGroup();\n}",
                    "if (name == null) {\n    name = DEFAULT_NAME;\n} else {\n    name = name.strip();\n}",
                    "return Objects.requireNonNullElse(userId, SecurityConstants.ANONYMOUS_USER_ID);",
                    "return reader(token).orElseGet(SecurityUtil::getAnonymousUser);",
                    "if (token == null) {\n    return SecurityUtil.getAnonymousUser();\n}\nreturn reader(token);",
                    "return verified ? reader(token) : SecurityUtil.getAnonymousUser();",
                    "putPrincipalInContext(request, SecurityUtil.getAnonymousUser());"
                })
        void ordinaryMappingAndOtherQuestionsAboutNullPass(String source) {
            assertThat(violationsIn("Example.java", source)).isEmpty();
        }

        @Test
        void aViolationSaysWhereItIs() {
            assertThat(violationsIn("Example.java", "class Example {\n\n    boolean b = a == null || a.isBlank();\n}"))
                    .containsExactly("Example.java:3: \"a == null || a.isBlank()\" is written by hand. Write it with "
                            + BLANK.sharedWay() + ".");
        }

        private static void assertNamesOnly(SharedCheck check, String source) {
            assertThat(violationsIn("Example.java", source))
                    .singleElement()
                    .satisfies(violation -> assertThat(violation).endsWith("Write it with " + check.sharedWay() + "."));
        }
    }

    private static List<String> violationsIn(String file, String source) {
        List<String> violations = new ArrayList<>();
        for (SharedCheck check : SHARED_CHECKS) {
            for (Pattern handWritten : check.handWritten()) {
                Matcher found = handWritten.matcher(source);
                while (found.find()) {
                    int line = source.substring(0, found.start()).split("\n", -1).length;
                    violations.add("%s:%d: \"%s\" is written by hand. Write it with %s."
                            .formatted(file, line, found.group().replaceAll("\\s+", " "), check.sharedWay()));
                }
            }
        }
        return violations;
    }

    private record SharedCheck(String sharedWay, List<Pattern> handWritten) {

        SharedCheck(String sharedWay, String... handWritten) {
            this(sharedWay, Stream.of(handWritten).map(Pattern::compile).toList());
        }
    }
}
