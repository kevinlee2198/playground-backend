package com.wilton.playground.common.repository.keyset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

public final class KeysetConditionBuilder {

    private static final Logger log = LoggerFactory.getLogger(KeysetConditionBuilder.class);

    private KeysetConditionBuilder() {}

    /**
     * Result of building a keyset condition, containing the SQL fragment and parameter values.
     *
     * <p>The SQL fragment is suitable for injection into a WHERE clause. Parameters use
     * named parameters with the prefix "keyset_" to avoid conflicts with application parameters.
     *
     * @param sql the SQL WHERE clause fragment (without "WHERE" keyword)
     * @param parameters map of parameter names to values for parameterized queries
     */
    public record KeysetCondition(String sql, Map<String, Object> parameters) {
        public static KeysetCondition empty() {
            return new KeysetCondition("", Map.of());
        }

        public boolean isEmpty() {
            return !StringUtils.hasText(sql);
        }
    }

    public static <T> KeysetCondition build(ScrollPosition position, KeysetConfig<T> config) {
        log.trace("Building keyset condition from position: {}", position);

        if (position.isInitial()) {
            log.trace("Position is initial - returning empty condition");
            return KeysetCondition.empty();
        }

        if (!(position instanceof KeysetScrollPosition keysetPosition)) {
            throw new IllegalArgumentException("Expected KeysetScrollPosition but got: "
                    + position.getClass().getSimpleName());
        }

        Map<String, Object> keys = keysetPosition.getKeys();
        if (keys.isEmpty()) {
            log.trace("Position has no keys - returning empty condition");
            return KeysetCondition.empty();
        }

        return buildCondition(keys, config);
    }

    public static <T> KeysetCondition build(Map<String, Object> cursorValues, KeysetConfig<T> config) {
        log.trace("Building keyset condition from cursor values: {}", cursorValues);

        if (CollectionUtils.isEmpty(cursorValues)) {
            log.trace("Cursor values are empty - returning empty condition");
            return KeysetCondition.empty();
        }

        return buildCondition(cursorValues, config);
    }

    private static <T> KeysetCondition buildCondition(Map<String, Object> cursorValues, KeysetConfig<T> config) {
        List<KeysetColumn<T, ?>> columns = config.columns();
        List<String> orConditions = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>();

        for (int i = 0; i < columns.size(); i++) {
            List<String> andConditions = new ArrayList<>();

            for (int j = 0; j < i; j++) {
                KeysetColumn<T, ?> col = columns.get(j);
                Object value = cursorValues.get(col.columnName());
                String paramName = "keyset_" + col.columnName();

                if (value == null) {
                    andConditions.add(col.sqlColumnName() + " IS NULL");
                } else {
                    andConditions.add(col.sqlColumnName() + " = :" + paramName);
                    parameters.put(paramName, normalizeValue(value, col.valueType()));
                }
            }

            KeysetColumn<T, ?> targetCol = columns.get(i);
            Object targetValue = cursorValues.get(targetCol.columnName());
            String targetParam = "keyset_" + targetCol.columnName();

            String comparison = buildColumnComparison(targetCol, targetValue, targetParam);
            if (comparison != null) {
                andConditions.add(comparison);
                if (targetValue != null) {
                    parameters.put(targetParam, normalizeValue(targetValue, targetCol.valueType()));
                }
            }

            if (!andConditions.isEmpty()) {
                String andClause = andConditions.size() == 1
                        ? andConditions.getFirst()
                        : "(" + String.join(" AND ", andConditions) + ")";
                orConditions.add(andClause);
            }
        }

        if (orConditions.isEmpty()) {
            log.trace("All OR conditions were empty - cursor is at absolute end of dataset");
            return KeysetCondition.empty();
        }

        String sql = orConditions.size() == 1 ? orConditions.getFirst() : "(" + String.join(" OR ", orConditions) + ")";

        log.trace("Generated keyset condition SQL: {}, parameters: {}", sql, parameters);
        return new KeysetCondition(sql, parameters);
    }

    private static <T> String buildColumnComparison(KeysetColumn<T, ?> column, Object value, String paramName) {

        String sqlCol = column.sqlColumnName();
        String op = column.getComparisonOperator();
        boolean nullsLast = column.nullHandling() == KeysetColumn.NullHandling.NULLS_LAST;

        if (value == null) {
            if (!nullsLast) {
                return sqlCol + " IS NOT NULL";
            } else {
                return null;
            }
        } else {
            String basicCondition = sqlCol + " " + op + " :" + paramName;

            if (nullsLast) {
                return "(" + basicCondition + " OR " + sqlCol + " IS NULL)";
            } else {
                return basicCondition;
            }
        }
    }

    private static Object normalizeValue(Object value, Class<?> targetType) {
        if (value == null) {
            return null;
        }

        if (value instanceof Number num) {
            if (targetType == Double.class || targetType == double.class) {
                return num.doubleValue();
            } else if (targetType == Float.class || targetType == float.class) {
                return num.floatValue();
            } else if (targetType == Long.class || targetType == long.class) {
                return num.longValue();
            } else if (targetType == Integer.class || targetType == int.class) {
                return num.intValue();
            } else if (targetType == Short.class || targetType == short.class) {
                return num.shortValue();
            } else if (targetType == Byte.class || targetType == byte.class) {
                return num.byteValue();
            }
        }

        return value;
    }
}
