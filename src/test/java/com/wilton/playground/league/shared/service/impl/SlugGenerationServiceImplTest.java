package com.wilton.playground.league.shared.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.league.exception.SlugUnavailableException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import com.wilton.playground.league.shared.service.SlugGenerationService.SlugAvailabilityChecker;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.MockitoAnnotations;

class SlugGenerationServiceImplTest {

    private SlugGenerationService service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new SlugGenerationServiceImpl();
    }

    /** Checker that treats every slug as available. */
    private static SlugAvailabilityChecker allAvailable() {
        return s -> true;
    }

    /** Checker backed by a set of "taken" slugs — available iff not in the set. */
    private static SlugAvailabilityChecker taken(Set<String> takenSlugs) {
        return s -> !takenSlugs.contains(s);
    }

    // -------------------------------------------------------------------------
    // Slugify rules
    // -------------------------------------------------------------------------

    @Nested
    class SlugifyRules {

        @Test
        void simpleName_lowercasedAndHyphenated() {
            String slug = service.generateSlug("League of Legends", OwnerType.LEAGUE, allAvailable());

            assertThat(slug).isEqualTo("league-of-legends");
        }

        @Test
        void specialCharacters_strippedAndCollapsed() {
            String slug = service.generateSlug("Special!!Chars@@", OwnerType.LEAGUE, allAvailable());

            assertThat(slug).isEqualTo("special-chars");
        }

        @Test
        void leadingTrailingAndRepeatedHyphens_collapsedAndTrimmed() {
            String slug = service.generateSlug("---Hello---World---", OwnerType.GROUP, allAvailable());

            assertThat(slug).isEqualTo("hello-world");
        }

        @Test
        void unicodeAccents_normalizedAndStripped() {
            // NFKD normalization strips combining marks → "Crème Brûlée" → "creme-brulee".
            String slug = service.generateSlug("Crème Brûlée", OwnerType.LEAGUE, allAvailable());

            assertThat(slug).isEqualTo("creme-brulee");
        }

        @Test
        void nonLatinCharacters_stripped() {
            // Non-Latin scripts (no combining-mark decomposition) are removed entirely; the
            // latin-only remainder wins.
            String slug = service.generateSlug("東京 Tokyo FC", OwnerType.LEAGUE, allAvailable());

            assertThat(slug).isEqualTo("tokyo-fc");
        }

        @Test
        void emptyAfterSlugify_throwsSlugUnavailableException() {
            assertThatThrownBy(() -> service.generateSlug("!!!@@@###", OwnerType.LEAGUE, allAvailable()))
                    .isInstanceOf(SlugUnavailableException.class);
        }

        @Test
        void nullInput_throwsSlugUnavailableException() {
            assertThatThrownBy(() -> service.generateSlug(null, OwnerType.LEAGUE, allAvailable()))
                    .isInstanceOf(SlugUnavailableException.class);
        }

        @Test
        void longName_truncatedToMaxLength() {
            // Build a 200-char alphanumeric name — the slug should be truncated.
            String longName = "a".repeat(200);

            String slug = service.generateSlug(longName, OwnerType.LEAGUE, allAvailable());

            assertThat(slug.length()).isLessThanOrEqualTo(60);
            assertThat(slug).matches("a+");
        }
    }

    // -------------------------------------------------------------------------
    // Reserved words
    // -------------------------------------------------------------------------

    @Nested
    class ReservedWords {

        @Test
        void admin_skipsBareFormAndStartsAtSuffix2() {
            String slug = service.generateSlug("admin", OwnerType.LEAGUE, allAvailable());

            assertThat(slug).isEqualTo("admin-2");
        }

        @Test
        void api_skipsBareFormEvenWhenAvailable() {
            String slug = service.generateSlug("API", OwnerType.GROUP, allAvailable());

            assertThat(slug).isEqualTo("api-2");
        }

        @Test
        void login_notReserved_returnsBareForm() {
            // "login" is NOT in the reserved set per requirements §10 — must be returned as-is.
            String slug = service.generateSlug("login", OwnerType.LEAGUE, allAvailable());

            assertThat(slug).isEqualTo("login");
        }

        @Test
        void allRequirementReservedWords_skipBareForm() {
            String[] reserved = {
                "admin", "api", "new", "org", "league", "group", "settings", "health", "graphql", "ical"
            };
            for (String word : reserved) {
                String slug = service.generateSlug(word, OwnerType.LEAGUE, allAvailable());
                assertThat(slug)
                        .as("reserved word '%s' must fall through to -2", word)
                        .isEqualTo(word + "-2");
            }
        }

        @Test
        void reservedWord_withBaseAndSuffix2Taken_returns3() {
            Set<String> takenSlugs = new HashSet<>();
            takenSlugs.add("admin-2");

            String slug = service.generateSlug("admin", OwnerType.LEAGUE, taken(takenSlugs));

            assertThat(slug).isEqualTo("admin-3");
        }
    }

    // -------------------------------------------------------------------------
    // Collision fallthrough
    // -------------------------------------------------------------------------

    @Nested
    class CollisionFallthrough {

        @Test
        void baseTaken_returnsSuffix2() {
            Set<String> takenSlugs = new HashSet<>();
            takenSlugs.add("my-league");

            String slug = service.generateSlug("My League", OwnerType.LEAGUE, taken(takenSlugs));

            assertThat(slug).isEqualTo("my-league-2");
        }

        @Test
        void baseAndSuffix2Taken_returnsSuffix3() {
            Set<String> takenSlugs = new HashSet<>();
            takenSlugs.add("my-league");
            takenSlugs.add("my-league-2");

            String slug = service.generateSlug("My League", OwnerType.LEAGUE, taken(takenSlugs));

            assertThat(slug).isEqualTo("my-league-3");
        }

        @Test
        void collisionUpTo98_returns99() {
            Set<String> takenSlugs = new HashSet<>();
            takenSlugs.add("my-league");
            for (int i = 2; i <= 98; i++) {
                takenSlugs.add("my-league-" + i);
            }

            String slug = service.generateSlug("My League", OwnerType.LEAGUE, taken(takenSlugs));

            assertThat(slug).isEqualTo("my-league-99");
        }
    }

    // -------------------------------------------------------------------------
    // Exhaustion
    // -------------------------------------------------------------------------

    @Nested
    class Exhaustion {

        @Test
        void allSuffixesTaken_throwsSlugUnavailableException() {
            Set<String> takenSlugs = new HashSet<>();
            takenSlugs.add("my-league");
            for (int i = 2; i <= 99; i++) {
                takenSlugs.add("my-league-" + i);
            }

            assertThatThrownBy(() -> service.generateSlug("My League", OwnerType.LEAGUE, taken(takenSlugs)))
                    .isInstanceOf(SlugUnavailableException.class);
        }

        @Test
        void reservedWord_allSuffixesTaken_throwsSlugUnavailableException() {
            Set<String> takenSlugs = new HashSet<>();
            for (int i = 2; i <= 99; i++) {
                takenSlugs.add("admin-" + i);
            }

            assertThatThrownBy(() -> service.generateSlug("admin", OwnerType.LEAGUE, taken(takenSlugs)))
                    .isInstanceOf(SlugUnavailableException.class);
        }
    }

    // -------------------------------------------------------------------------
    // OwnerType independence
    // -------------------------------------------------------------------------

    @Nested
    class OwnerTypeIndependence {

        @Test
        void leagueAndGroup_produceIdenticalSlugsForSameInput() {
            SlugAvailabilityChecker checker = allAvailable();

            String leagueSlug = service.generateSlug("Summer Showdown", OwnerType.LEAGUE, checker);
            String groupSlug = service.generateSlug("Summer Showdown", OwnerType.GROUP, checker);

            assertThat(leagueSlug).isEqualTo(groupSlug).isEqualTo("summer-showdown");
        }

        @Test
        void leagueAndGroup_identicalReservedWordBehavior() {
            SlugAvailabilityChecker checker = allAvailable();

            String leagueSlug = service.generateSlug("admin", OwnerType.LEAGUE, checker);
            String groupSlug = service.generateSlug("admin", OwnerType.GROUP, checker);

            assertThat(leagueSlug).isEqualTo(groupSlug).isEqualTo("admin-2");
        }

        @Test
        void leagueAndGroup_identicalCollisionBehavior() {
            Set<String> takenSlugs = new HashSet<>();
            takenSlugs.add("my-league");
            takenSlugs.add("my-league-2");

            String leagueSlug = service.generateSlug("My League", OwnerType.LEAGUE, taken(takenSlugs));
            String groupSlug = service.generateSlug("My League", OwnerType.GROUP, taken(takenSlugs));

            assertThat(leagueSlug).isEqualTo(groupSlug).isEqualTo("my-league-3");
        }
    }
}
