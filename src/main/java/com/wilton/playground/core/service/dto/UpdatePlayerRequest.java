package com.wilton.playground.core.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class UpdatePlayerRequest {
    private Long id;
    private ArgumentValue<Integer> age = ArgumentValue.omitted();
    private ArgumentValue<Float> height = ArgumentValue.omitted();
    private ArgumentValue<Float> weight = ArgumentValue.omitted();

    public UpdatePlayerRequest() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ArgumentValue<Integer> getAge() {
        return age;
    }

    public void setAge(ArgumentValue<Integer> age) {
        this.age = age;
    }

    public ArgumentValue<Float> getHeight() {
        return height;
    }

    public void setHeight(ArgumentValue<Float> height) {
        this.height = height;
    }

    public ArgumentValue<Float> getWeight() {
        return weight;
    }

    public void setWeight(ArgumentValue<Float> weight) {
        this.weight = weight;
    }
}
