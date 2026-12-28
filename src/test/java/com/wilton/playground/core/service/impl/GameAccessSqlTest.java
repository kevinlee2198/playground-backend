package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.security.queryplan.SqlAttributeMapping;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlFragmentFactory;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GameAccessSqlTest {

    private static final String LINK_ACCESS = "request.resource.attr.link_access";

    @Test
    void linkAccess_isTrueOnlyWithEveryLink() {
        assertThat(linkAccessIn(GameAccessSql.ATTRIBUTES_WITH_EVERY_LINK).create("eq", true, "p0"))
                .isEqualTo(new SqlFragment("TRUE", Map.of()));
        assertThat(linkAccessIn(GameAccessSql.ATTRIBUTES).create("eq", true, "p0"))
                .isEqualTo(new SqlFragment("FALSE", Map.of()));
    }

    @Test
    void bothMaps_readTheOrigin_andRefuseAnyOtherQuestionAboutTheLink() {
        for (Map<String, SqlAttributeMapping> attributes :
                List.of(GameAccessSql.ATTRIBUTES, GameAccessSql.ATTRIBUTES_WITH_EVERY_LINK)) {
            assertThat(attributes.get("request.resource.attr.game_origin"))
                    .isEqualTo(new SqlAttributeMapping.ColumnMapping("g.origin"));
            SqlFragmentFactory linkAccess = linkAccessIn(attributes);
            assertThatThrownBy(() -> linkAccess.create("ne", true, "p0")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> linkAccess.create("eq", false, "p0")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static SqlFragmentFactory linkAccessIn(Map<String, SqlAttributeMapping> attributes) {
        return ((SqlAttributeMapping.SqlFragmentMapping) attributes.get(LINK_ACCESS)).factory();
    }
}
