package com.wilton.playground.integration;

import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * Shared casual-group seeding for integration tests, all through GraphQL mutations issued by one group
 * creator. Extend this class with new methods rather than adding another group fixture.
 */
final class GroupTestFixtures {

    private final HttpGraphQlTester creator;

    GroupTestFixtures(HttpGraphQlTester creator) {
        this.creator = creator;
    }

    String createGroup(String name) {
        return creator.document("""
                        mutation { createGroup(input: { name: "%s", timezone: "America/New_York" }) {
                          ... on CreateGroupResponse { group { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
    }

    void addGroupMember(String groupId, Long userId) {
        creator.document("""
                        mutation { addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename } }
                        """.formatted(groupId, userId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
    }

    void promoteToGroupAdmin(String groupId, Long userId) {
        creator.document("""
                        mutation { promoteToGroupAdmin(input: { groupId: %s, userId: %d }) { __typename } }
                        """.formatted(groupId, userId))
                .execute()
                .path("promoteToGroupAdmin.__typename")
                .entity(String.class)
                .isEqualTo("PromoteToGroupAdminResponse");
    }
}
