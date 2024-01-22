package com.wilton.playground.domain.search;

import org.springframework.data.jpa.domain.Specification;

import java.util.List;

public class FilterToSpecificationConverter {
    public static <E, T extends SearchableField> Specification<E> createSpecification(AbstractFilter<T> filter) {
        return switch (filter.getOperator()) {
            case EQUALS -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.equal(
                            root.get(filter.getField().getField()),
                            ((SingleItemFilter<T>) filter).getValue());
            case NOT_EQUALS -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.notEqual(
                            root.get(filter.getField().getField()),
                            ((SingleItemFilter<T>) filter).getValue());
            case GREATER_THAN -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.greaterThan(
                            root.get(filter.getField().getField()),
                            (Comparable) ((SingleItemFilter<T>) filter).getValue());
            case GREATER_THAN_OR_EQUALS -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.greaterThanOrEqualTo(
                            root.get(filter.getField().getField()),
                            (Comparable) ((SingleItemFilter<T>) filter).getValue());
            case LESS_THAN -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.lessThan(
                            root.get(filter.getField().getField()),
                            (Comparable) ((SingleItemFilter<T>) filter).getValue());
            case LESS_THAN_OR_EQUALS -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.lessThanOrEqualTo(
                            root.get(filter.getField().getField()),
                            (Comparable) ((SingleItemFilter<T>) filter).getValue());
            case LIKE -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.like(
                            root.get(filter.getField().getField()),
                            "%" + ((SingleItemFilter<T>) filter).getValue() + "%");
            case IN -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.in(root.get(filter.getField().getField()))
                            .value(((MultipleItemFilter<T>) filter).getValues());
        };
    }

    public static <E, T extends SearchableField> Specification<E> createSpecification(AbstractFilter<T> filter, Object value) {
        return switch (filter.getOperator()) {
            case EQUALS -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.equal(
                            root.get(filter.getField().getField()),
                            value);
            case NOT_EQUALS -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.notEqual(
                            root.get(filter.getField().getField()),
                            value);
            case GREATER_THAN -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.greaterThan(
                            root.get(filter.getField().getField()),
                            (Comparable) value);
            case GREATER_THAN_OR_EQUALS -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.greaterThanOrEqualTo(
                            root.get(filter.getField().getField()),
                            (Comparable) value);
            case LESS_THAN -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.lessThan(
                            root.get(filter.getField().getField()),
                            (Comparable) value);
            case LESS_THAN_OR_EQUALS -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.lessThanOrEqualTo(
                            root.get(filter.getField().getField()),
                            (Comparable) value);
            case LIKE -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.like(
                            root.get(filter.getField().getField()),
                            "%" + value + "%");
            case IN -> (root, query, criteriaBuilder) ->
                    criteriaBuilder.in(root.get(filter.getField().getField()))
                            .value(value);
        };
    }

    public static <E> Specification<E> createSpecification(Specification<E> specification, List<QueryOrder> queryOrders) {
        return (root, query, criteriaBuilder) -> {
            for (QueryOrder queryOrder : queryOrders) {
                if (QueryOrderOption.ASC == queryOrder.orderOption()) {
                    query.orderBy(criteriaBuilder.asc(root.get(queryOrder.field().getField())));
                } else {
                    query.orderBy(criteriaBuilder.desc(root.get(queryOrder.field().getField())));
                }
            }
            return specification.toPredicate(root, query, criteriaBuilder);
        };
    }
}
