package com.wilton.playground.common.controller.dto.error;

import java.util.List;

public record NotFoundError(NotFoundSubject subject, List<Long> ids) {

    public NotFoundError {
        ids = List.copyOf(ids);
    }

    public String message() {
        return "Not found, or not visible to the caller.";
    }
}
