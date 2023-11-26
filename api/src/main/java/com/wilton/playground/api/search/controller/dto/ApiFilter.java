package com.wilton.playground.api.search.controller.dto;

import com.wilton.playground.common.domain.search.QueryOperator;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public record ApiFilter(
        @NotEmpty
        String field,
        @NotNull
        QueryOperator operator,
        Object value,
        Set<Object> values
) {
}
