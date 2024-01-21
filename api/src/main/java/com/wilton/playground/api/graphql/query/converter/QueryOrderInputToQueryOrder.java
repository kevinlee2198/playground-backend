package com.wilton.playground.api.graphql.query.converter;

import com.wilton.playground.api.graphql.query.dto.QueryOrderInput;
import com.wilton.playground.domain.search.QueryOrder;
import org.springframework.core.convert.converter.Converter;

public class QueryOrderInputToQueryOrder implements Converter<QueryOrderInput, QueryOrder> {
    @Override
    public QueryOrder convert(QueryOrderInput source) {
        return new QueryOrder(source.field(), source.order());
    }
}
