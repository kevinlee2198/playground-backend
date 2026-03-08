package com.wilton.playground.core.controller.dto;

public class TransferGameOwnershipResponseGraphQLDto {
    private GameMemberGraphQLDto gameMember;

    public GameMemberGraphQLDto getGameMember() {
        return gameMember;
    }

    public void setGameMember(GameMemberGraphQLDto gameMember) {
        this.gameMember = gameMember;
    }
}
