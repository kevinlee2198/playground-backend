package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.shared.AthleticProfileVisibility;
import java.time.LocalDate;
import java.time.Period;

public class UserGraphQLDto {
    private Long id;
    private String username;
    private String firstName;
    private String lastName;
    private String displayName;
    private String biography;
    private LocalDate birthDate;
    private Float height;
    private Float weight;
    // Not exposed on the `User` GraphQL type; carried for downstream visibility gating
    // and inherited by CurrentUserGraphQLDto where the schema exposes it.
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

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public void setBirthDate(LocalDate birthDate) {
        this.birthDate = birthDate;
    }

    public Integer getAge() {
        return birthDate == null
                ? null
                : Period.between(birthDate, LocalDate.now()).getYears();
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
