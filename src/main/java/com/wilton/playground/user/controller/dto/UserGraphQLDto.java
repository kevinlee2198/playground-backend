package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.shared.AthleticProfileVisibility;

public class UserGraphQLDto {
    private Long id;
    private String username;
    private String firstName;
    private String lastName;
    private String displayName;
    private String biography;
    private Integer age;
    private Float height;
    private Float weight;
    private AthleticProfileVisibility athleticProfileVisibility;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getBiography() {
        return biography;
    }

    public void setBiography(String biography) {
        this.biography = biography;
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

    public AthleticProfileVisibility getAthleticProfileVisibility() {
        return athleticProfileVisibility;
    }

    public void setAthleticProfileVisibility(AthleticProfileVisibility athleticProfileVisibility) {
        this.athleticProfileVisibility = athleticProfileVisibility;
    }
}
