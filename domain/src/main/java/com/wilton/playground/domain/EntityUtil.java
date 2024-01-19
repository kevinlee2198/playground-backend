package com.wilton.playground.domain;

import org.apache.commons.collections4.CollectionUtils;

import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class EntityUtil {
    public static <T, E extends AbstractEntity<T>> Map<T, E> convertEntitiesToMapById(Collection<E> entities) {
        return CollectionUtils.emptyIfNull(entities)
                .stream()
                .collect(Collectors.toMap(
                        AbstractEntity::getId,
                        Function.identity())
                );
    }
}
