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
                            metadata: { subtype: FIVE_ON_FIVE }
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

    private String addGameEditorAndGetId(HttpGraphQlTester tester, String gameId, String userId) {
        return tester.document("""
                        mutation {
                          addGameEditor(input: { gameId: %s, userId: "%s" }) {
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

        private static final String OWNER_ID = "owner-add-editor-test";
        private static final String EDITOR_ID = "editor-add-editor-test";
        private static final String USER3_ID = "user3-add-editor-test";
        private static final String NON_MEMBER_ID = "non-member-add-editor-test";

        @Test
        void owner_canAddEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_ID);

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);

            ownerTester
                    .document("""
                            mutation {
                              addGameEditor(input: { gameId: %s, userId: "%s" }) {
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
                            """.formatted(gameId, EDITOR_ID))
                    .execute()
                    .path("addGameEditor.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameEditorResponse")
                    .path("addGameEditor.gameMember.role")
                    .entity(String.class)
                    .isEqualTo("EDITOR")
                    .path("addGameEditor.gameMember.user.id")
                    .entity(String.class)
                    .isEqualTo(EDITOR_ID);
        }

        @Test
        void editor_cannotAddEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-e");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_ID + "-e");
            HttpGraphQlTester user3Tester = authenticatedTester(USER3_ID + "-e");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            provisionUser(user3Tester);

            addGameEditorAndGetId(ownerTester, gameId, EDITOR_ID + "-e");

            // Editor tries to add user3 -- Cerbos denies add_editor for game_editor role
            expectForbidden(editorTester
                    .document("""
                            mutation {
                              addGameEditor(input: { gameId: %s, userId: "%s" }) {
                                ... on AddGameEditorResponse {
                                  gameMember {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, USER3_ID + "-e"))
                    .execute());
        }

        @Test
        void nonMember_cannotAddEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-nm");
            HttpGraphQlTester nonMemberTester = authenticatedTester(NON_MEMBER_ID + "-nm");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_ID + "-nm");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(nonMemberTester);
            provisionUser(editorTester);

            // Non-member tries to add an editor -- Cerbos denies
            expectForbidden(nonMemberTester
                    .document("""
                            mutation {
                              addGameEditor(input: { gameId: %s, userId: "%s" }) {
                                ... on AddGameEditorResponse {
                                  gameMember {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, EDITOR_ID + "-nm"))
                    .execute());
        }
    }

    @Nested
    class RemoveEditor {

        private static final String OWNER_ID = "owner-remove-editor-test";
        private static final String EDITOR_ID = "editor-remove-editor-test";
        private static final String EDITOR2_ID = "editor2-remove-editor-test";

        @Test
        void owner_canRemoveEditor() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_ID);

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);

            String gameMemberId = addGameEditorAndGetId(ownerTester, gameId, EDITOR_ID);

            ownerTester
                    .document("""
                            mutation {
                              removeGameEditor(input: { gameId: %s, userId: "%s" }) {
                                __typename
                                ... on RemoveGameEditorResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(gameId, EDITOR_ID))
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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-e");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_ID + "-e");
            HttpGraphQlTester editor2Tester = authenticatedTester(EDITOR2_ID + "-e");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            provisionUser(editor2Tester);

            addGameEditorAndGetId(ownerTester, gameId, EDITOR_ID + "-e");
            addGameEditorAndGetId(ownerTester, gameId, EDITOR2_ID + "-e");

            // Editor tries to remove another editor -- Cerbos denies remove_editor for game_editor role
            expectForbidden(editorTester
                    .document("""
                            mutation {
                              removeGameEditor(input: { gameId: %s, userId: "%s" }) {
                                ... on RemoveGameEditorResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(gameId, EDITOR2_ID + "-e"))
                    .execute());
        }
    }

    @Nested
    class TransferOwnership {

        private static final String OWNER_ID = "owner-transfer-test";
        private static final String NEW_OWNER_ID = "new-owner-transfer-test";
        private static final String EDITOR_ID = "editor-transfer-test";

        @Test
        void owner_canTransferOwnership() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester newOwnerTester = authenticatedTester(NEW_OWNER_ID);

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(newOwnerTester);

            ownerTester
                    .document("""
                            mutation {
                              transferGameOwnership(input: { gameId: %s, userId: "%s" }) {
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
                            """.formatted(gameId, NEW_OWNER_ID))
                    .execute()
                    .path("transferGameOwnership.__typename")
                    .entity(String.class)
                    .isEqualTo("TransferGameOwnershipResponse")
                    .path("transferGameOwnership.gameMember.role")
                    .entity(String.class)
                    .isEqualTo("OWNER")
                    .path("transferGameOwnership.gameMember.user.id")
                    .entity(String.class)
                    .isEqualTo(NEW_OWNER_ID);
        }

        @Test
        void editor_cannotTransferOwnership() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-e");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_ID + "-e");
            HttpGraphQlTester newOwnerTester = authenticatedTester(NEW_OWNER_ID + "-e");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);
            provisionUser(newOwnerTester);

            addGameEditorAndGetId(ownerTester, gameId, EDITOR_ID + "-e");

            // Editor tries to transfer ownership -- Cerbos denies transfer_ownership for game_editor role
            expectForbidden(editorTester
                    .document("""
                            mutation {
                              transferGameOwnership(input: { gameId: %s, userId: "%s" }) {
                                ... on TransferGameOwnershipResponse {
                                  gameMember {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, NEW_OWNER_ID + "-e"))
                    .execute());
        }
    }

    @Nested
    class ViewerGameRole {

        private static final String OWNER_ID = "owner-viewer-role-test";
        private static final String EDITOR_ID = "editor-viewer-role-test";
        private static final String NON_MEMBER_ID = "non-member-viewer-role-test";

        @Test
        void viewerGameRole_returnsOwnerForCreator() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);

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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-e");
            HttpGraphQlTester editorTester = authenticatedTester(EDITOR_ID + "-e");

            String gameId = createBasketballGameAndGetId(ownerTester);
            provisionUser(editorTester);

            addGameEditorAndGetId(ownerTester, gameId, EDITOR_ID + "-e");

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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-nm");
            HttpGraphQlTester nonMemberTester = authenticatedTester(NON_MEMBER_ID + "-nm");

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
