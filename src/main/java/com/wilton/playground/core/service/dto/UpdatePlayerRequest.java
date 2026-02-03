package com.wilton.playground.core.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class UpdatePlayerRequest {
    private Long id;
    private ArgumentValue<String> firstName = ArgumentValue.omitted();
    private ArgumentValue<String> lastName = ArgumentValue.omitted();
    private ArgumentValue<Integer> age = ArgumentValue.omitted();
    private ArgumentValue<Float> height = ArgumentValue.omitted();
    private ArgumentValue<Float> weight = ArgumentValue.omitted();
    private ArgumentValue<String> biography = ArgumentValue.omitted();

    public UpdatePlayerRequest() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ArgumentValue<String> getFirstName() {
        return firstName;
    }

    public void setFirstName(ArgumentValue<String> firstName) {
        this.firstName = firstName;
    }

    public ArgumentValue<String> getLastName() {
        return lastName;
    }

    public void setLastName(ArgumentValue<String> lastName) {
        this.lastName = lastName;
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

    public ArgumentValue<String> getBiography() {
        return biography;
    }

    public void setBiography(ArgumentValue<String> biography) {
        this.biography = biography;
    }
}
