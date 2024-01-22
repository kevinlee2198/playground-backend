package com.wilton.playground.game.converter;

import com.wilton.playground.domain.search.QueryOrder;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.domain.Sort;

public class QueryOrderToSortOrder implements Converter<QueryOrder, Sort.Order> {
    @Override
    public Sort.Order convert(QueryOrder source) {
        return switch (source.orderOption()) {
            case ASC -> new Sort.Order(Sort.Direction.ASC, source.field().getField());
            case DESC -> new Sort.Order(Sort.Direction.DESC, source.field().getField());
        };
    }
}
