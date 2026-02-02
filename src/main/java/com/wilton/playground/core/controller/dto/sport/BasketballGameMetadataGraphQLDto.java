package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.core.SportType.SportSubtype;

public class BasketballGameMetadataGraphQLDto {
    private SportSubtype subtype;
    private int periods;

    public SportSubtype getSubtype() {
        return subtype;
    }

    public void setSubtype(SportSubtype subtype) {
        this.subtype = subtype;
    }

    public int getPeriods() {
        return periods;
    }

    public void setPeriods(int periods) {
        this.periods = periods;
    }
}
