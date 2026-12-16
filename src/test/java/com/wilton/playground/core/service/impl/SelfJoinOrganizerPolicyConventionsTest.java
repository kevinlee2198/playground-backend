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
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.yaml.snakeyaml.Yaml;

class SelfJoinOrganizerPolicyConventionsTest {

    private static final Path POLICIES = Path.of("cerbos/policies");

    private static final Set<String> ORGANIZER_ROLES =
            Set.of("game_owner", "game_editor", "game_group_admin", "game_league_admin");

    private static final Set<String> SYSTEM_PRINCIPAL_ROLES = SecurityUtil.convertPlaygroundUserToPermissionPrincipal(
                    SecurityUtil.getSystemUser())
            .getRoles();

    @ParameterizedTest
    @CsvSource({
        "team_instance.yaml, remove_user, target_user_id",
        "individual_participant.yaml, delete, participant_user_id"
    })
    void theRolesThatMayRemoveSomeoneElseAreExactlyTheOrganizers(String policy, String action, String targetAttribute)
            throws IOException {
        assertThat(rolesAllowedOnAnotherPerson(POLICIES.resolve(policy), action, targetAttribute))
                .as(
                        "Roles allowed %s on someone other than the caller in %s. SelfJoinAcrossABlock refuses a"
                                + " self-join across a block with exactly these people (the owner, the editors and"
                                + " GameParentAdmins.adminIds); update SelfJoinAcrossABlock and GameParentAdmins to"
                                + " match the policy.",
                        action, policy)
                .containsExactlyInAnyOrderElementsOf(ORGANIZER_ROLES);
    }

    private static Set<String> rolesAllowedOnAnotherPerson(Path policy, String action, String targetAttribute)
            throws IOException {
        Map<String, Object> document = new Yaml().load(Files.readString(policy));
        Set<String> roles = new TreeSet<>();
        for (Object item : list(map(document.get("resourcePolicy")).get("rules"))) {
            Map<String, Object> rule = map(item);
            List<Object> actions = list(rule.get("actions"));
            if ("EFFECT_ALLOW".equals(rule.get("effect"))
                    && (actions.contains(action) || actions.contains("*"))
                    && !pinsTheTargetToTheCaller(match(rule), targetAttribute)) {
                list(rule.getOrDefault("roles", List.of())).forEach(role -> roles.add((String) role));
                list(rule.getOrDefault("derivedRoles", List.of())).forEach(role -> roles.add((String) role));
            }
        }
        roles.removeAll(SYSTEM_PRINCIPAL_ROLES);
        return roles;
    }

    private static @Nullable Object match(Map<String, Object> rule) {
        Object condition = rule.get("condition");
        return condition == null ? null : map(condition).get("match");
    }

    private static boolean pinsTheTargetToTheCaller(@Nullable Object match, String targetAttribute) {
        if (match == null) {
            return false;
        }
        Map<String, Object> node = map(match);
        if (node.get("expr") instanceof String expr) {
            String target = Pattern.quote("request.resource.attr." + targetAttribute);
            String caller = Pattern.quote("request.principal.id");
            Pattern pin = Pattern.compile("%1$s\\s*==\\s*%2$s|%2$s\\s*==\\s*%1$s".formatted(target, caller));
            return !expr.contains("||")
                    && Arrays.stream(expr.split("&&"))
                            .anyMatch(conjunct -> pin.matcher(conjunct.strip()).matches());
        }
        if (node.get("all") instanceof Map<?, ?> all) {
            return list(all.get("of")).stream().anyMatch(child -> pinsTheTargetToTheCaller(child, targetAttribute));
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object value) {
        return (List<Object>) value;
    }
}
