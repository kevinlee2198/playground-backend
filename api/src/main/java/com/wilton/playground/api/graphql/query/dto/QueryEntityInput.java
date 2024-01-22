package com.wilton.playground.api.graphql.query.dto;

import java.util.List;

public interface QueryEntityInput {
    List<? extends ApiFilter> filters();

    List<? extends QueryOrderInput> order();

    String relayCursor();

    Integer size();
}
