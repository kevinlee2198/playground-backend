package com.wilton.playground.common.security.queryplan;

import java.util.Map;

public sealed interface SqlQueryPlanResult {
    record AlwaysAllowed() implements SqlQueryPlanResult {}

    record AlwaysDenied() implements SqlQueryPlanResult {}

    record Conditional(String sql, Map<String, Object> parameters) implements SqlQueryPlanResult {}
}
