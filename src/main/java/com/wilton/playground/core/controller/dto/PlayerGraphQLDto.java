package com.wilton.playground.core.controller.dto;

public class PlayerGraphQLDto {
    private Long id;
    private Integer age;
    private Float height;
    private Float weight;
    private String userId;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getAge() {
        return age;
    }

    public void setAge(Integer age) {
        this.age = age;
    }

    public Float getHeight() {
        return height;
    }

    public void setHeight(Float height) {
        this.height = height;
    }

    public Float getWeight() {
        return weight;
    }

    public void setWeight(Float weight) {
        this.weight = weight;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public PlayerGraphQLDto withFieldsRedacted() {
        PlayerGraphQLDto redacted = new PlayerGraphQLDto();
        redacted.setId(this.id);
        return redacted;
    }
}
