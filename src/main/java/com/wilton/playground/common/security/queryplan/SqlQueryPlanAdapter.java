package com.wilton.playground.common.security.queryplan;

import com.google.protobuf.Value;
import com.wilton.playground.common.security.queryplan.SqlAttributeMapping.ColumnMapping;
import com.wilton.playground.common.security.queryplan.SqlAttributeMapping.SqlFragmentMapping;
import dev.cerbos.api.v1.engine.Engine;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

public final class SqlQueryPlanAdapter {

    private SqlQueryPlanAdapter() {}

    private static final Map<String, String> DEFAULT_OPERATORS = Map.of(
            "eq", "=",
            "ne", "!=",
            "lt", "<",
            "gt", ">",
            "le", "<=",
            "ge", ">=",
            "in", "IN");

    /**
     * Turns a plan into a condition for one statement.
     *
     * @param namePrefix what the names of the values begin with; two plans in one statement need two prefixes, or the
     *     values of one replace those of the other
     */
    public static SqlQueryPlanResult toSql(
            PlanResourcesResult planResult, Map<String, SqlAttributeMapping> attributeMap, String namePrefix) {
        return toSql(planResult, attributeMap, Map.of(), namePrefix);
    }

    public static SqlQueryPlanResult toSql(
            PlanResourcesResult planResult,
            Map<String, SqlAttributeMapping> attributeMap,
            Map<String, String> operatorOverrides,
            String namePrefix) {
        if (planResult.isAlwaysAllowed()) {
            return new SqlQueryPlanResult.AlwaysAllowed();
        }
        if (planResult.isAlwaysDenied()) {
            return new SqlQueryPlanResult.AlwaysDenied();
        }

        Engine.PlanResourcesFilter.Expression.Operand condition = planResult
                .getCondition()
                .orElseThrow(() -> new IllegalStateException("Conditional plan result has no condition"));

        return buildConditional(condition, attributeMap, operatorOverrides, namePrefix);
    }

    static SqlQueryPlanResult toSql(
            Engine.PlanResourcesFilter filter,
            Map<String, SqlAttributeMapping> attributeMap,
            Map<String, String> operatorOverrides,
            String namePrefix) {
        Engine.PlanResourcesFilter.Kind kind = filter.getKind();

        if (kind == Engine.PlanResourcesFilter.Kind.KIND_ALWAYS_ALLOWED) {
            return new SqlQueryPlanResult.AlwaysAllowed();
        }
        if (kind == Engine.PlanResourcesFilter.Kind.KIND_ALWAYS_DENIED) {
            return new SqlQueryPlanResult.AlwaysDenied();
        }

        return buildConditional(filter.getCondition(), attributeMap, operatorOverrides, namePrefix);
    }

    static SqlQueryPlanResult toSql(
            Engine.PlanResourcesFilter filter, Map<String, SqlAttributeMapping> attributeMap, String namePrefix) {
        return toSql(filter, attributeMap, Map.of(), namePrefix);
    }

    private static SqlQueryPlanResult.Conditional buildConditional(
            Engine.PlanResourcesFilter.Expression.Operand condition,
            Map<String, SqlAttributeMapping> attributeMap,
            Map<String, String> operatorOverrides,
            String namePrefix) {
        Map<String, String> operators = new HashMap<>(DEFAULT_OPERATORS);
        operators.putAll(operatorOverrides);

        AtomicInteger paramCounter = new AtomicInteger(0);
        Supplier<String> names = () -> namePrefix + "_p" + paramCounter.getAndIncrement();
        SqlFragment fragment = traverseOperand(condition, attributeMap, operators, names);

        return new SqlQueryPlanResult.Conditional(fragment.sql(), fragment.parameters());
    }

    private static SqlFragment traverseOperand(
            Engine.PlanResourcesFilter.Expression.Operand operand,
            Map<String, SqlAttributeMapping> attributeMap,
            Map<String, String> operators,
            Supplier<String> names) {
        return switch (operand.getNodeCase()) {
            case EXPRESSION -> traverseExpression(operand.getExpression(), attributeMap, operators, names);
            case VARIABLE -> {
                String variableName = operand.getVariable();
                SqlAttributeMapping mapping = attributeMap.get(variableName);
                if (mapping == null) {
                    throw new IllegalArgumentException("Unknown attribute: " + variableName);
                }
                if (mapping instanceof ColumnMapping cm) {
                    yield new SqlFragment(cm.columnExpression(), Map.of());
                }
                throw new IllegalArgumentException("Bare variable is only supported with ColumnMapping, got: "
                        + mapping.getClass().getSimpleName());
            }
            case VALUE -> throw new IllegalStateException("Unexpected raw VALUE operand at top level of AST walk");
            case NODE_NOT_SET -> throw new IllegalStateException("Operand node case is not set");
        };
    }

    private static SqlFragment traverseExpression(
            Engine.PlanResourcesFilter.Expression expression,
            Map<String, SqlAttributeMapping> attributeMap,
            Map<String, String> operators,
            Supplier<String> names) {
        String operator = expression.getOperator();
        List<Engine.PlanResourcesFilter.Expression.Operand> operands = expression.getOperandsList();

        return switch (operator) {
            case "and", "or" -> {
                List<SqlFragment> fragments = operands.stream()
                        .map(o -> traverseOperand(o, attributeMap, operators, names))
                        .toList();
                yield joinFragments(fragments, "and".equals(operator) ? " AND " : " OR ");
            }
            case "not" -> {
                if (operands.size() != 1) {
                    throw new IllegalArgumentException(
                            "'not' operator expects exactly 1 operand, got " + operands.size());
                }
                SqlFragment inner = traverseOperand(operands.get(0), attributeMap, operators, names);
                yield new SqlFragment("NOT (" + inner.sql() + ")", inner.parameters());
            }
            default -> applyLeafOperator(operator, operands, attributeMap, operators, names);
        };
    }

    private static SqlFragment joinFragments(List<SqlFragment> fragments, String separator) {
        List<String> sqlParts = new ArrayList<>();
        Map<String, Object> mergedParams = new HashMap<>();
        for (SqlFragment fragment : fragments) {
            sqlParts.add(fragment.sql());
            mergedParams.putAll(fragment.parameters());
        }
        String joined = "(" + String.join(separator, sqlParts) + ")";
        return new SqlFragment(joined, mergedParams);
    }

    private static SqlFragment applyLeafOperator(
            String operator,
            List<Engine.PlanResourcesFilter.Expression.Operand> operands,
            Map<String, SqlAttributeMapping> attributeMap,
            Map<String, String> operators,
            Supplier<String> names) {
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

        SqlAttributeMapping mapping = attributeMap.get(variableName);
        if (mapping == null) {
            throw new IllegalArgumentException("Unknown attribute: " + variableName);
        }

        String paramPrefix = names.get();

        return switch (mapping) {
            case ColumnMapping cm -> {
                String sqlOperator = operators.get(operator);
                if (sqlOperator == null) {
                    throw new IllegalArgumentException("Unknown operator: " + operator);
                }
                String sql;
                if ("IN".equals(sqlOperator)) {
                    sql = cm.columnExpression() + " IN (:" + paramPrefix + ")";
                } else {
                    sql = cm.columnExpression() + " " + sqlOperator + " :" + paramPrefix;
                }
                yield new SqlFragment(sql, Map.of(paramPrefix, javaValue));
            }
            case SqlFragmentMapping sfm -> sfm.factory().create(operator, javaValue, paramPrefix);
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
                        .map(SqlQueryPlanAdapter::protoValueToJava)
                        .toList();
            case NULL_VALUE -> null;
            case STRUCT_VALUE ->
                throw new IllegalArgumentException("STRUCT_VALUE is not supported in SQL query plan mapping");
            case KIND_NOT_SET -> throw new IllegalStateException("Value kind is not set");
        };
    }
}
