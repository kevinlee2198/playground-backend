package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameMemberIntegrationTest extends AbstractIntegrationTest {

    private String createBasketballGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            description: "Pickup game",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) {
                            ... on CreateGameResponse {
                              game {
                                id
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String addGameEditorAndGetId(HttpGraphQlTester tester, String gameId, Long userId) {
        return tester.document("""
                        mutation {
                          addGameEditor(input: { gameId: %s, userId: %d }) {
                            ... on AddGameEditorResponse {
                              gameMember {
                                id
                              }
                            }
                          }
                        }
                        """.formatted(gameId, userId))
                .execute()
                .path("addGameEditor.gameMember.id")
                .entity(String.class)
                .get();
    }

    private void expectForbidden(HttpGraphQlTester.Response response) {
        response.errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
    }

    @Nested
    class AddEditor {

        private static final String OWNER_SUB = "owner-add-editor-test";
        private static final String EDITOR_SUB = "editor-add-editor-test";
        private static final String USER3_SUB = "user3-add-editor-test";
        private static final String NON_MEMBER_SUB = "non-member-add-editor-test";

        @Test
        void owner_canAddEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_SUB);

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            Long editorId = getCurrentUserId(editorTester);

            ownerTester
                    .document("""
                            mutation {
                              addGameEditor(input: { gameId: %s, userId: %d }) {
                                __typename
                                ... on AddGameEditorResponse {
                                  gameMember {
                                    id
                                    role
                                    user {
                                      id
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, editorId))
                    .execute()
                    .path("addGameEditor.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameEditorResponse")
                    .path("addGameEditor.gameMember.role")
                    .entity(String.class)
                    .isEqualTo("EDITOR")
                    .path("addGameEditor.gameMember.user.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(editorId));
        }

        @Test
        void editor_cannotAddEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-e");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_SUB + "-e");
            HttpGraphQlTester user3Tester = authenticatedTester(USER3_SUB + "-e");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            provisionUser(user3Tester);
            Long editorId = getCurrentUserId(editorTester);
            Long user3Id = getCurrentUserId(user3Tester);

            addGameEditorAndGetId(ownerTester, gameId, editorId);

            // Editor tries to add user3 -- Cerbos denies add_editor for game_editor role
            expectForbidden(
                    editorTester.document("""
                            mutation {
                              addGameEditor(input: { gameId: %s, userId: %d }) {
                                ... on AddGameEditorResponse {
                                  gameMember {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, user3Id)).execute());
        }

        @Test
        void nonMember_cannotAddEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-nm");
            HttpGraphQlTester nonMemberTester = authenticatedTester(NON_MEMBER_SUB + "-nm");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_SUB + "-nm");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(nonMemberTester);
            provisionUser(editorTester);
            Long editorId = getCurrentUserId(editorTester);

            // Non-member tries to add an editor -- Cerbos denies
            expectForbidden(
                    nonMemberTester.document("""
                            mutation {
                              addGameEditor(input: { gameId: %s, userId: %d }) {
                                ... on AddGameEditorResponse {
                                  gameMember {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, editorId)).execute());
        }
    }

    @Nested
    class RemoveEditor {

        private static final String OWNER_SUB = "owner-remove-editor-test";
        private static final String EDITOR_SUB = "editor-remove-editor-test";
        private static final String EDITOR2_SUB = "editor2-remove-editor-test";

        @Test
        void owner_canRemoveEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_SUB);

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            Long editorId = getCurrentUserId(editorTester);

            String gameMemberId = addGameEditorAndGetId(ownerTester, gameId, editorId);

            ownerTester
                    .document("""
                            mutation {
                              removeGameEditor(input: { gameId: %s, userId: %d }) {
                                __typename
                                ... on RemoveGameEditorResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(gameId, editorId))
                    .execute()
                    .path("removeGameEditor.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveGameEditorResponse")
                    .path("removeGameEditor.id")
                    .entity(String.class)
                    .isEqualTo(gameMemberId);
        }

        @Test
        void editor_cannotRemoveEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-e");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_SUB + "-e");
            HttpGraphQlTester editor2Tester = authenticatedTester(EDITOR2_SUB + "-e");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            provisionUser(editor2Tester);
            Long editorId = getCurrentUserId(editorTester);
            Long editor2Id = getCurrentUserId(editor2Tester);

            addGameEditorAndGetId(ownerTester, gameId, editorId);
            addGameEditorAndGetId(ownerTester, gameId, editor2Id);

            // Editor tries to remove another editor -- Cerbos denies remove_editor for game_editor role
            expectForbidden(
                    editorTester.document("""
                            mutation {
                              removeGameEditor(input: { gameId: %s, userId: %d }) {
                                ... on RemoveGameEditorResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(gameId, editor2Id)).execute());
        }
    }

    @Nested
    class TransferOwnership {

        private static final String OWNER_SUB = "owner-transfer-test";
        private static final String NEW_OWNER_SUB = "new-owner-transfer-test";
        private static final String EDITOR_SUB = "editor-transfer-test";

        @Test
        void owner_canTransferOwnership() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester newOwnerTester = authenticatedTester(NEW_OWNER_SUB);

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(newOwnerTester);
            Long newOwnerId = getCurrentUserId(newOwnerTester);

            ownerTester
                    .document("""
                            mutation {
                              transferGameOwnership(input: { gameId: %s, userId: %d }) {
                                __typename
                                ... on TransferGameOwnershipResponse {
                                  gameMember {
                                    id
                                    role
                                    user {
                                      id
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, newOwnerId))
                    .execute()
                    .path("transferGameOwnership.__typename")
                    .entity(String.class)
                    .isEqualTo("TransferGameOwnershipResponse")
                    .path("transferGameOwnership.gameMember.role")
                    .entity(String.class)
                    .isEqualTo("OWNER")
                    .path("transferGameOwnership.gameMember.user.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(newOwnerId));
        }

        @Test
        void editor_cannotTransferOwnership() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-e");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_SUB + "-e");
            HttpGraphQlTester newOwnerTester = authenticatedTester(NEW_OWNER_SUB + "-e");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            provisionUser(newOwnerTester);
            Long editorId = getCurrentUserId(editorTester);
            Long newOwnerId = getCurrentUserId(newOwnerTester);

            addGameEditorAndGetId(ownerTester, gameId, editorId);

            // Editor tries to transfer ownership -- Cerbos denies transfer_ownership for game_editor role
            expectForbidden(
                    editorTester.document("""
                            mutation {
                              transferGameOwnership(input: { gameId: %s, userId: %d }) {
                                ... on TransferGameOwnershipResponse {
                                  gameMember {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, newOwnerId)).execute());
        }
    }

    @Nested
    class ViewerGameRole {

        private static final String OWNER_SUB = "owner-viewer-role-test";
        private static final String EDITOR_SUB = "editor-viewer-role-test";
        private static final String NON_MEMBER_SUB = "non-member-viewer-role-test";

        @Test
        void viewerGameRole_returnsOwnerForCreator() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);

            String gameId = createBasketballGameAndGetId(ownerTester);

            ownerTester
                    .document("""
                            query {
                              game(id: %s) {
                                viewerGameRole
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.viewerGameRole")
                    .entity(String.class)
                    .isEqualTo("OWNER");
        }

        @Test
        void viewerGameRole_returnsEditorForEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-e");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_SUB + "-e");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            Long editorId = getCurrentUserId(editorTester);

            addGameEditorAndGetId(ownerTester, gameId, editorId);

            editorTester
                    .document("""
                            query {
                              game(id: %s) {
                                viewerGameRole
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.viewerGameRole")
                    .entity(String.class)
                    .isEqualTo("EDITOR");
        }

        @Test
        void viewerGameRole_returnsNullForNonMember() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-nm");
            HttpGraphQlTester nonMemberTester = authenticatedTester(NON_MEMBER_SUB + "-nm");

            String gameId = createBasketballGameAndGetId(ownerTester);

            nonMemberTester
                    .document("""
                            query {
                              game(id: %s) {
                                viewerGameRole
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.viewerGameRole")
                    .valueIsNull();
        }
    }
}
