package com.wilton.playground.league.exception;

public class LeaguePlayerNotFoundException extends RuntimeException {

    private final Long memberId;

    public LeaguePlayerNotFoundException(Long memberId) {
        super("There is no such player in this league or on this team");
        this.memberId = memberId;
    }

    public Long getMemberId() {
        return memberId;
    }
}
