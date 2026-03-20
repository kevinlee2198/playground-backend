package com.wilton.playground.common.security.queryplan;

@FunctionalInterface
public interface SqlFragmentFactory {
    SqlFragment create(String operator, Object value, String paramPrefix);
}
