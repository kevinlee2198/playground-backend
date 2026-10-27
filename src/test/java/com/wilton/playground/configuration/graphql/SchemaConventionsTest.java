package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.AbstractIntegrationTest;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLFieldsContainer;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLTypeUtil;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.execution.GraphQlSource;

/** Structural conventions every schema change must keep, checked against the loaded schema. */
class SchemaConventionsTest extends AbstractIntegrationTest {

    /**
     * Every object/interface field whose unwrapped type is {@code League}, {@code Group} or {@code Owner},
     * keyed {@code "Type.field"}, with why its value is safe to return:
     *
     * <ul>
     *   <li>{@code GATED} — the resolver runs the owner's read check itself and returns null when denied.
     *   <li>{@code PARENT_GATED} — the parent is only reachable through the owner, so it is already read.
     *   <li>{@code MUTATION_RESPONSE} — the mutation that produced it authorized the caller on the owner.
     *   <li>{@code CONNECTION} — the connection's owner-level query already filtered the nodes.
     * </ul>
     */
    static final Map<String, String> LEAGUE_GROUP_OWNER_FIELDS = Map.ofEntries(
            Map.entry("Game.league", "GATED"),
            Map.entry("Game.group", "GATED"),
            Map.entry("LeagueMembership.league", "GATED"),
            Map.entry("GroupMembership.group", "GATED"),
            Map.entry("Query.league", "GATED"),
            Map.entry("Query.group", "GATED"),
            Map.entry("LeagueMemberAddedNotification.league", "GATED"),
            Map.entry("LeagueMemberRemovedNotification.league", "GATED"),
            Map.entry("GroupMemberAddedNotification.group", "GATED"),
            Map.entry("GroupMemberRemovedNotification.group", "GATED"),
            Map.entry("Season.league", "PARENT_GATED"),
            Map.entry("LeaguePlayer.league", "PARENT_GATED"),
            Map.entry("GameSeries.group", "PARENT_GATED"),
            Map.entry("GroupPlayer.group", "PARENT_GATED"),
            Map.entry("CreateLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("UpdateLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("ArchiveLeagueResponse.league", "MUTATION_RESPONSE"),
            Map.entry("CreateGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("UpdateGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("ArchiveGroupResponse.group", "MUTATION_RESPONSE"),
            Map.entry("LeagueEdge.node", "CONNECTION"),
            Map.entry("GroupEdge.node", "CONNECTION"));

    private static final Set<String> GATED_TYPE_NAMES = Set.of("League", "Group", "Owner");

    @Autowired
    private GraphQlSource graphQlSource;

    @Nested
    class ReadGatedFields {

        @Test
        void everyLeagueGroupOrOwnerTypedFieldIsClassified() {
            Set<String> found = new HashSet<>();
            for (GraphQLNamedType type : graphQlSource.schema().getAllTypesAsList()) {
                if (!(type instanceof GraphQLFieldsContainer container)
                        || type.getName().startsWith("__")) {
                    continue;
                }
                for (GraphQLFieldDefinition field : container.getFieldDefinitions()) {
                    String fieldType =
                            GraphQLTypeUtil.unwrapAll(field.getType()).getName();
                    if (GATED_TYPE_NAMES.contains(fieldType)) {
                        found.add(container.getName() + "." + field.getName());
                    }
                }
            }

            assertThat(found)
                    .as("A League/Group/Owner-typed field was added or removed: classify it in"
                            + " LEAGUE_GROUP_OWNER_FIELDS (and gate its resolver if it is GATED)")
                    .containsExactlyInAnyOrderElementsOf(LEAGUE_GROUP_OWNER_FIELDS.keySet());
        }
    }
}
