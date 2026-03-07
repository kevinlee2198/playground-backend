package com.wilton.playground.common.security.queryplan;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.protobuf.ListValue;
import com.google.protobuf.Value;
import com.wilton.playground.common.security.queryplan.AttributeMapping.PathMapping;
import com.wilton.playground.common.security.queryplan.AttributeMapping.PredicateMapping;
import dev.cerbos.api.v1.engine.Engine;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;

public class JpaQueryPlanAdapterTest {

    // Test entity placeholder
    private static class TestEntity {}

    // Helper to build an eq expression with variable and string value
    private static Engine.PlanResourcesFilter buildConditionalEq(String variableName, String value) {
        Engine.PlanResourcesFilter.Expression.Operand variableOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setVariable(variableName)
                        .build();
        Engine.PlanResourcesFilter.Expression.Operand valueOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setValue(Value.newBuilder().setStringValue(value).build())
                        .build();
        Engine.PlanResourcesFilter.Expression eqExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("eq")
                .addOperands(variableOp)
                .addOperands(valueOp)
                .build();
        return Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setExpression(eqExpr)
                        .build())
                .build();
    }

    // Helper to build a single expression operand
    private static Engine.PlanResourcesFilter.Expression.Operand buildExpressionOperand(
            Engine.PlanResourcesFilter.Expression expression) {
        return Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                .setExpression(expression)
                .build();
    }

    @Test
    void alwaysAllowed_returnsAlwaysAllowed() {
        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_ALWAYS_ALLOWED)
                .build();

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, Map.of(), Map.of());

        assertInstanceOf(QueryPlanResult.AlwaysAllowed.class, result);
    }

    @Test
    void alwaysDenied_returnsAlwaysDenied() {
        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_ALWAYS_DENIED)
                .build();

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, Map.of(), Map.of());

        assertInstanceOf(QueryPlanResult.AlwaysDenied.class, result);
    }

    @Test
    @SuppressWarnings("unchecked")
    void conditional_eqOperator_returnsConditionalWithSpec() {
        Engine.PlanResourcesFilter filter = buildConditionalEq("request.resource.attr.owner", "user1");

        Path<Object> path = mock(Path.class);
        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.owner", new PathMapping<>(root -> path));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());

        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        QueryPlanResult.Conditional<TestEntity> conditional = (QueryPlanResult.Conditional<TestEntity>) result;
        Specification<TestEntity> spec = conditional.specification();
        assertNotNull(spec);

        Root<TestEntity> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        spec.toPredicate(root, query, cb);
        verify(cb).equal(path, "user1");
    }

    @Test
    void conditional_notInOperator_returnsConditional() {
        // not(in(variable, [val1, val2]))
        Engine.PlanResourcesFilter.Expression.Operand variableOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setVariable("request.resource.attr.status")
                        .build();
        Engine.PlanResourcesFilter.Expression.Operand valueOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setValue(Value.newBuilder()
                                .setListValue(ListValue.newBuilder()
                                        .addValues(Value.newBuilder()
                                                .setStringValue("active")
                                                .build())
                                        .addValues(Value.newBuilder()
                                                .setStringValue("pending")
                                                .build())
                                        .build())
                                .build())
                        .build();
        Engine.PlanResourcesFilter.Expression inExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("in")
                .addOperands(variableOp)
                .addOperands(valueOp)
                .build();
        Engine.PlanResourcesFilter.Expression notExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("not")
                .addOperands(buildExpressionOperand(inExpr))
                .build();

        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(buildExpressionOperand(notExpr))
                .build();

        @SuppressWarnings("unchecked")
        Path<Object> path = mock(Path.class);
        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.status", new PathMapping<>(root -> path));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());

        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        assertNotNull(((QueryPlanResult.Conditional<TestEntity>) result).specification());
    }

    @Test
    @SuppressWarnings("unchecked")
    void conditional_andOperator_returnsConditional() {
        // and(eq(var1, val1), eq(var2, val2))
        Engine.PlanResourcesFilter.Expression.Operand eq1 =
                buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                        .setOperator("eq")
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setVariable("request.resource.attr.owner")
                                .build())
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setValue(Value.newBuilder()
                                        .setStringValue("user1")
                                        .build())
                                .build())
                        .build());
        Engine.PlanResourcesFilter.Expression.Operand eq2 =
                buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                        .setOperator("eq")
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setVariable("request.resource.attr.region")
                                .build())
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setValue(Value.newBuilder()
                                        .setStringValue("us-east")
                                        .build())
                                .build())
                        .build());
        Engine.PlanResourcesFilter.Expression andExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("and")
                .addOperands(eq1)
                .addOperands(eq2)
                .build();

        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(buildExpressionOperand(andExpr))
                .build();

        Path<Object> path1 = mock(Path.class);
        Path<Object> path2 = mock(Path.class);
        Map<String, AttributeMapping<TestEntity>> attrMap = Map.of(
                "request.resource.attr.owner", new PathMapping<>(root -> path1),
                "request.resource.attr.region", new PathMapping<>(root -> path2));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());

        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        Specification<TestEntity> spec = ((QueryPlanResult.Conditional<TestEntity>) result).specification();

        Root<TestEntity> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        spec.toPredicate(root, query, cb);
        verify(cb).equal(path1, "user1");
        verify(cb).equal(path2, "us-east");
        verify(cb).and(any(Predicate[].class));
    }

    @Test
    void conditional_orOperator_returnsConditional() {
        Engine.PlanResourcesFilter.Expression.Operand eq1 =
                buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                        .setOperator("eq")
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setVariable("request.resource.attr.owner")
                                .build())
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setValue(Value.newBuilder()
                                        .setStringValue("user1")
                                        .build())
                                .build())
                        .build());
        Engine.PlanResourcesFilter.Expression.Operand eq2 =
                buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                        .setOperator("eq")
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setVariable("request.resource.attr.owner")
                                .build())
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setValue(Value.newBuilder()
                                        .setStringValue("user2")
                                        .build())
                                .build())
                        .build());
        Engine.PlanResourcesFilter.Expression orExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("or")
                .addOperands(eq1)
                .addOperands(eq2)
                .build();

        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(buildExpressionOperand(orExpr))
                .build();

        @SuppressWarnings("unchecked")
        Path<Object> path = mock(Path.class);
        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.owner", new PathMapping<>(root -> path));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());

        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        Specification<TestEntity> spec = ((QueryPlanResult.Conditional<TestEntity>) result).specification();

        @SuppressWarnings("unchecked")
        Root<TestEntity> root = mock(Root.class);
        @SuppressWarnings("unchecked")
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        spec.toPredicate(root, query, cb);
        verify(cb).or(any(Predicate[].class));
    }

    @Test
    void conditional_notOperator_returnsConditional() {
        Engine.PlanResourcesFilter.Expression.Operand innerEq =
                buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                        .setOperator("eq")
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setVariable("request.resource.attr.owner")
                                .build())
                        .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                .setValue(Value.newBuilder()
                                        .setStringValue("user1")
                                        .build())
                                .build())
                        .build());
        Engine.PlanResourcesFilter.Expression notExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("not")
                .addOperands(innerEq)
                .build();

        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(buildExpressionOperand(notExpr))
                .build();

        @SuppressWarnings("unchecked")
        Path<Object> path = mock(Path.class);
        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.owner", new PathMapping<>(root -> path));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());

        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        Specification<TestEntity> spec = ((QueryPlanResult.Conditional<TestEntity>) result).specification();

        @SuppressWarnings("unchecked")
        Root<TestEntity> root = mock(Root.class);
        @SuppressWarnings("unchecked")
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Predicate innerPredicate = mock(Predicate.class);
        when(cb.equal(path, "user1")).thenReturn(innerPredicate);

        spec.toPredicate(root, query, cb);
        verify(cb).not(innerPredicate);
    }

    @Test
    void unknownAttribute_throwsIllegalArgument() {
        Engine.PlanResourcesFilter filter = buildConditionalEq("request.resource.attr.unknown", "value");

        Map<String, AttributeMapping<TestEntity>> attrMap = Map.of();

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());

        // The IllegalArgumentException is thrown when the Specification is evaluated
        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        QueryPlanResult.Conditional<TestEntity> conditional = (QueryPlanResult.Conditional<TestEntity>) result;
        Specification<TestEntity> spec = conditional.specification();

        @SuppressWarnings("unchecked")
        Root<TestEntity> root = mock(Root.class);
        @SuppressWarnings("unchecked")
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        assertThrows(IllegalArgumentException.class, () -> spec.toPredicate(root, query, cb));
    }

    @Test
    void unknownOperator_throwsIllegalArgument() {
        Engine.PlanResourcesFilter.Expression.Operand variableOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setVariable("request.resource.attr.owner")
                        .build();
        Engine.PlanResourcesFilter.Expression.Operand valueOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setValue(Value.newBuilder().setStringValue("user1").build())
                        .build();
        Engine.PlanResourcesFilter.Expression unknownExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("like")
                .addOperands(variableOp)
                .addOperands(valueOp)
                .build();

        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(buildExpressionOperand(unknownExpr))
                .build();

        @SuppressWarnings("unchecked")
        Path<Object> path = mock(Path.class);
        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.owner", new PathMapping<>(root -> path));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());

        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        QueryPlanResult.Conditional<TestEntity> conditional = (QueryPlanResult.Conditional<TestEntity>) result;
        Specification<TestEntity> spec = conditional.specification();

        @SuppressWarnings("unchecked")
        Root<TestEntity> root = mock(Root.class);
        @SuppressWarnings("unchecked")
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        assertThrows(IllegalArgumentException.class, () -> spec.toPredicate(root, query, cb));
    }

    @Test
    @SuppressWarnings("unchecked")
    void predicateMapping_delegatesToFactory() {
        Engine.PlanResourcesFilter filter = buildConditionalEq("request.resource.attr.owner", "user1");

        PredicateFactory<TestEntity> factory = mock(PredicateFactory.class);
        Predicate mockPredicate = mock(Predicate.class);
        when(factory.create(any(), any(), any(), any())).thenReturn(mockPredicate);

        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.owner", new PredicateMapping<>(factory));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());

        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        QueryPlanResult.Conditional<TestEntity> conditional = (QueryPlanResult.Conditional<TestEntity>) result;
        Specification<TestEntity> spec = conditional.specification();

        Root<TestEntity> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        Predicate predicate = spec.toPredicate(root, query, cb);

        assertNotNull(predicate);
        verify(factory).create(eq(cb), eq(root), eq("eq"), eq("user1"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void operatorOverride_usesCustomOperator() {
        Engine.PlanResourcesFilter.Expression.Operand variableOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setVariable("request.resource.attr.name")
                        .build();
        Engine.PlanResourcesFilter.Expression.Operand valueOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setValue(Value.newBuilder().setStringValue("%test%").build())
                        .build();
        Engine.PlanResourcesFilter.Expression likeExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("like")
                .addOperands(variableOp)
                .addOperands(valueOp)
                .build();

        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(buildExpressionOperand(likeExpr))
                .build();

        Path<Object> path = mock(Path.class);
        Path<String> stringPath = mock(Path.class);
        when(path.as(String.class)).thenReturn(stringPath);
        Predicate likePredicate = mock(Predicate.class);
        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.name", new PathMapping<>(root -> path));

        OperatorFunction likeOp = (cb, p, value) -> cb.like(p.as(String.class), (String) value);
        Map<String, OperatorFunction> overrides = Map.of("like", likeOp);

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, overrides);

        assertInstanceOf(QueryPlanResult.Conditional.class, result);
        Specification<TestEntity> spec = ((QueryPlanResult.Conditional<TestEntity>) result).specification();

        Root<TestEntity> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        when(cb.like(stringPath, "%test%")).thenReturn(likePredicate);

        spec.toPredicate(root, query, cb);
        verify(cb).like(stringPath, "%test%");
    }

    @Test
    @SuppressWarnings("unchecked")
    void numericValue_convertsToLongForWholeNumbers() {
        Engine.PlanResourcesFilter.Expression.Operand variableOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setVariable("request.resource.attr.count")
                        .build();
        Engine.PlanResourcesFilter.Expression.Operand valueOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setValue(Value.newBuilder().setNumberValue(42.0).build())
                        .build();
        Engine.PlanResourcesFilter.Expression eqExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                .setOperator("eq")
                .addOperands(variableOp)
                .addOperands(valueOp)
                .build();

        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(buildExpressionOperand(eqExpr))
                .build();

        Path<Object> path = mock(Path.class);
        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.count", new PathMapping<>(root -> path));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());
        Specification<TestEntity> spec = ((QueryPlanResult.Conditional<TestEntity>) result).specification();

        Root<TestEntity> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        spec.toPredicate(root, query, cb);
        verify(cb).equal(path, 42L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void bareVariable_treatedAsBooleanPathCheck() {
        Engine.PlanResourcesFilter.Expression.Operand variableOp =
                Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                        .setVariable("request.resource.attr.active")
                        .build();

        Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                .setCondition(variableOp)
                .build();

        Path<Object> path = mock(Path.class);
        Path<Boolean> boolPath = mock(Path.class);
        when(path.as(Boolean.class)).thenReturn(boolPath);
        Map<String, AttributeMapping<TestEntity>> attrMap =
                Map.of("request.resource.attr.active", new PathMapping<>(root -> path));

        QueryPlanResult<TestEntity> result = JpaQueryPlanAdapter.toSpecification(filter, attrMap, Map.of());
        Specification<TestEntity> spec = ((QueryPlanResult.Conditional<TestEntity>) result).specification();

        Root<TestEntity> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        spec.toPredicate(root, query, cb);
        verify(cb).isTrue(boolPath);
    }
}
