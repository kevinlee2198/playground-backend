package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GamePlaceRow;
import com.wilton.playground.core.repository.GameRepository;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.Utf8Entry;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("conventions")
class GamePlaceReadersConventionsTest {

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.wilton.playground");

    private static final Pattern READS_THE_PLACE_OF_A_GAME = Pattern.compile(
            "\\bplace_(name|street|city|state|postal_code|country|geo)\\b|\\bg\\.court\\b"
                    + "|\\.(place|court)\\b(?=.*\\bGame\\b)|\\bGame\\b(?=.*\\.(place|court)\\b)",
            Pattern.DOTALL);

    private static final Set<String> WRITE_THE_PLACE = Set.of("GameCommandsImpl", "GameMover", "GameServiceImpl");

    private static final String THE_RIGHT_WAY = " Once a game is over, only the people in it may see more of its place"
            + " than the city. Ask com.wilton.playground.core.service.GamePlaces, which knows this rule, and do not add"
            + " the class here";

    @Test
    void onlyGamePlacesReadsThePlaceOfAGame() {
        assertThat(callersOf(Game.class, "getPlace"))
                .as("These read a game's place without asking who may see it." + THE_RIGHT_WAY)
                .containsExactlyInAnyOrderElementsOf(WRITE_THE_PLACE);
        assertThat(callersOf(GamePlaceRow.class, "getPlace"))
                .as("These read a game's place without asking who may see it." + THE_RIGHT_WAY)
                .containsExactly("GamePlacesImpl");
        assertThat(callersOf(GameRepository.class, "findPlaceRowsByIdIn"))
                .as("These read a game's place without asking who may see it." + THE_RIGHT_WAY)
                .containsExactly("GamePlacesImpl");
    }

    @Test
    void onlyGamePlacesAndTheSearchNearAPointHaveATextThatReadsThePlaceOfAGame() {
        assertThat(MAIN.stream()
                        .filter(type -> textsOf(type)
                                .anyMatch(text ->
                                        READS_THE_PLACE_OF_A_GAME.matcher(text).find()))
                        .map(JavaClass::getSimpleName))
                .as("These SQL or JPQL texts read a game's place without asking who may see it." + THE_RIGHT_WAY)
                .containsExactlyInAnyOrder("Place", "GameRepository", "NearbyGames");
    }

    private static Set<String> callersOf(Class<?> owner, String method) {
        return MAIN.stream()
                .<JavaCodeUnitAccess<?>>flatMap(type -> Stream.concat(
                        type.getCodeUnitCallsFromSelf().stream(), type.getCodeUnitReferencesFromSelf().stream()))
                .filter(call -> call.getTargetOwner().isEquivalentTo(owner)
                        && call.getName().equals(method))
                .map(call -> topLevelNameOf(call.getOriginOwner()))
                .collect(Collectors.toSet());
    }

    private static Stream<String> textsOf(JavaClass type) {
        try (InputStream classFile =
                type.getSource().orElseThrow().getUri().toURL().openStream()) {
            return StreamSupport.stream(
                            ClassFile.of()
                                    .parse(classFile.readAllBytes())
                                    .constantPool()
                                    .spliterator(),
                            false)
                    .filter(Utf8Entry.class::isInstance)
                    .map(entry -> ((Utf8Entry) entry).stringValue());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String topLevelNameOf(JavaClass type) {
        return type.getName().substring(type.getPackageName().length() + 1).split("\\$")[0];
    }
}
