package com.wilton.playground.common.security.queryplan;

import java.util.Map;

public record SqlFragment(String sql, Map<String, Object> parameters) {}
