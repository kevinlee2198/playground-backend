package com.wilton.playground.common.repository.keyset;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Helper for building and executing keyset-paginated native queries.
 *
 * <p>This builder helps construct complete SQL queries with proper WHERE clause injection for
 * keyset conditions, combining user-defined filters with cursor-based pagination logic.
 *
 * <h2>Usage</h2>
 *
 * <pre>{@code
 * // Example 1: Simple query with keyset pagination
 * List<User> results = KeysetQueryBuilder.create(entityManager)
 *     .sql("SELECT u.* FROM users u WHERE u.active = true")
 *     .keysetCondition(condition)
 *     .orderBy("score DESC, id DESC")
 *     .limit(fetchLimit)
 *     .parameter("active", true)
 *     .resultClass(User.class)
 *     .execute();
 *
 * // Example 2: Using KeysetConfig to generate ORDER BY
 * List<UserSearchResult> results = KeysetQueryBuilder.create(entityManager)
 *     .sql("""
 *         SELECT u.*, similarity(:query, u.name) as max_similarity
 *         FROM users u
 *         WHERE u.active = true
 *         """)
 *     .keysetCondition(condition)
 *     .orderBy(config)  // Generates ORDER BY from KeysetConfig
 *     .limit(fetchLimit)
 *     .parameter("query", searchQuery)
 *     .resultClass(UserSearchResult.class)
 *     .execute();
 *
 * // Example 3: Debug the generated SQL
 * String sql = KeysetQueryBuilder.create(entityManager)
 *     .sql("SELECT * FROM users")
 *     .keysetCondition(condition)
 *     .orderBy("created_at DESC")
 *     .limit(20)
 *     .toSql();
 * System.out.println(sql);
 * }</pre>
 *
 * <h2>SQL Injection Safety</h2>
 *
 * <p><strong>WARNING:</strong> Never concatenate user input directly into the base SQL string.
 * Always use parameterized queries for user-provided values.
 *
 * <p><strong>Safe:</strong>
 * <pre>{@code
 * .sql("SELECT * FROM users WHERE name = :name")
 * .parameter("name", userInput)  // Uses parameterized query
 * }</pre>
 *
 * <p><strong>UNSAFE:</strong>
 * <pre>{@code
 * .sql("SELECT * FROM users WHERE name = '" + userInput + "'")  // SQL INJECTION!
 * }</pre>
 *
 * <p>The keyset condition SQL is safe because:
 * <ul>
 *   <li>Column names come from {@link KeysetConfig} (code-defined, not user input)</li>
 *   <li>All values use JPA parameterized queries (e.g., {@code :keyset_score})</li>
 *   <li>The condition builder never concatenates raw values into SQL</li>
 * </ul>
 *
 * <h2>WHERE Clause Injection Logic</h2>
 *
 * <p>The builder intelligently injects keyset conditions based on the base SQL:
 * <ul>
 *   <li>If base SQL contains {@code WHERE}, appends with {@code AND}</li>
 *   <li>If no {@code WHERE} exists, appends with {@code WHERE}</li>
 * </ul>
 *
 * <p>Examples:
 * <pre>
 * Base SQL: "SELECT * FROM users WHERE active = true"
 * With keyset: "SELECT * FROM users WHERE active = true AND (score < :keyset_score)"
 *
 * Base SQL: "SELECT * FROM users"
 * With keyset: "SELECT * FROM users WHERE (score < :keyset_score)"
 * </pre>
 */
public final class KeysetQueryBuilder {

    private static final Logger log = LoggerFactory.getLogger(KeysetQueryBuilder.class);

    private final EntityManager entityManager;
    private String baseSql;
    private KeysetConditionBuilder.KeysetCondition keysetCondition;
    private String orderByClause;
    private int limit;
    private final Map<String, Object> parameters = new LinkedHashMap<>();
    private Class<?> resultClass;

    private KeysetQueryBuilder(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /**
     * Creates a new KeysetQueryBuilder.
     *
     * @param entityManager the JPA EntityManager for executing queries
     * @return a new builder instance
     */
    public static KeysetQueryBuilder create(EntityManager entityManager) {
        return new KeysetQueryBuilder(entityManager);
    }

    /**
     * Sets the base SQL query (without keyset WHERE clause, ORDER BY, or LIMIT).
     *
     * <p>The query should include any non-keyset WHERE conditions. The builder will
     * intelligently append keyset conditions using AND or WHERE as appropriate.
     *
     * <p><strong>Security:</strong> Never concatenate user input into this SQL string.
     * Use {@link #parameter(String, Object)} instead.
     *
     * @param sql the base SQL query
     * @return this builder
     */
    public KeysetQueryBuilder sql(String sql) {
        this.baseSql = sql.trim();
        return this;
    }

    /**
     * Sets the keyset condition to inject into the query.
     *
     * <p>The condition's SQL fragment will be intelligently injected into the base SQL,
     * and its parameters will be merged with user parameters when executing.
     *
     * @param condition the keyset condition from {@link KeysetConditionBuilder}
     * @return this builder
     */
    public KeysetQueryBuilder keysetCondition(KeysetConditionBuilder.KeysetCondition condition) {
        this.keysetCondition = condition;
        return this;
    }

    /**
     * Sets the ORDER BY clause directly.
     *
     * <p>The clause should not include the "ORDER BY" keywords - just the column list.
     * This should match the keyset configuration's column order and directions.
     *
     * <p>Example: {@code "score DESC, id DESC"}
     *
     * @param orderBy the ORDER BY clause (without "ORDER BY" keyword)
     * @return this builder
     */
    public KeysetQueryBuilder orderBy(String orderBy) {
        this.orderByClause = orderBy;
        return this;
    }

    /**
     * Uses the keyset configuration to generate the ORDER BY clause.
     *
     * <p>This is the preferred method when you have a {@link KeysetConfig} available,
     * as it ensures the ORDER BY clause exactly matches the keyset column configuration.
     *
     * @param config the keyset configuration
     * @param <T> the entity type
     * @return this builder
     */
    public <T> KeysetQueryBuilder orderBy(KeysetConfig<T> config) {
        this.orderByClause = config.generateOrderByClause();
        return this;
    }

    /**
     * Sets the LIMIT clause for the query.
     *
     * @param limit the maximum number of rows to return (must be positive)
     * @return this builder
     */
    public KeysetQueryBuilder limit(int limit) {
        this.limit = limit;
        return this;
    }

    /**
     * Adds a named parameter to the query.
     *
     * <p>Use this method for all user-provided values to prevent SQL injection.
     * Parameters are set on the JPA Query using {@link Query#setParameter(String, Object)}.
     *
     * @param name the parameter name (referenced as {@code :name} in SQL)
     * @param value the parameter value
     * @return this builder
     */
    public KeysetQueryBuilder parameter(String name, Object value) {
        this.parameters.put(name, value);
        return this;
    }

    /**
     * Adds multiple named parameters to the query.
     *
     * <p>This is a convenience method for adding multiple parameters at once.
     *
     * @param params map of parameter names to values
     * @return this builder
     */
    public KeysetQueryBuilder parameters(Map<String, Object> params) {
        this.parameters.putAll(params);
        return this;
    }

    /**
     * Sets the result class for typed results.
     *
     * <p>This class is used with {@link EntityManager#createNativeQuery(String, Class)}
     * to map result rows to entities. If not set, results will be returned as Object arrays.
     *
     * @param resultClass the result entity class
     * @return this builder
     */
    public KeysetQueryBuilder resultClass(Class<?> resultClass) {
        this.resultClass = resultClass;
        return this;
    }

    /**
     * Builds and executes the query, returning results.
     *
     * <p>This method:
     * <ol>
     *   <li>Builds the complete SQL with WHERE, ORDER BY, and LIMIT clauses</li>
     *   <li>Creates a native query using the EntityManager</li>
     *   <li>Sets all user parameters and keyset parameters</li>
     *   <li>Executes the query and returns results</li>
     * </ol>
     *
     * <p>The built SQL is logged at TRACE level for debugging.
     *
     * @param <T> the result type
     * @return list of query results
     */
    @SuppressWarnings("unchecked")
    public <T> List<T> execute() {
        String sql = buildSql();

        log.trace("Executing keyset query: {}", sql);
        log.trace("User parameters: {}", parameters);
        if (keysetCondition != null && !keysetCondition.isEmpty()) {
            log.trace("Keyset parameters: {}", keysetCondition.parameters());
        }

        Query query = resultClass != null
                ? entityManager.createNativeQuery(sql, resultClass)
                : entityManager.createNativeQuery(sql);

        // Set user parameters
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            query.setParameter(entry.getKey(), entry.getValue());
        }

        // Set keyset parameters
        if (keysetCondition != null && !keysetCondition.isEmpty()) {
            for (Map.Entry<String, Object> entry : keysetCondition.parameters().entrySet()) {
                query.setParameter(entry.getKey(), entry.getValue());
            }
        }

        return query.getResultList();
    }

    /**
     * Builds the complete SQL query without executing it.
     *
     * <p>This constructs the full SQL with WHERE clause injection, ORDER BY, and LIMIT.
     * The WHERE clause injection logic:
     * <ul>
     *   <li>If base SQL contains WHERE, appends keyset condition with AND</li>
     *   <li>If no WHERE exists, appends keyset condition with WHERE</li>
     * </ul>
     *
     * @return the complete SQL query
     */
    private String buildSql() {
        StringBuilder sql = new StringBuilder(baseSql);

        // Inject keyset condition
        if (keysetCondition != null && !keysetCondition.isEmpty()) {
            // Check if base SQL already has WHERE clause
            // We use a simple uppercase check - this works for most cases
            // More complex parsing would be needed to handle WHERE in subqueries,
            // but that's beyond the scope of this helper
            String upperSql = baseSql.toUpperCase();
            if (upperSql.contains("WHERE")) {
                sql.append(" AND ").append(keysetCondition.sql());
            } else {
                sql.append(" WHERE ").append(keysetCondition.sql());
            }
        }

        // Add ORDER BY
        if (orderByClause != null && !orderByClause.isBlank()) {
            sql.append(" ORDER BY ").append(orderByClause);
        }

        // Add LIMIT
        if (limit > 0) {
            sql.append(" LIMIT ").append(limit);
        }

        return sql.toString();
    }

    /**
     * Returns the built SQL for debugging/logging purposes.
     *
     * <p>This is useful for logging or troubleshooting the generated query before execution.
     * Note that parameter values are not substituted - the SQL contains parameter placeholders
     * like {@code :name} and {@code :keyset_score}.
     *
     * @return the complete SQL query with parameter placeholders
     */
    public String toSql() {
        return buildSql();
    }
}
