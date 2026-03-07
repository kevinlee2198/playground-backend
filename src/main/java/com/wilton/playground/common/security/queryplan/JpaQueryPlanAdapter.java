package com.wilton.playground.common.security.queryplan;

import com.google.protobuf.Value;
import com.wilton.playground.common.security.queryplan.AttributeMapping.PathMapping;
import com.wilton.playground.common.security.queryplan.AttributeMapping.PredicateMapping;
import dev.cerbos.api.v1.engine.Engine;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.jpa.domain.Specification;

public final class JpaQueryPlanAdapter {

    private JpaQueryPlanAdapter() {}

    private static final Map<String, OperatorFunction> DEFAULT_OPERATORS = Map.of(
            "eq",
            (cb, path, value) -> cb.equal(path, value),
            "ne",
            (cb, path, value) -> cb.notEqual(path, value),
            "lt",
            (cb, path, value) -> cb.lessThan(path.as(Comparable.class), (Comparable) value),
            "gt",
            (cb, path, value) -> cb.greaterThan(path.as(Comparable.class), (Comparable) value),
            "le",
            (cb, path, value) -> cb.lessThanOrEqualTo(path.as(Comparable.class), (Comparable) value),
            "ge",
            (cb, path, value) -> cb.greaterThanOrEqualTo(path.as(Comparable.class), (Comparable) value),
            "in",
            (cb, path, value) -> path.in((Collection<?>) value));

    public static <T> QueryPlanResult<T> toSpecification(
            PlanResourcesResult planResult, Map<String, AttributeMapping<T>> attributeMap) {
        return toSpecification(planResult, attributeMap, Map.of());
    }

    public static <T> QueryPlanResult<T> toSpecification(
            PlanResourcesResult planResult,
            Map<String, AttributeMapping<T>> attributeMap,
            Map<String, OperatorFunction> operatorOverrides) {
        if (planResult.isAlwaysAllowed()) {
            return new QueryPlanResult.AlwaysAllowed<>();
        }
        if (planResult.isAlwaysDenied()) {
            return new QueryPlanResult.AlwaysDenied<>();
        }

        Engine.PlanResourcesFilter.Expression.Operand condition = planResult
                .getCondition()
                .orElseThrow(() -> new IllegalStateException("Conditional plan result has no condition"));

        return buildConditional(condition, attributeMap, operatorOverrides);
    }

    static <T> QueryPlanResult<T> toSpecification(
            Engine.PlanResourcesFilter filter,
            Map<String, AttributeMapping<T>> attributeMap,
            Map<String, OperatorFunction> operatorOverrides) {
        Engine.PlanResourcesFilter.Kind kind = filter.getKind();

        if (kind == Engine.PlanResourcesFilter.Kind.KIND_ALWAYS_ALLOWED) {
            return new QueryPlanResult.AlwaysAllowed<>();
        }
        if (kind == Engine.PlanResourcesFilter.Kind.KIND_ALWAYS_DENIED) {
            return new QueryPlanResult.AlwaysDenied<>();
        }

        return buildConditional(filter.getCondition(), attributeMap, operatorOverrides);
    }

    private static <T> QueryPlanResult<T> buildConditional(
            Engine.PlanResourcesFilter.Expression.Operand condition,
            Map<String, AttributeMapping<T>> attributeMap,
            Map<String, OperatorFunction> operatorOverrides) {
        Map<String, OperatorFunction> operators = new HashMap<>(DEFAULT_OPERATORS);
        operators.putAll(operatorOverrides);

        Specification<T> spec = (root, query, cb) -> traverseOperand(condition, cb, root, attributeMap, operators);

        return new QueryPlanResult.Conditional<>(spec);
    }

    private static <T> Predicate traverseOperand(
            Engine.PlanResourcesFilter.Expression.Operand operand,
            CriteriaBuilder cb,
            Root<T> root,
            Map<String, AttributeMapping<T>> attributeMap,
            Map<String, OperatorFunction> operators) {
        return switch (operand.getNodeCase()) {
            case EXPRESSION -> traverseExpression(operand.getExpression(), cb, root, attributeMap, operators);
            case VARIABLE -> {
                String variableName = operand.getVariable();
                AttributeMapping<T> mapping = attributeMap.get(variableName);
                if (mapping == null) {
                    throw new IllegalArgumentException("Unknown attribute: " + variableName);
                }
                if (mapping instanceof PathMapping<T> pm) {
                    yield cb.isTrue(pm.pathExtractor().apply(root).as(Boolean.class));
                }
                throw new IllegalArgumentException("Bare boolean variable is only supported with PathMapping, got: "
                        + mapping.getClass().getSimpleName());
            }
            case VALUE -> throw new IllegalStateException("Unexpected raw VALUE operand at top level of AST walk");
            case NODE_NOT_SET -> throw new IllegalStateException("Operand node case is not set");
        };
    }

    private static <T> Predicate traverseExpression(
            Engine.PlanResourcesFilter.Expression expression,
            CriteriaBuilder cb,
            Root<T> root,
            Map<String, AttributeMapping<T>> attributeMap,
            Map<String, OperatorFunction> operators) {
        String operator = expression.getOperator();
        List<Engine.PlanResourcesFilter.Expression.Operand> operands = expression.getOperandsList();

        return switch (operator) {
            case "and" ->
                cb.and(operands.stream()
                        .map(o -> traverseOperand(o, cb, root, attributeMap, operators))
                        .toArray(Predicate[]::new));
            case "or" ->
                cb.or(operands.stream()
                        .map(o -> traverseOperand(o, cb, root, attributeMap, operators))
                        .toArray(Predicate[]::new));
            case "not" -> {
                if (operands.size() != 1) {
                    throw new IllegalArgumentException(
                            "'not' operator expects exactly 1 operand, got " + operands.size());
                }
                yield cb.not(traverseOperand(operands.get(0), cb, root, attributeMap, operators));
            }
            default -> applyLeafOperator(operator, operands, cb, root, attributeMap, operators);
        };
    }

    private static <T> Predicate applyLeafOperator(
            String operator,
            List<Engine.PlanResourcesFilter.Expression.Operand> operands,
            CriteriaBuilder cb,
            Root<T> root,
            Map<String, AttributeMapping<T>> attributeMap,
            Map<String, OperatorFunction> operators) {
        Engine.PlanResourcesFilter.Expression.Operand variableOperand = null;
        Engine.PlanResourcesFilter.Expression.Operand valueOperand = null;

        for (Engine.PlanResourcesFilter.Expression.Operand operand : operands) {
            if (operand.getNodeCase() == Engine.PlanResourcesFilter.Expression.Operand.NodeCase.VARIABLE) {
                variableOperand = operand;
            } else if (operand.getNodeCase() == Engine.PlanResourcesFilter.Expression.Operand.NodeCase.VALUE) {
                valueOperand = operand;
            }
        }

        if (variableOperand == null) {
            throw new IllegalArgumentException(
                    "Leaf operator '" + operator + "' has no VARIABLE operand in: " + operands);
        }
        if (valueOperand == null) {
            throw new IllegalArgumentException("Leaf operator '" + operator + "' has no VALUE operand in: " + operands);
        }

        String variableName = variableOperand.getVariable();
        Object javaValue = protoValueToJava(valueOperand.getValue());

        AttributeMapping<T> mapping = attributeMap.get(variableName);
        if (mapping == null) {
            throw new IllegalArgumentException("Unknown attribute: " + variableName);
        }

        return switch (mapping) {
            case PathMapping<T> pm -> {
                OperatorFunction opFn = operators.get(operator);
                if (opFn == null) {
                    throw new IllegalArgumentException("Unknown operator: " + operator);
                }
                yield opFn.apply(cb, pm.pathExtractor().apply(root), javaValue);
            }
            case PredicateMapping<T> predm -> predm.factory().create(cb, root, operator, javaValue);
        };
    }

    private static Object protoValueToJava(Value value) {
        return switch (value.getKindCase()) {
            case STRING_VALUE -> value.getStringValue();
            case NUMBER_VALUE -> {
                double d = value.getNumberValue();
                // Note: double-to-long cast loses precision for values > 2^53.
                // Protobuf NUMBER_VALUE is IEEE 754 double; integer precision is
                // guaranteed only up to 2^53. Values beyond that (e.g., very large
                // BIGINT keys) should use string representation instead.
                // Cast to Object to prevent ternary numeric promotion (long → double)
                yield (d % 1 == 0) ? (Object) (long) d : d;
            }
            case BOOL_VALUE -> value.getBoolValue();
            case LIST_VALUE ->
                value.getListValue().getValuesList().stream()
                        .map(JpaQueryPlanAdapter::protoValueToJava)
                        .toList();
            case NULL_VALUE -> null;
            case STRUCT_VALUE ->
                throw new IllegalArgumentException("STRUCT_VALUE is not supported in JPA query plan mapping");
            case KIND_NOT_SET -> throw new IllegalStateException("Value kind is not set");
        };
    }
}
