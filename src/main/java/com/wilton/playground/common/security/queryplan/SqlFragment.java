package com.wilton.playground.common.security.queryplan;

import java.util.Map;

public record SqlFragment(String sql, Map<String, Object> parameters) {

    /**
     * Converts a Cerbos plan value to Long for use in native SQL parameters that compare
     * against BIGINT columns. Cerbos transmits {@code request.principal.id} as a protobuf
     * STRING_VALUE, so the value arrives as a Java String even though it represents a numeric ID.
     */
    public static Long toLong(Object val) {
        if (val instanceof Long l) {
            return l;
        }
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val instanceof String s) {
            return Long.parseLong(s);
        }
        throw new IllegalArgumentException("Cannot convert Cerbos plan value to Long: " + val);
    }
}
