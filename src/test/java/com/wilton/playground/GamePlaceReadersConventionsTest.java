package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GamePlaceRow;
import com.wilton.playground.core.repository.GameRepository;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("conventions")
class GamePlaceReadersConventionsTest {

    private static final Pattern READS_THE_PLACE_OF_A_GAME = Pattern.compile(
            "\\bplace_(name|street|city|state|postal_code|country|geo)\\b|\\bvenue_id\\b|\\bg\\.court\\b"
                    + "|\\.(place|court)\\b(?=.*\\b[Gg]ame\\b)|\\b[Gg]ame\\b(?=.*\\.(place|court)\\b)",
            Pattern.DOTALL);

    private static final Set<String> WRITE_THE_PLACE = Set.of("GameCommandsImpl", "GameMover", "GameServiceImpl");

    private static final String KNOWS_WHO_MAY_SEE_IT = "GamePlacesImpl";

    private static final String MAPS_THE_COLUMNS = "Place";

    private static final String HOLDS_THE_QUERY_OF_GAME_PLACES = "GameRepository";

    private static final String SEARCHES_NEAR_A_POINT_BY_THE_SAME_RULE = "NearbyGames";

    private static final String SEARCHES_THE_PLACES_OF_THE_VIEWERS_OWN_GAMES = "KnownPlaces";

    private static final String FINDS_GAMES_BY_A_VENUE_WHICH_STAYS_VISIBLE = "GamesAtVenues";

    private static final String THE_RIGHT_WAY = "These read a game's place without asking who may see it. Once a game"
            + " is over, only the people in it may see more of its place than the city. Ask"
            + " com.wilton.playground.core.service.GamePlaces, which knows this rule, and do not add the class here";

    @Test
    void onlyGamePlacesReadsThePlaceOfAGame() {
        assertThat(callersOf(Game.class, "getPlace"))
                .as(THE_RIGHT_WAY)
                .containsExactlyInAnyOrderElementsOf(WRITE_THE_PLACE);
        assertThat(callersOf(GamePlaceRow.class, "getPlace")).as(THE_RIGHT_WAY).containsExactly(KNOWS_WHO_MAY_SEE_IT);
        assertThat(callersOf(GameRepository.class, "findPlaceRowsByIdIn"))
                .as(THE_RIGHT_WAY)
                .containsExactly(KNOWS_WHO_MAY_SEE_IT);
    }

    @Test
    void onlyGamePlacesAndTheSearchesHaveATextThatReadsThePlaceOfAGame() {
        assertThat(MainClasses.ALL.stream()
                        .filter(type -> MainClasses.constantTextsOf(type)
                                .anyMatch(text ->
                                        READS_THE_PLACE_OF_A_GAME.matcher(text).find()))
                        .map(JavaClass::getSimpleName))
                .as("SQL or JPQL texts: " + THE_RIGHT_WAY)
                .containsExactlyInAnyOrder(
                        MAPS_THE_COLUMNS,
                        HOLDS_THE_QUERY_OF_GAME_PLACES,
                        SEARCHES_NEAR_A_POINT_BY_THE_SAME_RULE,
                        SEARCHES_THE_PLACES_OF_THE_VIEWERS_OWN_GAMES,
                        FINDS_GAMES_BY_A_VENUE_WHICH_STAYS_VISIBLE);
    }

    private static Set<String> callersOf(Class<?> owner, String method) {
        return MainClasses.ALL.stream()
                .flatMap(MainClasses::callsAndReferencesFrom)
                .filter(call -> call.getTargetOwner().isEquivalentTo(owner)
                        && call.getName().equals(method))
                .map(call -> MainClasses.topLevelNameOf(call.getOriginOwner()))
                .collect(Collectors.toSet());
    }
}
