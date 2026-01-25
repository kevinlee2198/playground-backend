package com.wilton.playground.common.repository.keyset;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;

/**
 * Builds SQL WHERE clause conditions for keyset pagination.
 *
 * <h2>The Row Value Comparison Pattern</h2>
 *
 * <p>For a keyset with columns (score DESC, id DESC), the condition to get the next page
 * after cursor (0.85, "user-123") is:
 *
 * <pre>{@code
 * WHERE (score, id) < (0.85, 'user-123')
 * -- which expands to:
 * WHERE score < 0.85
 *    OR (score = 0.85 AND id < 'user-123')
 * }</pre>
 *
 * <p>This ensures we get all rows that come after the cursor row in the sort order.
 *
 * <h2>NULL Handling</h2>
 *
 * <p>NULL values require special handling because NULL comparisons in SQL don't work
 * like regular comparisons:
 * <ul>
 *   <li>For NULLS FIRST with DESC: NULLs come first, so we skip NULLs when seeking after a non-NULL</li>
 *   <li>For NULLS LAST with ASC: NULLs come last, so we include NULLs when seeking after any value</li>
 * </ul>
 *
 * <h3>NULL Handling Cases</h3>
 * <table border="1">
 *   <tr>
 *     <th>Sort Direction</th>
 *     <th>NULL Handling</th>
 *     <th>Cursor Value</th>
 *     <th>Generated Condition</th>
 *   </tr>
 *   <tr>
 *     <td>DESC</td>
 *     <td>NULLS FIRST</td>
 *     <td>NULL</td>
 *     <td>{@code col IS NOT NULL} (all non-NULL values come after)</td>
 *   </tr>
 *   <tr>
 *     <td>DESC</td>
 *     <td>NULLS FIRST</td>
 *     <td>0.85</td>
 *     <td>{@code col < 0.85} (exclude NULLs, they're before)</td>
 *   </tr>
 *   <tr>
 *     <td>DESC</td>
 *     <td>NULLS LAST</td>
 *     <td>NULL</td>
 *     <td>{@code null} (nothing comes after NULL)</td>
 *   </tr>
 *   <tr>
 *     <td>DESC</td>
 *     <td>NULLS LAST</td>
 *     <td>0.85</td>
 *     <td>{@code (col < 0.85 OR col IS NULL)} (include NULLs)</td>
 *   </tr>
 *   <tr>
 *     <td>ASC</td>
 *     <td>NULLS FIRST</td>
 *     <td>NULL</td>
 *     <td>{@code col IS NOT NULL} (all non-NULL values come after)</td>
 *   </tr>
 *   <tr>
 *     <td>ASC</td>
 *     <td>NULLS FIRST</td>
 *     <td>0.5</td>
 *     <td>{@code col > 0.5} (exclude NULLs, they're before)</td>
 *   </tr>
 *   <tr>
 *     <td>ASC</td>
 *     <td>NULLS LAST</td>
 *     <td>NULL</td>
 *     <td>{@code null} (nothing comes after NULL)</td>
 *   </tr>
 *   <tr>
 *     <td>ASC</td>
 *     <td>NULLS LAST</td>
 *     <td>0.5</td>
 *     <td>{@code (col > 0.5 OR col IS NULL)} (include NULLs)</td>
 *   </tr>
 * </table>
 *
 * <h2>Usage Example</h2>
 * <pre>{@code
 * KeysetConfig<User> config = KeysetConfig.builder(User.class)
 *     .column("score", Double.class, User::getScore).descending().done()
 *     .column("id", String.class, User::getId).descending().done()
 *     .build();
 *
 * // From ScrollPosition
 * KeysetCondition condition = KeysetConditionBuilder.build(scrollPosition, config);
 *
 * // From explicit cursor values
 * Map<String, Object> cursor = Map.of("score", 0.85, "id", "user-123");
 * KeysetCondition condition = KeysetConditionBuilder.build(cursor, config);
 *
 * // Use in query
 * String sql = "SELECT * FROM users WHERE " + condition.sql() + " ORDER BY score DESC, id DESC";
 * Map<String, Object> params = condition.parameters();
 * }</pre>
 */
public final class KeysetConditionBuilder {

    private static final Logger log = LoggerFactory.getLogger(KeysetConditionBuilder.class);

    private KeysetConditionBuilder() {
        // Utility class - prevent instantiation
    }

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
        /**
         * Returns an empty condition (no WHERE clause needed for first page).
         *
         * @return an empty condition with empty SQL and no parameters
         */
        public static KeysetCondition empty() {
            return new KeysetCondition("", Map.of());
        }

        /**
         * Checks if this condition is empty (no filtering needed).
         *
         * @return true if the SQL fragment is null or blank
         */
        public boolean isEmpty() {
            return sql == null || sql.isBlank();
        }
    }

    /**
     * Builds the keyset WHERE condition from a ScrollPosition.
     *
     * <p>If the position is initial (first page), returns an empty condition.
     * If the position is not a KeysetScrollPosition, throws IllegalArgumentException.
     *
     * @param position the scroll position (must be keyset-based or initial)
     * @param config the keyset configuration
     * @param <T> the entity type
     * @return the condition with SQL and parameters
     * @throws IllegalArgumentException if position is not KeysetScrollPosition or initial
     */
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

    /**
     * Builds the keyset WHERE condition from explicit cursor values.
     *
     * <p>The cursor values map should have keys matching the column names in the config.
     * Values are extracted and normalized before being used in the SQL condition.
     *
     * @param cursorValues map of column names to their cursor values
     * @param config the keyset configuration
     * @param <T> the entity type
     * @return the condition with SQL and parameters
     */
    public static <T> KeysetCondition build(Map<String, Object> cursorValues, KeysetConfig<T> config) {
        log.trace("Building keyset condition from cursor values: {}", cursorValues);

        if (cursorValues == null || cursorValues.isEmpty()) {
            log.trace("Cursor values are empty - returning empty condition");
            return KeysetCondition.empty();
        }

        return buildCondition(cursorValues, config);
    }

    /**
     * Builds the WHERE condition using row-value comparison expansion.
     *
     * <p>For columns (a DESC, b DESC, c DESC) with cursor values (va, vb, vc), generates:
     * <pre>
     * WHERE a < va
     *    OR (a = va AND b < vb)
     *    OR (a = va AND b = vb AND c < vc)
     * </pre>
     *
     * <p>Each OR branch represents one "level" of the comparison, with preceding columns
     * fixed to equality and the current column using the comparison operator (&lt; or &gt;).
     *
     * @param cursorValues the cursor values map
     * @param config the keyset configuration
     * @param <T> the entity type
     * @return the keyset condition
     */
    private static <T> KeysetCondition buildCondition(Map<String, Object> cursorValues, KeysetConfig<T> config) {
        List<KeysetColumn<T, ?>> columns = config.columns();
        List<String> orConditions = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>();

        // Build the expanded row value comparison
        // For (a DESC, b DESC, c DESC) after cursor (va, vb, vc):
        // WHERE a < va
        //    OR (a = va AND b < vb)
        //    OR (a = va AND b = vb AND c < vc)

        for (int i = 0; i < columns.size(); i++) {
            List<String> andConditions = new ArrayList<>();

            // All preceding columns must be equal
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

            // The i-th column uses the comparison operator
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

            // Only add this OR branch if we have conditions
            if (!andConditions.isEmpty()) {
                String andClause = andConditions.size() == 1
                        ? andConditions.getFirst()
                        : "(" + String.join(" AND ", andConditions) + ")";
                orConditions.add(andClause);
            }
        }

        // This can happen when cursor is at the very end of the result set.
        // For example, when the cursor value is NULL and NULLS LAST is configured,
        // there are no rows that come after NULL (it's the last possible value).
        // In this case, buildColumnComparison() returns null for all branches.
        if (orConditions.isEmpty()) {
            log.trace("All OR conditions were empty - cursor is at absolute end of dataset");
            return KeysetCondition.empty();
        }

        String sql = orConditions.size() == 1 ? orConditions.getFirst() : "(" + String.join(" OR ", orConditions) + ")";

        log.trace("Generated keyset condition SQL: {}, parameters: {}", sql, parameters);
        return new KeysetCondition(sql, parameters);
    }

    /**
     * Builds the comparison condition for a single column.
     * Handles NULL values based on the column's null handling configuration.
     *
     * <p>The comparison operator depends on the sort direction:
     * <ul>
     *   <li>DESC: {@code <} (seeking smaller values)</li>
     *   <li>ASC: {@code >} (seeking larger values)</li>
     * </ul>
     *
     * <p>NULL handling logic:
     * <ul>
     *   <li>NULL cursor + NULLS_FIRST: {@code col IS NOT NULL}</li>
     *   <li>NULL cursor + NULLS_LAST: {@code null} (no rows after NULL)</li>
     *   <li>Non-NULL cursor + NULLS_FIRST: {@code col < val} (exclude NULLs)</li>
     *   <li>Non-NULL cursor + NULLS_LAST: {@code (col < val OR col IS NULL)}</li>
     * </ul>
     *
     * @param column the column configuration
     * @param value the cursor value for this column
     * @param paramName the parameter name for this column
     * @param <T> the entity type
     * @return the SQL comparison condition, or null if no rows should match
     */
    private static <T> String buildColumnComparison(KeysetColumn<T, ?> column, Object value, String paramName) {

        String sqlCol = column.sqlColumnName();
        String op = column.getComparisonOperator();
        boolean nullsLast = column.nullHandling() == KeysetColumn.NullHandling.NULLS_LAST;

        if (value == null) {
            // Cursor value is NULL
            // If NULLS FIRST: rows after NULL are non-NULL rows
            // If NULLS LAST: no rows come after NULL (it's last)
            if (!nullsLast) {
                // NULLS FIRST: after NULL comes non-NULL values
                return sqlCol + " IS NOT NULL";
            } else {
                // NULLS LAST: NULL is last, nothing comes after it
                return null; // No condition - this branch yields no results
            }
        } else {
            // Cursor value is non-NULL
            // Basic comparison: col < val (for DESC) or col > val (for ASC)
            String basicCondition = sqlCol + " " + op + " :" + paramName;

            // Determine if we should include NULL values in the result
            // NULLS LAST means NULL comes after all non-NULL values,
            // so when paginating forward from a non-NULL cursor, we should include NULLs
            if (nullsLast) {
                return "(" + basicCondition + " OR " + sqlCol + " IS NULL)";
            } else {
                // NULLS FIRST means NULL comes before all non-NULL values,
                // so when paginating forward from a non-NULL cursor, we exclude NULLs
                return basicCondition;
            }
        }
    }

    /**
     * Normalizes cursor values to match the expected column type.
     *
     * <p>When Spring GraphQL deserializes JSON cursors, numeric values may come back
     * as {@link BigDecimal} or {@link Double} depending on the JSON parser. This method
     * ensures type consistency with the column's declared type.
     *
     * <p>Type normalization rules:
     * <ul>
     *   <li>{@link Number} to {@link Double}: converts via {@link Number#doubleValue()}</li>
     *   <li>{@link Number} to {@link Float}: converts via {@link Number#floatValue()}</li>
     *   <li>{@link Number} to {@link Long}: converts via {@link Number#longValue()}</li>
     *   <li>{@link Number} to {@link Integer}: converts via {@link Number#intValue()}</li>
     *   <li>Other types: returned as-is</li>
     * </ul>
     *
     * @param value the cursor value to normalize
     * @param targetType the expected type from the column configuration
     * @return the normalized value
     */
    private static Object normalizeValue(Object value, Class<?> targetType) {
        if (value == null) {
            return null;
        }

        // Handle numeric type conversions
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
            // For BigDecimal, BigInteger, or other Number types, return as-is
        }

        return value;
    }
}
