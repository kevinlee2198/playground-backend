package com.wilton.playground.integration;

import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.CREATE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.DELETE;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.READ;
import static com.wilton.playground.common.security.service.dto.PlaygroundResourceAction.UPDATE;

import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.core.domain.GameBelongsTo;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.integration.StatEntryTableIntegrationTest.Column;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

@Tag("conventions")
class StatPolicyIntegrationTest extends AbstractIntegrationTest {

    private static final Long GROUP_ID = 100L;
    private static final Long LEAGUE_ID = 200L;

    private enum Person {
        OWNER(1L, "user", Map.of()),
        EDITOR(2L, "user", Map.of()),
        OWNER_IN_THE_GROUP(1L, "user", Map.of(GamePermissionPrincipals.GROUP_MEMBER_IDS, idList(GROUP_ID))),
        EDITOR_IN_THE_GROUP(2L, "user", Map.of(GamePermissionPrincipals.GROUP_MEMBER_IDS, idList(GROUP_ID))),
        GROUP_ADMIN(3L, "user", Map.of(GamePermissionPrincipals.GROUP_ADMIN_IDS, idList(GROUP_ID))),
        LEAGUE_ADMIN(4L, "user", Map.of(GamePermissionPrincipals.LEAGUE_ADMIN_IDS, idList(LEAGUE_ID))),
        PARTICIPANT(5L, "user", Map.of()),
        OTHER_PARTICIPANT(6L, "user", Map.of()),
        STRANGER(7L, "user", Map.of()),
        SIGNED_OUT(-1L, "anonymous", Map.of());

        private final Long id;
        private final String role;
        private final Map<String, PermissionAttribute> attributes;

        Person(Long id, String role, Map<String, PermissionAttribute> attributes) {
            this.id = id;
            this.role = role;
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
    void everyoneMayRead_andEntryFollowsTheTable(Column column) {
        boolean staff = column.staffMayEnter();
        boolean player = column.athleteMayEnter();

        SoftAssertions.assertSoftly(softly -> {
            for (boolean resultReported : resultReportedValues(column)) {
                TableCheck check = new TableCheck(softly, column, resultReported);
                check.mayEnterAsStaff(Person.OWNER, GameBelongsTo.NOTHING, staff);
                check.mayEnterAsStaff(Person.EDITOR, GameBelongsTo.NOTHING, staff);
                check.mayEnterAsStaff(Person.OWNER_IN_THE_GROUP, GameBelongsTo.GROUP, staff);
                check.mayEnterAsStaff(Person.EDITOR_IN_THE_GROUP, GameBelongsTo.GROUP, staff);
                check.mayEnterAsStaff(Person.GROUP_ADMIN, GameBelongsTo.GROUP, staff);
                check.mayEnterAsStaff(Person.LEAGUE_ADMIN, GameBelongsTo.SEASON, staff);

                check.mayEnterAsStaff(Person.OWNER, GameBelongsTo.GROUP, false);
                check.mayEnterAsStaff(Person.EDITOR, GameBelongsTo.GROUP, false);
                check.mayEnterAsStaff(Person.OWNER, GameBelongsTo.SEASON, false);
                check.mayEnterAsStaff(Person.EDITOR, GameBelongsTo.SEASON, false);

                check.mayEnter(Person.PARTICIPANT, "OPEN", Person.PARTICIPANT, player);
                check.mayEnter(Person.PARTICIPANT, "OPEN", Person.OTHER_PARTICIPANT, player);
                check.mayEnter(Person.PARTICIPANT, "SELF_REPORT", Person.PARTICIPANT, player);
                check.mayEnter(Person.PARTICIPANT, "SELF_REPORT", Person.OTHER_PARTICIPANT, false);
                check.mayEnter(Person.PARTICIPANT, "MANAGER_ONLY", Person.PARTICIPANT, false);

                check.mayEnter(Person.STRANGER, "OPEN", Person.PARTICIPANT, false);
                check.mayEnter(Person.STRANGER, "SELF_REPORT", Person.STRANGER, false);
                check.mayEnter(Person.SIGNED_OUT, "OPEN", Person.PARTICIPANT, false);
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
        private final Column column;
        private final boolean resultReported;

        private TableCheck(SoftAssertions softly, Column column, boolean resultReported) {
            this.softly = softly;
            this.column = column;
            this.resultReported = resultReported;
        }

        private void mayEnterAsStaff(Person caller, GameBelongsTo belongsTo, boolean expected) {
            mayEnter(caller, belongsTo, "MANAGER_ONLY", Person.PARTICIPANT, expected);
        }

        private void mayEnter(Person caller, String statEntryMode, Person target, boolean expected) {
            for (GameBelongsTo belongsTo : GameBelongsTo.values()) {
                mayEnter(caller, belongsTo, statEntryMode, target, expected);
            }
        }

        private void mayEnter(
                Person caller, GameBelongsTo belongsTo, String statEntryMode, Person target, boolean expected) {
            PermissionPrincipal principal = PermissionPrincipal.builder()
                    .id(caller.id.toString())
                    .roles(Set.of(caller.role))
                    .attributes(caller.attributes)
                    .build();
            PermissionResource row = PermissionResource.builder()
                    .kind("athlete_stats")
                    .id("row")
                    .attributes(gameAttributes(belongsTo, statEntryMode, target))
                    .build();

            softly.assertThat(permissionService.hasPermission(
                            principal, new PermissionActionsOnResource(row, READ, CREATE, UPDATE, DELETE)))
                    .as(
                            "%s on the row of %s, game of %s, %s, %s, result reported: %s",
                            caller, target, belongsTo, statEntryMode, column.gameStatus(), resultReported)
                    .isEqualTo(Map.of(READ, true, CREATE, expected, UPDATE, expected, DELETE, false));
        }

        private Map<String, PermissionAttribute> gameAttributes(
                GameBelongsTo belongsTo, String statEntryMode, Person target) {
            return ResourceAttributeEnrichers.withGameScope(
                            ResourceAttributeEnrichers.statisticContext(
                                    Person.OWNER.id,
                                    List.of(Person.EDITOR.id),
                                    List.of(Person.PARTICIPANT.id, Person.OTHER_PARTICIPANT.id),
                                    column.gameStatus().name(),
                                    resultReported,
                                    statEntryMode,
                                    target.id),
                            belongsTo == GameBelongsTo.GROUP ? GROUP_ID : null,
                            belongsTo == GameBelongsTo.SEASON ? LEAGUE_ID : null)
                    .enrich();
        }
    }
}
