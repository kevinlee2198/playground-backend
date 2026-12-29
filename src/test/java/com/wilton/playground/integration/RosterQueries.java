package com.wilton.playground.integration;

final class RosterQueries {

    static final String ROSTER = "roster { __typename ... on User { id } ... on HiddenUser { id } }";
    static final String TEAM_NAMES = teams("id name");
    static final String TEAM_ROSTERS = teams("id name " + ROSTER);
    static final String SINGLES_ACCOUNTS = singles("... on User { id }");

    private RosterQueries() {}

    static String teams(String selection) {
        return "participants(first: 50) { edges { node { ... on TeamInstance { %s } } } }".formatted(selection);
    }

    static String singles(String playerSelection) {
        return "participants(first: 50) { edges { node { ... on IndividualParticipant { participant { %s } } } } }"
                .formatted(playerSelection);
    }

    static String everybody(String userSelection) {
        return """
                participants(first: 50) { edges { node {
                  __typename
                  ... on TeamInstance {
                    id
                    name
                    roster { __typename ... on User { %1$s } ... on HiddenUser { id } }
                    guests { id displayName }
                  }
                  ... on IndividualParticipant {
                    id
                    participant {
                      __typename
                      ... on User { %1$s }
                      ... on GuestParticipant { id displayName }
                      ... on HiddenUser { id }
                    }
                  }
                } } }
                """.formatted(userSelection);
    }

    static String ofGame(String gameId, String selection) {
        return "query { game(id: %s) { id %s } }".formatted(gameId, selection);
    }
}
