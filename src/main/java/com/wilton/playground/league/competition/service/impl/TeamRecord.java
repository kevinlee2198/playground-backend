package com.wilton.playground.league.competition.service.impl;

record TeamRecord(int wins, int losses, int ties, int scoreFor, int scoreAgainst) {

    static final TeamRecord NONE = new TeamRecord(0, 0, 0, 0, 0);

    TeamRecord plus(TeamRecord other) {
        return new TeamRecord(
                wins + other.wins,
                losses + other.losses,
                ties + other.ties,
                scoreFor + other.scoreFor,
                scoreAgainst + other.scoreAgainst);
    }

    int gamesPlayed() {
        return wins + losses + ties;
    }

    Double winPct() {
        return gamesPlayed() == 0 ? null : (wins + ties / 2.0) / gamesPlayed();
    }

    int scoreDifference() {
        return scoreFor - scoreAgainst;
    }
}
