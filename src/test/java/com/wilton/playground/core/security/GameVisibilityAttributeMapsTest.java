package com.wilton.playground.core.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameVisibilityAttributeMapsTest {

    private static final String[] EXPECTED_KEYS = {
        "request.resource.attr.game_visibility",
        "request.resource.attr.game_owner_id",
        "request.resource.attr.game_editor_ids",
        "request.resource.attr.game_participant_ids",
        "request.resource.attr.game_pending_invitee_ids",
        "request.resource.attr.game_accepted_invitee_ids",
        "request.resource.attr.game_group_id",
        "request.resource.attr.game_league_id"
    };

    @Nested
    class ForGameRoot {

        private final Map<String, AttributeMapping<Game>> map = GameVisibilityAttributeMaps.forJpa(root -> root);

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
                GameVisibilityAttributeMaps.forJpa(root -> root.get("game"));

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
}
