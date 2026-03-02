package com.wilton.playground.core.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class UpdateLivestreamRequest {
    private Long id;
    private ArgumentValue<String> title = ArgumentValue.omitted();
    private ArgumentValue<String> description = ArgumentValue.omitted();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ArgumentValue<String> getTitle() {
        return title;
    }

    public void setTitle(ArgumentValue<String> title) {
        this.title = title;
    }

    public ArgumentValue<String> getDescription() {
        return description;
    }

    public void setDescription(ArgumentValue<String> description) {
        this.description = description;
    }
}
