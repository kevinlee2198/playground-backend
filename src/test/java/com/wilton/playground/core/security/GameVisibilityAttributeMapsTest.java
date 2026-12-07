package com.wilton.playground.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.PredicateFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameVisibilityAttributeMapsTest {

    private static final String LINK_ACCESS = "request.resource.attr.link_access";
    private static final String GAME_ORIGIN = "request.resource.attr.game_origin";

    private static final String[] EXPECTED_KEYS = {
        "request.resource.attr.game_visibility",
        "request.resource.attr.game_owner_id",
        "request.resource.attr.game_editor_ids",
        "request.resource.attr.game_participant_ids",
        "request.resource.attr.game_pending_invitee_ids",
        "request.resource.attr.game_accepted_invitee_ids",
        "request.resource.attr.game_group_id",
        "request.resource.attr.game_league_id",
        GAME_ORIGIN,
        LINK_ACCESS
    };

    @Nested
    class ForGameRoot {

        private final Map<String, AttributeMapping<Game>> map =
                GameVisibilityAttributeMaps.forJpa(root -> root, Set.of());

        @Test
        void containsAllAttributeMappings() {
            assertThat(map).containsOnlyKeys(EXPECTED_KEYS);
        }

        @Test
        void visibilityMapping_isPathMapping() {
            assertThat(map.get("request.resource.attr.game_visibility"))
                    .isInstanceOf(AttributeMapping.PathMapping.class);
        }

        @Test
        void groupMapping_isPredicateMapping_convertingCerbosStringIdsToLongs() {
            assertThat(map.get("request.resource.attr.game_group_id"))
                    .isInstanceOf(AttributeMapping.PredicateMapping.class);
        }

        @Test
        void leagueMapping_isPredicateMapping() {
            assertThat(map.get("request.resource.attr.game_league_id"))
                    .isInstanceOf(AttributeMapping.PredicateMapping.class);
        }

        @Test
        void ownerMapping_isPredicateMapping() {
            assertThat(map.get("request.resource.attr.game_owner_id"))
                    .isInstanceOf(AttributeMapping.PredicateMapping.class);
        }
    }

    @Nested
    class ForStatisticRoot {

        private final Map<String, AttributeMapping<GameMember>> map =
                GameVisibilityAttributeMaps.forJpa(root -> root.get("game"), Set.of());

        @Test
        void containsAllAttributeMappings() {
            assertThat(map).containsOnlyKeys(EXPECTED_KEYS);
        }

        @Test
        void visibilityMapping_isPathMapping() {
            assertThat(map.get("request.resource.attr.game_visibility"))
                    .isInstanceOf(AttributeMapping.PathMapping.class);
        }
    }

    @Nested
    class LinkAndOrigin {

        @SuppressWarnings("unchecked")
        private final Root<Game> root = mock(Root.class);

        private final CriteriaBuilder cb = mock(CriteriaBuilder.class);

        @Test
        void linkAccess_emptyGrant_isFalse_nonEmpty_isIdIn() {
            Predicate nothing = mock(Predicate.class);
            Predicate idIn = mock(Predicate.class);
            @SuppressWarnings("unchecked")
            Path<Object> idPath = mock(Path.class);
            Set<Long> grant = Set.of(7L, 8L);
            when(cb.disjunction()).thenReturn(nothing);
            when(root.get("id")).thenReturn(idPath);
            when(idPath.in(grant)).thenReturn(idIn);

            assertThat(linkAccess(Set.of()).create(cb, root, "eq", true)).isSameAs(nothing);
            assertThat(linkAccess(grant).create(cb, root, "eq", true)).isSameAs(idIn);
        }

        @Test
        void linkAccess_anyOperatorButEqTrue_throws() {
            @SuppressWarnings("unchecked")
            Path<Object> idPath = mock(Path.class);
            when(root.get("id")).thenReturn(idPath);
            when(cb.disjunction()).thenReturn(mock(Predicate.class));

            for (Set<Long> grant : List.of(Set.<Long>of(), Set.of(7L))) {
                assertThatThrownBy(() -> linkAccess(grant).create(cb, root, "ne", true))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> linkAccess(grant).create(cb, root, "eq", false))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> linkAccess(grant).create(cb, root, "in", true))
                        .isInstanceOf(IllegalArgumentException.class);
            }
        }

        @Test
        void gameOrigin_mapsToTheOriginPath() {
            @SuppressWarnings("unchecked")
            Path<Object> originPath = mock(Path.class);
            when(root.get("origin")).thenReturn(originPath);

            AttributeMapping<Game> mapping = GameVisibilityAttributeMaps.<Game>forJpa(root -> root, Set.of())
                    .get(GAME_ORIGIN);

            assertThat(mapping).isInstanceOf(AttributeMapping.PathMapping.class);
            assertThat(((AttributeMapping.PathMapping<Game>) mapping)
                            .pathExtractor()
                            .apply(root))
                    .isSameAs(originPath);
        }

        private PredicateFactory<Game> linkAccess(Set<Long> grant) {
            AttributeMapping<Game> mapping = GameVisibilityAttributeMaps.<Game>forJpa(root -> root, grant)
                    .get(LINK_ACCESS);
            assertThat(mapping).isInstanceOf(AttributeMapping.PredicateMapping.class);
            return ((AttributeMapping.PredicateMapping<Game>) mapping).factory();
        }
    }
}
