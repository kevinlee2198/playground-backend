package com.wilton.playground.common.repository.keyset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class KeysetQueryBuilderTest {

    @Mock
    private EntityManager entityManager;

    @Mock
    private Query query;

    // Test entity
    record UserSearchResult(String id, Double similarityScore, String username) {}

    private KeysetConfig<UserSearchResult> testConfig;

    @BeforeEach
    public void setUp() {
        testConfig = KeysetConfig.builder(UserSearchResult.class)
                .column("similarity_score", Double.class)
                .sqlColumn("max_similarity")
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .done()
                .column("id", String.class)
                .extractor(UserSearchResult::id)
                .descending()
                .done()
                .build();
    }

    @Test
    public void testCreateBuilder() {
        KeysetQueryBuilder builder = KeysetQueryBuilder.create(entityManager);
        assertNotNull(builder);
    }

    @Test
    public void testToSql_basicQuery() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .orderBy("created_at DESC")
                .limit(20)
                .toSql();

        assertEquals("SELECT * FROM users ORDER BY created_at DESC LIMIT 20", sql);
    }

    @Test
    public void testToSql_withExistingWhere() {
        KeysetConditionBuilder.KeysetCondition condition =
                new KeysetConditionBuilder.KeysetCondition("score < :keyset_score", Map.of("keyset_score", 0.85));

        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WHERE active = true")
                .keysetCondition(condition)
                .orderBy("score DESC, id DESC")
                .limit(10)
                .toSql();

        assertEquals(
                "SELECT * FROM users WHERE active = true AND score < :keyset_score ORDER BY score DESC, id DESC LIMIT 10",
                sql);
    }

    @Test
    public void testToSql_withoutExistingWhere() {
        KeysetConditionBuilder.KeysetCondition condition =
                new KeysetConditionBuilder.KeysetCondition("score < :keyset_score", Map.of("keyset_score", 0.85));

        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .keysetCondition(condition)
                .orderBy("score DESC, id DESC")
                .limit(10)
                .toSql();

        assertEquals("SELECT * FROM users WHERE score < :keyset_score ORDER BY score DESC, id DESC LIMIT 10", sql);
    }

    @Test
    public void testToSql_emptyKeysetCondition() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WHERE active = true")
                .keysetCondition(KeysetConditionBuilder.KeysetCondition.empty())
                .orderBy("created_at DESC")
                .limit(20)
                .toSql();

        assertEquals("SELECT * FROM users WHERE active = true ORDER BY created_at DESC LIMIT 20", sql);
    }

    @Test
    public void testToSql_nullKeysetCondition() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .keysetCondition(null)
                .orderBy("created_at DESC")
                .limit(20)
                .toSql();

        assertEquals("SELECT * FROM users ORDER BY created_at DESC LIMIT 20", sql);
    }

    @Test
    public void testToSql_withKeysetConfig() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .orderBy(testConfig)
                .limit(15)
                .toSql();

        assertEquals("SELECT * FROM users ORDER BY max_similarity DESC NULLS FIRST, id DESC NULLS FIRST LIMIT 15", sql);
    }

    @Test
    public void testToSql_multilineQuery() {
        KeysetConditionBuilder.KeysetCondition condition =
                new KeysetConditionBuilder.KeysetCondition("score < :keyset_score", Map.of("keyset_score", 0.85));

        String sql = KeysetQueryBuilder.create(entityManager)
                .sql(
                        """
                        SELECT u.*, similarity(:query, u.name) as max_similarity
                        FROM users u
                        WHERE u.active = true
                        """)
                .keysetCondition(condition)
                .orderBy("max_similarity DESC, u.id DESC")
                .limit(10)
                .parameter("query", "test")
                .toSql();

        assertTrue(sql.contains("WHERE u.active = true"));
        assertTrue(sql.contains("AND score < :keyset_score"));
        assertTrue(sql.contains("ORDER BY max_similarity DESC, u.id DESC"));
        assertTrue(sql.contains("LIMIT 10"));
    }

    @Test
    public void testToSql_caseInsensitiveWhereDetection() {
        KeysetConditionBuilder.KeysetCondition condition =
                new KeysetConditionBuilder.KeysetCondition("score < :keyset_score", Map.of("keyset_score", 0.85));

        // Test lowercase 'where'
        String sql1 = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users where active = true")
                .keysetCondition(condition)
                .orderBy("score DESC")
                .toSql();

        assertTrue(sql1.contains("AND score < :keyset_score"));

        // Test mixed case 'WhErE'
        String sql2 = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WhErE active = true")
                .keysetCondition(condition)
                .orderBy("score DESC")
                .toSql();

        assertTrue(sql2.contains("AND score < :keyset_score"));
    }

    @Test
    public void testToSql_withoutLimit() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .orderBy("created_at DESC")
                .toSql();

        assertEquals("SELECT * FROM users ORDER BY created_at DESC", sql);
    }

    @Test
    public void testToSql_withoutOrderBy() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WHERE active = true")
                .limit(10)
                .toSql();

        assertEquals("SELECT * FROM users WHERE active = true LIMIT 10", sql);
    }

    @Test
    public void testToSql_minimalQuery() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .toSql();

        assertEquals("SELECT * FROM users", sql);
    }

    @Test
    public void testExecute_withTypedResults() {
        when(entityManager.createNativeQuery(anyString(), eq(UserSearchResult.class)))
                .thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        List<UserSearchResult> results = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .orderBy("created_at DESC")
                .limit(20)
                .resultClass(UserSearchResult.class)
                .execute();

        assertNotNull(results);
        verify(entityManager).createNativeQuery(anyString(), eq(UserSearchResult.class));
        verify(query).getResultList();
    }

    @Test
    public void testExecute_withoutResultClass() {
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        List<?> results = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .orderBy("created_at DESC")
                .limit(20)
                .execute();

        assertNotNull(results);
        verify(entityManager).createNativeQuery(anyString());
        verify(query).getResultList();
    }

    @Test
    public void testExecute_setsUserParameters() {
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WHERE name = :name AND age > :age")
                .parameter("name", "John")
                .parameter("age", 25)
                .execute();

        verify(query).setParameter("name", "John");
        verify(query).setParameter("age", 25);
    }

    @Test
    public void testExecute_setsMultipleParameters() {
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        Map<String, Object> params = Map.of("name", "John", "age", 25, "active", true);

        KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WHERE name = :name AND age > :age AND active = :active")
                .parameters(params)
                .execute();

        verify(query).setParameter("name", "John");
        verify(query).setParameter("age", 25);
        verify(query).setParameter("active", true);
    }

    @Test
    public void testExecute_setsKeysetParameters() {
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        KeysetConditionBuilder.KeysetCondition condition = new KeysetConditionBuilder.KeysetCondition(
                "score < :keyset_score OR (score = :keyset_score AND id < :keyset_id)",
                Map.of("keyset_score", 0.85, "keyset_id", "user123"));

        KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .keysetCondition(condition)
                .orderBy("score DESC, id DESC")
                .execute();

        verify(query).setParameter("keyset_score", 0.85);
        verify(query).setParameter("keyset_id", "user123");
    }

    @Test
    public void testExecute_setsBothUserAndKeysetParameters() {
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        KeysetConditionBuilder.KeysetCondition condition =
                new KeysetConditionBuilder.KeysetCondition("score < :keyset_score", Map.of("keyset_score", 0.85));

        KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WHERE active = :active")
                .parameter("active", true)
                .keysetCondition(condition)
                .orderBy("score DESC")
                .execute();

        verify(query).setParameter("active", true);
        verify(query).setParameter("keyset_score", 0.85);
    }

    @Test
    public void testExecute_emptyConditionDoesNotSetParameters() {
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .keysetCondition(KeysetConditionBuilder.KeysetCondition.empty())
                .orderBy("created_at DESC")
                .execute();

        // Verify no keyset parameters were set (only getResultList called)
        verify(query, never()).setParameter(startsWith("keyset_"), any());
        verify(query).getResultList();
    }

    @Test
    public void testFluentBuilder_chainedCalls() {
        when(entityManager.createNativeQuery(anyString(), eq(UserSearchResult.class)))
                .thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        KeysetConditionBuilder.KeysetCondition condition =
                new KeysetConditionBuilder.KeysetCondition("score < :keyset_score", Map.of("keyset_score", 0.85));

        // Test that all builder methods return the builder
        List<UserSearchResult> results = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WHERE active = :active")
                .keysetCondition(condition)
                .orderBy("score DESC, id DESC")
                .limit(20)
                .parameter("active", true)
                .parameters(Map.of("min_age", 18))
                .resultClass(UserSearchResult.class)
                .execute();

        assertNotNull(results);
        verify(query).setParameter("active", true);
        verify(query).setParameter("min_age", 18);
        verify(query).setParameter("keyset_score", 0.85);
    }

    @Test
    public void testParameter_canBeOverwritten() {
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users WHERE name = :name")
                .parameter("name", "John")
                .parameter("name", "Jane") // Overwrite
                .execute();

        verify(query).setParameter("name", "Jane");
        verify(query, times(1)).setParameter(eq("name"), any());
    }

    @Test
    public void testOrderBy_canBeOverwritten() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .orderBy("created_at DESC")
                .orderBy("updated_at DESC") // Overwrite
                .toSql();

        assertTrue(sql.contains("ORDER BY updated_at DESC"));
        assertFalse(sql.contains("created_at"));
    }

    @Test
    public void testLimit_canBeOverwritten() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("SELECT * FROM users")
                .limit(10)
                .limit(20) // Overwrite
                .orderBy("created_at DESC")
                .toSql();

        assertTrue(sql.contains("LIMIT 20"));
        assertFalse(sql.contains("LIMIT 10"));
    }

    @Test
    public void testToSql_trimsSql() {
        String sql = KeysetQueryBuilder.create(entityManager)
                .sql("   SELECT * FROM users   ")
                .orderBy("created_at DESC")
                .toSql();

        assertTrue(sql.startsWith("SELECT"));
        assertEquals("SELECT * FROM users ORDER BY created_at DESC", sql);
    }

    @Test
    public void testComplex_realWorldExample() {
        when(entityManager.createNativeQuery(anyString(), eq(UserSearchResult.class)))
                .thenReturn(query);
        when(query.getResultList())
                .thenReturn(List.of(
                        new UserSearchResult("user1", 0.95, "john"), new UserSearchResult("user2", 0.92, "jane")));

        KeysetConditionBuilder.KeysetCondition condition = new KeysetConditionBuilder.KeysetCondition(
                "(max_similarity < :keyset_similarity_score OR (max_similarity = :keyset_similarity_score AND u.id < :keyset_id))",
                Map.of("keyset_similarity_score", 0.85, "keyset_id", "user123"));

        List<UserSearchResult> results = KeysetQueryBuilder.create(entityManager)
                .sql(
                        """
                        SELECT u.*, similarity(:query, u.username) as max_similarity
                        FROM users u
                        WHERE u.active = :active
                          AND u.id != :excluded_user_id
                        """)
                .keysetCondition(condition)
                .orderBy(testConfig)
                .limit(20)
                .parameter("query", "john")
                .parameter("active", true)
                .parameter("excluded_user_id", "current-user")
                .resultClass(UserSearchResult.class)
                .execute();

        assertNotNull(results);
        assertEquals(2, results.size());
        assertEquals("user1", results.get(0).id());
        assertEquals("user2", results.get(1).id());

        verify(query).setParameter("query", "john");
        verify(query).setParameter("active", true);
        verify(query).setParameter("excluded_user_id", "current-user");
        verify(query).setParameter("keyset_similarity_score", 0.85);
        verify(query).setParameter("keyset_id", "user123");
    }
}
