package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.SecurityUtil;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.Yaml;

@Tag("conventions")
class SelfJoinOrganizerPolicyConventionsTest {

    private static final Path POLICY = Path.of("cerbos/policies/game_side.yaml");

    private static final Set<String> TARGET_IS_THE_CALLER = Set.of(
            "request.resource.attr.target_user_id==request.principal.id",
            "request.principal.id==request.resource.attr.target_user_id");

    private static final Set<String> ORGANIZER_ROLES =
            Set.of("game_organizer", "game_group_admin", "game_league_admin");

    private static final Set<String> SYSTEM_PRINCIPAL_ROLES = SecurityUtil.convertPlaygroundUserToPermissionPrincipal(
                    SecurityUtil.getSystemUser())
            .getRoles();

    private static final String CAPTAIN_OF_A_LEAGUE_TEAM = "game_side_captain";

    @ParameterizedTest
    @ValueSource(strings = {"create", "delete"})
    void theRolesThatMayActOnASideForSomeoneElseAreExactlyTheOrganizers(String action) throws IOException {
        assertRolesAllowedOnAnotherPerson(action, ORGANIZER_ROLES);
    }

    @ParameterizedTest
    @ValueSource(strings = {"add_user", "remove_user"})
    void besidesTheOrganizers_onlyTheCaptainOfALeagueTeam_mayAddOrRemoveSomeoneElse(String action) throws IOException {
        Set<String> roles = new TreeSet<>(ORGANIZER_ROLES);
        roles.add(CAPTAIN_OF_A_LEAGUE_TEAM);
        assertRolesAllowedOnAnotherPerson(action, roles);
    }

    private static void assertRolesAllowedOnAnotherPerson(String action, Set<String> roles) throws IOException {
        assertThat(rolesAllowedOnAnotherPerson(action))
                .as(
                        "Roles allowed %s on someone other than the caller in %s. SelfJoinAcrossABlock refuses a"
                                + " self-join across a block with every organizer (the owner and the editors, also where"
                                + " they no longer run the game, and GameParentAdmins.adminIds); update"
                                + " SelfJoinAcrossABlock and GameParentAdmins to match the policy. The captain of a"
                                + " league team is no organizer: nobody joins a league game by themselves, so"
                                + " no such join has to be stopped for a captain.",
                        action, POLICY)
                .containsExactlyInAnyOrderElementsOf(roles);
    }

    private static Set<String> rolesAllowedOnAnotherPerson(String action) throws IOException {
        Map<String, Object> document = new Yaml().load(Files.readString(POLICY));
        Set<String> roles = new TreeSet<>();
        for (Object item : list(map(document.get("resourcePolicy")).get("rules"))) {
            Map<String, Object> rule = map(item);
            List<String> actions = list(rule.get("actions"));
            Map<String, Object> condition = map(rule.getOrDefault("condition", Map.of()));
            if ("EFFECT_ALLOW".equals(rule.get("effect"))
                    && (actions.contains(action) || actions.contains("*"))
                    && !pinsTheTargetToTheCaller(condition.get("match"))) {
                roles.addAll(list(rule.getOrDefault("roles", List.of())));
                roles.addAll(list(rule.getOrDefault("derivedRoles", List.of())));
            }
        }
        roles.removeAll(SYSTEM_PRINCIPAL_ROLES);
        return roles;
    }

    private static boolean pinsTheTargetToTheCaller(Object match) {
        if (!(match instanceof Map<?, ?> node)) {
            return false;
        }
        if (node.get("expr") instanceof String expr) {
            return !expr.contains("||")
                    && Arrays.stream(expr.split("&&"))
                            .anyMatch(conjunct -> TARGET_IS_THE_CALLER.contains(conjunct.replaceAll("\\s", "")));
        }
        if (node.get("all") instanceof Map<?, ?> all) {
            return list(all.get("of")).stream()
                    .anyMatch(SelfJoinOrganizerPolicyConventionsTest::pinsTheTargetToTheCaller);
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> list(Object value) {
        return (List<T>) value;
    }
}
