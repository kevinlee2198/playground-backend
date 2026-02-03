package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.core.SportType.SportSubtype;

public class BasketballGameMetadataGraphQLDto {
    private SportSubtype subtype;
    private Integer periods;

    public SportSubtype getSubtype() {
        return subtype;
    }

    public void setSubtype(SportSubtype subtype) {
        this.subtype = subtype;
    }

    public Integer getPeriods() {
        return periods;
    }

    public void setPeriods(Integer periods) {
        this.periods = periods;
    }
}
