package com.wilton.playground.core.controller.dto;

import java.util.List;

public class RemoveGameParticipantsResponseGraphQLDto {
    private List<Long> ids;

    public List<Long> getIds() {
        return ids;
    }

    public void setIds(List<Long> ids) {
        this.ids = ids;
    }
}
