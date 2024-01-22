package com.wilton.playground.api.graphql.query.dto;

public abstract class AbstractQueryEntityInput implements QueryEntityInput {
    private String relayCursor;
    private Integer size;

    public String relayCursor() {
        return relayCursor;
    }

    public void setRelayCursor(String relayCursor) {
        this.relayCursor = relayCursor;
    }

    public Integer size() {
        return size;
    }

    public void setSize(Integer size) {
        this.size = size;
    }
}
