package com.wilton.playground.common.security.queryplan;

public sealed interface SqlAttributeMapping {
    record ColumnMapping(String columnExpression) implements SqlAttributeMapping {}

    record SqlFragmentMapping(SqlFragmentFactory factory) implements SqlAttributeMapping {}
}
