package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("conventions")
class ConventionsTagTest {

    private static final Pattern HOLDS_A_CONVENTION_BY_NAME = Pattern.compile("(Conventions|Schema)Test\\.java$");

    private static final Pattern READS_THE_SCHEMA_THE_POLICIES_OR_THE_MIGRATION = Pattern.compile(
            "\\.graphqls|graphQlSource\\.schema\\(\\)|cerbos/policies|db/migration|pg_(constraint|index|class)");

    private static final Pattern IS_A_TEST = Pattern.compile("@(Parameterized)?Test\\b");

    private static final String TAG = "@Tag(\"conventions\")";

    @Test
    void everyTestThatHoldsAConvention_hasTheTag() throws IOException {
        List<Path> holdingAConvention;
        try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
            holdingAConvention = files.filter(file -> file.toString().endsWith(".java"))
                    .filter(ConventionsTagTest::holdsAConvention)
                    .toList();
        }

        assertThat(holdingAConvention).isNotEmpty();
        assertThat(holdingAConvention)
                .filteredOn(file -> !contentOf(file).contains(TAG))
                .as(
                        "Put %s on the class, or on the nested class or method that holds the convention,"
                                + " so that ./gradlew conventionsTest runs it",
                        TAG)
                .isEmpty();
    }

    private static boolean holdsAConvention(Path file) {
        String content = contentOf(file);
        return IS_A_TEST.matcher(content).find()
                && (HOLDS_A_CONVENTION_BY_NAME.matcher(file.toString()).find()
                        || READS_THE_SCHEMA_THE_POLICIES_OR_THE_MIGRATION
                                .matcher(content)
                                .find());
    }

    private static String contentOf(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
