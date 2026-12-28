package com.wilton.playground.common.security.queryplan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.protobuf.ListValue;
import com.google.protobuf.Value;
import com.wilton.playground.common.security.queryplan.SqlAttributeMapping.ColumnMapping;
import com.wilton.playground.common.security.queryplan.SqlAttributeMapping.SqlFragmentMapping;
import dev.cerbos.api.v1.engine.Engine;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class SqlQueryPlanAdapterTest {

    @Mock
    private SqlFragmentFactory mockFactory;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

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

    private static Engine.PlanResourcesFilter.Expression.Operand buildExpressionOperand(
            Engine.PlanResourcesFilter.Expression expression) {
        return Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                .setExpression(expression)
                .build();
    }

    @Nested
    class AlwaysAllowedAndDenied {

        @Test
        void alwaysAllowed_returnsAlwaysAllowed() {
            Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                    .setKind(Engine.PlanResourcesFilter.Kind.KIND_ALWAYS_ALLOWED)
                    .build();

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, Map.of(), "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.AlwaysAllowed.class);
        }

        @Test
        void alwaysDenied_returnsAlwaysDenied() {
            Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                    .setKind(Engine.PlanResourcesFilter.Kind.KIND_ALWAYS_DENIED)
                    .build();

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, Map.of(), "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.AlwaysDenied.class);
        }
    }

    @Nested
    class SimpleOperators {

        @Test
        void eqOperator_columnMapping_producesCorrectSql() {
            Engine.PlanResourcesFilter filter = buildConditionalEq("request.resource.attr.visibility", "PUBLIC");

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.visibility", new ColumnMapping("g.visibility"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql()).isEqualTo("g.visibility = :cerbos_p0");
            assertThat(conditional.parameters()).containsExactlyEntriesOf(Map.of("cerbos_p0", "PUBLIC"));
        }

        @Test
        void neOperator_columnMapping_producesCorrectSql() {
            Engine.PlanResourcesFilter.Expression.Operand variableOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setVariable("request.resource.attr.visibility")
                            .build();
            Engine.PlanResourcesFilter.Expression.Operand valueOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setValue(
                                    Value.newBuilder().setStringValue("PRIVATE").build())
                            .build();
            Engine.PlanResourcesFilter.Expression neExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                    .setOperator("ne")
                    .addOperands(variableOp)
                    .addOperands(valueOp)
                    .build();
            Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                    .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                    .setCondition(buildExpressionOperand(neExpr))
                    .build();

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.visibility", new ColumnMapping("g.visibility"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql()).isEqualTo("g.visibility != :cerbos_p0");
            assertThat(conditional.parameters()).containsExactlyEntriesOf(Map.of("cerbos_p0", "PRIVATE"));
        }

        @Test
        void inOperator_columnMapping_producesCorrectSql() {
            Engine.PlanResourcesFilter.Expression.Operand variableOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setVariable("request.resource.attr.visibility")
                            .build();
            Engine.PlanResourcesFilter.Expression.Operand valueOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setValue(Value.newBuilder()
                                    .setListValue(ListValue.newBuilder()
                                            .addValues(Value.newBuilder()
                                                    .setStringValue("PUBLIC")
                                                    .build())
                                            .addValues(Value.newBuilder()
                                                    .setStringValue("FOLLOWERS_ONLY")
                                                    .build())
                                            .build())
                                    .build())
                            .build();
            Engine.PlanResourcesFilter.Expression inExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                    .setOperator("in")
                    .addOperands(variableOp)
                    .addOperands(valueOp)
                    .build();
            Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                    .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                    .setCondition(buildExpressionOperand(inExpr))
                    .build();

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.visibility", new ColumnMapping("g.visibility"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql()).isEqualTo("g.visibility IN (:cerbos_p0)");
            assertThat(conditional.parameters()).containsEntry("cerbos_p0", List.of("PUBLIC", "FOLLOWERS_ONLY"));
        }
    }

    @Nested
    class LogicalOperators {

        @Test
        void andOperator_producesCorrectSql() {
            Engine.PlanResourcesFilter.Expression.Operand eq1 =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("eq")
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setVariable("request.resource.attr.visibility")
                                    .build())
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setValue(Value.newBuilder()
                                            .setStringValue("PUBLIC")
                                            .build())
                                    .build())
                            .build());
            Engine.PlanResourcesFilter.Expression.Operand eq2 =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("eq")
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setVariable("request.resource.attr.status")
                                    .build())
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setValue(Value.newBuilder()
                                            .setStringValue("ACTIVE")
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

            Map<String, SqlAttributeMapping> attrMap = Map.of(
                    "request.resource.attr.visibility", new ColumnMapping("g.visibility"),
                    "request.resource.attr.status", new ColumnMapping("g.status"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql()).isEqualTo("(g.visibility = :cerbos_p0 AND g.status = :cerbos_p1)");
            assertThat(conditional.parameters())
                    .containsAllEntriesOf(Map.of("cerbos_p0", "PUBLIC", "cerbos_p1", "ACTIVE"));
        }

        @Test
        void orOperator_producesCorrectSql() {
            Engine.PlanResourcesFilter.Expression.Operand eq1 =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("eq")
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setVariable("request.resource.attr.visibility")
                                    .build())
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setValue(Value.newBuilder()
                                            .setStringValue("PUBLIC")
                                            .build())
                                    .build())
                            .build());
            Engine.PlanResourcesFilter.Expression.Operand eq2 =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("eq")
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setVariable("request.resource.attr.status")
                                    .build())
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setValue(Value.newBuilder()
                                            .setStringValue("ACTIVE")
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

            Map<String, SqlAttributeMapping> attrMap = Map.of(
                    "request.resource.attr.visibility", new ColumnMapping("g.visibility"),
                    "request.resource.attr.status", new ColumnMapping("g.status"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql()).isEqualTo("(g.visibility = :cerbos_p0 OR g.status = :cerbos_p1)");
            assertThat(conditional.parameters())
                    .containsAllEntriesOf(Map.of("cerbos_p0", "PUBLIC", "cerbos_p1", "ACTIVE"));
        }

        @Test
        void notOperator_producesCorrectSql() {
            Engine.PlanResourcesFilter.Expression.Operand innerEq =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("eq")
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setVariable("request.resource.attr.visibility")
                                    .build())
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setValue(Value.newBuilder()
                                            .setStringValue("PUBLIC")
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

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.visibility", new ColumnMapping("g.visibility"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql()).isEqualTo("NOT (g.visibility = :cerbos_p0)");
            assertThat(conditional.parameters()).containsExactlyEntriesOf(Map.of("cerbos_p0", "PUBLIC"));
        }

        @Test
        void nestedAndOr_producesCorrectSqlWithUniqueParams() {
            Engine.PlanResourcesFilter.Expression.Operand eqVis1 =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("eq")
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setVariable("request.resource.attr.visibility")
                                    .build())
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setValue(Value.newBuilder()
                                            .setStringValue("PUBLIC")
                                            .build())
                                    .build())
                            .build());
            Engine.PlanResourcesFilter.Expression.Operand eqVis2 =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("eq")
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setVariable("request.resource.attr.visibility")
                                    .build())
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setValue(Value.newBuilder()
                                            .setStringValue("FOLLOWERS_ONLY")
                                            .build())
                                    .build())
                            .build());
            Engine.PlanResourcesFilter.Expression.Operand orExprOp =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("or")
                            .addOperands(eqVis1)
                            .addOperands(eqVis2)
                            .build());
            Engine.PlanResourcesFilter.Expression.Operand eqStatus =
                    buildExpressionOperand(Engine.PlanResourcesFilter.Expression.newBuilder()
                            .setOperator("eq")
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setVariable("request.resource.attr.status")
                                    .build())
                            .addOperands(Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                                    .setValue(Value.newBuilder()
                                            .setStringValue("ACTIVE")
                                            .build())
                                    .build())
                            .build());
            Engine.PlanResourcesFilter.Expression andExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                    .setOperator("and")
                    .addOperands(orExprOp)
                    .addOperands(eqStatus)
                    .build();
            Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                    .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                    .setCondition(buildExpressionOperand(andExpr))
                    .build();

            Map<String, SqlAttributeMapping> attrMap = Map.of(
                    "request.resource.attr.visibility", new ColumnMapping("g.visibility"),
                    "request.resource.attr.status", new ColumnMapping("g.status"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql())
                    .isEqualTo("((g.visibility = :cerbos_p0 OR g.visibility = :cerbos_p1) AND g.status = :cerbos_p2)");
            assertThat(conditional.parameters())
                    .containsAllEntriesOf(
                            Map.of("cerbos_p0", "PUBLIC", "cerbos_p1", "FOLLOWERS_ONLY", "cerbos_p2", "ACTIVE"));
        }
    }

    @Nested
    class SqlFragmentMappingTests {

        @Test
        void sqlFragmentMapping_delegatesToFactory() {
            Engine.PlanResourcesFilter filter = buildConditionalEq("request.resource.attr.visibility", "PUBLIC");

            SqlFragment returnedFragment = new SqlFragment(
                    "EXISTS (SELECT 1 FROM t WHERE t.val = :cerbos_p0_sub)", Map.of("cerbos_p0_sub", "PUBLIC"));
            when(mockFactory.create(eq("eq"), eq("PUBLIC"), eq("cerbos_p0"))).thenReturn(returnedFragment);

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.visibility", new SqlFragmentMapping(mockFactory));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql()).isEqualTo("EXISTS (SELECT 1 FROM t WHERE t.val = :cerbos_p0_sub)");
            assertThat(conditional.parameters()).containsExactlyEntriesOf(Map.of("cerbos_p0_sub", "PUBLIC"));

            verify(mockFactory).create("eq", "PUBLIC", "cerbos_p0");
        }
    }

    @Nested
    class ErrorCases {

        @Test
        void unknownAttribute_throwsIllegalArgumentException() {
            Engine.PlanResourcesFilter filter = buildConditionalEq("request.resource.attr.unknown", "value");

            Map<String, SqlAttributeMapping> attrMap = Map.of();

            assertThatThrownBy(() -> SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Unknown attribute");
        }

        @Test
        void unknownOperator_columnMapping_throwsIllegalArgumentException() {
            Engine.PlanResourcesFilter.Expression.Operand variableOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setVariable("request.resource.attr.visibility")
                            .build();
            Engine.PlanResourcesFilter.Expression.Operand valueOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setValue(
                                    Value.newBuilder().setStringValue("PUBLIC").build())
                            .build();
            Engine.PlanResourcesFilter.Expression bogusExpr = Engine.PlanResourcesFilter.Expression.newBuilder()
                    .setOperator("bogus")
                    .addOperands(variableOp)
                    .addOperands(valueOp)
                    .build();
            Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                    .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                    .setCondition(buildExpressionOperand(bogusExpr))
                    .build();

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.visibility", new ColumnMapping("g.visibility"));

            assertThatThrownBy(() -> SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Unknown operator");
        }
    }

    @Nested
    class NumericValues {

        @Test
        void numberValue_wholeNumber_convertsToLong() {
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

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.count", new ColumnMapping("g.count"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.parameters()).containsEntry("cerbos_p0", 42L);
            assertThat(conditional.parameters().get("cerbos_p0")).isInstanceOf(Long.class);
        }
    }

    @Test
    void twoPlansWithTheirOwnPrefixes_nameTheirValuesApart() {
        Map<String, SqlAttributeMapping> attrMap =
                Map.of("request.resource.attr.visibility", new ColumnMapping("g.visibility"));

        SqlFragment first = SqlQueryPlanAdapter.toSql(
                        buildConditionalEq("request.resource.attr.visibility", "PUBLIC"), attrMap, "first")
                .condition();
        SqlFragment second = SqlQueryPlanAdapter.toSql(
                        buildConditionalEq("request.resource.attr.visibility", "PROTECTED"), attrMap, "second")
                .condition();

        assertThat(first).isEqualTo(new SqlFragment("g.visibility = :first_p0", Map.of("first_p0", "PUBLIC")));
        assertThat(second).isEqualTo(new SqlFragment("g.visibility = :second_p0", Map.of("second_p0", "PROTECTED")));
    }

    @Nested
    class BareVariableTests {

        @Test
        void bareVariable_columnMapping_returnsColumnExpressionAsSql() {
            Engine.PlanResourcesFilter.Expression.Operand variableOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setVariable("request.resource.attr.active")
                            .build();
            Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                    .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                    .setCondition(variableOp)
                    .build();

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.active", new ColumnMapping("g.active"));

            SqlQueryPlanResult result = SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos");

            assertThat(result).isInstanceOf(SqlQueryPlanResult.Conditional.class);
            SqlQueryPlanResult.Conditional conditional = (SqlQueryPlanResult.Conditional) result;
            assertThat(conditional.sql()).isEqualTo("g.active");
            assertThat(conditional.parameters()).isEmpty();
        }

        @Test
        void bareVariable_sqlFragmentMapping_throwsIllegalArgumentException() {
            Engine.PlanResourcesFilter.Expression.Operand variableOp =
                    Engine.PlanResourcesFilter.Expression.Operand.newBuilder()
                            .setVariable("request.resource.attr.active")
                            .build();
            Engine.PlanResourcesFilter filter = Engine.PlanResourcesFilter.newBuilder()
                    .setKind(Engine.PlanResourcesFilter.Kind.KIND_CONDITIONAL)
                    .setCondition(variableOp)
                    .build();

            Map<String, SqlAttributeMapping> attrMap =
                    Map.of("request.resource.attr.active", new SqlFragmentMapping(mockFactory));

            assertThatThrownBy(() -> SqlQueryPlanAdapter.toSql(filter, attrMap, "cerbos"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Bare variable is only supported with ColumnMapping");
        }
    }
}
