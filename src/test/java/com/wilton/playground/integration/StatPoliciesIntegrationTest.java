package com.wilton.playground.integration;

import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.CREATE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.DELETE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.UPDATE;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.integration.StatEntryTableIntegrationTest.Column;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

@Tag("conventions")
class StatPoliciesIntegrationTest extends AbstractIntegrationTest {

    private static final Long GROUP_ID = 100L;
    private static final Long LEAGUE_ID = 200L;

    private enum Person {
        OWNER(1L, Map.of()),
        EDITOR(2L, Map.of()),
        GROUP_ADMIN(3L, Map.of(GamePermissionPrincipals.GROUP_ADMIN_IDS, idList(GROUP_ID))),
        LEAGUE_ADMIN(4L, Map.of(GamePermissionPrincipals.LEAGUE_ADMIN_IDS, idList(LEAGUE_ID))),
        PARTICIPANT(5L, Map.of()),
        OTHER_PARTICIPANT(6L, Map.of()),
        STRANGER(7L, Map.of());

        private final Long id;
        private final Map<String, PermissionAttribute> attributes;

        Person(Long id, Map<String, PermissionAttribute> attributes) {
            this.id = id;
            this.attributes = attributes;
        }

        private static PermissionAttribute idList(Long id) {
            return PermissionAttribute.listValue(List.of(PermissionAttribute.stringValue(id.toString())));
        }
    }

    @Autowired
    private PermissionService permissionService;

    @ParameterizedTest
    @EnumSource(Column.class)
    void everyStatPolicyFollowsTheTable(Column column) throws IOException {
        List<String> kinds = statResourceKinds();
        assertThat(kinds).contains("basketball-stats", "football-special-teams-stats");
        boolean staff = column.staffMayEnter();
        boolean player = column.playerMayEnter();

        SoftAssertions.assertSoftly(softly -> {
            for (boolean resultReported : resultReportedValues(column)) {
                TableCheck check = new TableCheck(softly, kinds, column, resultReported);
                check.decides(Person.OWNER, "MANAGER_ONLY", Person.PARTICIPANT, staff);
                check.decides(Person.EDITOR, "MANAGER_ONLY", Person.PARTICIPANT, staff);
                check.decides(Person.GROUP_ADMIN, "MANAGER_ONLY", Person.PARTICIPANT, staff);
                check.decides(Person.LEAGUE_ADMIN, "MANAGER_ONLY", Person.PARTICIPANT, staff);

                check.decides(Person.PARTICIPANT, "OPEN", Person.PARTICIPANT, player);
                check.decides(Person.PARTICIPANT, "OPEN", Person.OTHER_PARTICIPANT, player);
                check.decides(Person.PARTICIPANT, "SELF_REPORT", Person.PARTICIPANT, player);
                check.decides(Person.PARTICIPANT, "SELF_REPORT", Person.OTHER_PARTICIPANT, false);
                check.decides(Person.PARTICIPANT, "MANAGER_ONLY", Person.PARTICIPANT, false);

                check.decides(Person.STRANGER, "OPEN", Person.PARTICIPANT, false);
                check.decides(Person.STRANGER, "SELF_REPORT", Person.STRANGER, false);
            }
        });
    }

    private static List<Boolean> resultReportedValues(Column column) {
        return switch (column) {
            case SCHEDULED_NO_RESULT -> List.of(false);
            case SCHEDULED_RESULT_REPORTED -> List.of(true);
            case IN_PROGRESS, COMPLETE, FINALIZED, CANCELLED, FORFEITED -> List.of(true, false);
        };
    }

    private final class TableCheck {

        private final SoftAssertions softly;
        private final List<String> kinds;
        private final Column column;
        private final boolean resultReported;

        private TableCheck(SoftAssertions softly, List<String> kinds, Column column, boolean resultReported) {
            this.softly = softly;
            this.kinds = kinds;
            this.column = column;
            this.resultReported = resultReported;
        }

        private void decides(Person caller, String statEntryMode, Person target, boolean expected) {
            PermissionPrincipal principal = PermissionPrincipal.builder()
                    .id(caller.id.toString())
                    .roles(Set.of("user"))
                    .attributes(caller.attributes)
                    .build();
            Map<String, PermissionAttribute> game = gameAttributes(statEntryMode, target);
            List<PermissionActionsOnResource> checks = kinds.stream()
                    .map(kind -> new PermissionActionsOnResource(
                            PermissionResource.builder()
                                    .kind(kind)
                                    .id(kind)
                                    .attributes(game)
                                    .build(),
                            CREATE,
                            UPDATE,
                            DELETE))
                    .toList();

            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> decisions =
                    permissionService.hasPermission(principal, checks);

            softly.assertThat(decisions).hasSameSizeAs(kinds);
            decisions.forEach((resource, byAction) -> softly.assertThat(byAction)
                    .as(
                            "%s: %s on the row of %s, %s, %s, result reported: %s",
                            resource.getKind(), caller, target, statEntryMode, column.gameStatus(), resultReported)
                    .isEqualTo(Map.of(CREATE, expected, UPDATE, expected, DELETE, false)));
        }

        private Map<String, PermissionAttribute> gameAttributes(String statEntryMode, Person target) {
            return ResourceAttributeEnrichers.withGameScope(
                            ResourceAttributeEnrichers.statisticContext(
                                    Person.OWNER.id,
                                    List.of(Person.EDITOR.id),
                                    List.of(Person.PARTICIPANT.id, Person.OTHER_PARTICIPANT.id),
                                    column.gameStatus().name(),
                                    resultReported,
                                    statEntryMode,
                                    target.id),
                            GROUP_ID,
                            LEAGUE_ID)
                    .enrich();
        }
    }

    private static List<String> statResourceKinds() throws IOException {
        try (Stream<Path> files = Files.list(Path.of("cerbos/policies"))) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith("_stats.yaml"))
                    .map(name -> name.replace(".yaml", "").replace('_', '-'))
                    .toList();
        }
    }
}
