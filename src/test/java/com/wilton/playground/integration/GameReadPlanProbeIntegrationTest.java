package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.Value;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import dev.cerbos.api.v1.engine.Engine.PlanResourcesFilter.Expression;
import dev.cerbos.api.v1.engine.Engine.PlanResourcesFilter.Expression.Operand;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameReadPlanProbeIntegrationTest extends AbstractIntegrationTest {

    private static final String GAME_VISIBILITY = "request.resource.attr.game_visibility";
    private static final String LINK_ACCESS = "request.resource.attr.link_access";

    @Autowired
    private PermissionService permissionService;

    private record Leaf(String operator, String variable, Value value) {}

    @Test
    void readPlan_carriesTheAudienceUnderNe_andLinkAccessUnderEqTrue() {
        PermissionPrincipal signedIn =
                PermissionPrincipal.builder().id("42").roles(Set.of("user")).build();

        PlanResourcesResult plan = permissionService.planResources(signedIn, "game", "read");

        Operand condition = plan.getCondition().orElseThrow();
        List<Leaf> leaves = new ArrayList<>();
        collectLeaves(condition, leaves);
        String shape = shapeOf(condition);

        assertThat(leaves.stream().filter(leaf -> leaf.variable().equals(GAME_VISIBILITY)))
                .as(shape)
                .containsExactlyInAnyOrder(
                        new Leaf(
                                "ne",
                                GAME_VISIBILITY,
                                Value.newBuilder().setStringValue("PRIVATE").build()),
                        new Leaf(
                                "ne",
                                GAME_VISIBILITY,
                                Value.newBuilder().setStringValue("LINK").build()));
        assertThat(leaves.stream().filter(leaf -> leaf.variable().equals(LINK_ACCESS)))
                .as(shape)
                .containsExactly(new Leaf(
                        "eq", LINK_ACCESS, Value.newBuilder().setBoolValue(true).build()));
    }

    private static void collectLeaves(Operand operand, List<Leaf> out) {
        if (!operand.hasExpression()) {
            return;
        }
        Expression expression = operand.getExpression();
        Value value = expression.getOperandsList().stream()
                .filter(Operand::hasValue)
                .map(Operand::getValue)
                .findFirst()
                .orElse(null);
        for (Operand child : expression.getOperandsList()) {
            if (child.hasVariable()) {
                out.add(new Leaf(expression.getOperator(), child.getVariable(), value));
            } else {
                collectLeaves(child, out);
            }
        }
    }

    private static String shapeOf(Operand operand) {
        if (operand.hasVariable()) {
            return operand.getVariable();
        }
        if (operand.hasValue()) {
            return "value";
        }
        List<String> children = operand.getExpression().getOperandsList().stream()
                .map(GameReadPlanProbeIntegrationTest::shapeOf)
                .toList();
        return operand.getExpression().getOperator() + "(" + String.join(", ", children) + ")";
    }
}
