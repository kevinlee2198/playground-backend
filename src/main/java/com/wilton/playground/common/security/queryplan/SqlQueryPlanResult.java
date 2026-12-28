package com.wilton.playground.common.security.queryplan;

import java.util.Map;

public sealed interface SqlQueryPlanResult {

    /** This result as one condition, which is TRUE or FALSE when it does not depend on the row. */
    default SqlFragment condition() {
        return switch (this) {
            case AlwaysAllowed _ -> new SqlFragment("TRUE", Map.of());
            case AlwaysDenied _ -> new SqlFragment("FALSE", Map.of());
            case Conditional(String sql, Map<String, Object> parameters) -> new SqlFragment(sql, parameters);
        };
    }

    record AlwaysAllowed() implements SqlQueryPlanResult {}

    record AlwaysDenied() implements SqlQueryPlanResult {}

    record Conditional(String sql, Map<String, Object> parameters) implements SqlQueryPlanResult {}
}
