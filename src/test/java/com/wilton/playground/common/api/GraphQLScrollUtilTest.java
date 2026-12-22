package com.wilton.playground.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.graphql.data.query.ScrollSubrange;

class GraphQLScrollUtilTest {

    private static final Map<String, Object> KEYS = Map.of("id", 7L);

    @Nested
    class DefaultKeysetPosition {

        @Test
        void forwardWithoutPosition_startsAtTheBeginning() {
            ScrollSubrange subrange = ScrollSubrange.create(null, 5, true);

            assertThat(GraphQLScrollUtil.defaultKeysetPosition(subrange)).isEqualTo(ScrollPosition.keyset());
        }

        @Test
        void backwardWithoutPosition_startsAtTheEnd() {
            ScrollSubrange subrange = ScrollSubrange.create(null, 5, false);

            assertThat(GraphQLScrollUtil.defaultKeysetPosition(subrange))
                    .isEqualTo(ScrollPosition.keyset().backward());
        }

        @Test
        void forwardWithPosition_keepsIt() {
            ScrollSubrange subrange = ScrollSubrange.create(ScrollPosition.forward(KEYS), 5, true);

            assertThat(GraphQLScrollUtil.defaultKeysetPosition(subrange)).isEqualTo(ScrollPosition.forward(KEYS));
        }

        @Test
        void backwardWithPosition_keepsIt() {
            ScrollSubrange subrange = ScrollSubrange.create(ScrollPosition.forward(KEYS), 5, false);

            assertThat(GraphQLScrollUtil.defaultKeysetPosition(subrange)).isEqualTo(ScrollPosition.backward(KEYS));
        }
    }
}
