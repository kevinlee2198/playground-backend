package com.wilton.playground.api.graphql.game.dto;

public class PointBasedScoreGraphQLDto extends ScoreGraphQLDto {
    private Integer score;

    public Integer getScore() {
        return score;
    }

    public void setScore(Integer score) {
        this.score = score;
    }
}
