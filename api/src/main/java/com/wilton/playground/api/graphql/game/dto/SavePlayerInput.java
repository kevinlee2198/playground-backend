package com.wilton.playground.api.graphql.game.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * DTO used when creating / updating a player
 */
// todo - make this into a record
public class SavePlayerInput {
        private Long id;
        @NotBlank
        private String firstName;
        @NotBlank
        private String lastName;
        private int age;
        private Float height;
        private Float weight;

        public SavePlayerInput() {}

        public SavePlayerInput(Long id, String firstName, String lastName, int age, Float height, Float weight) {
                this.id = id;
                this.firstName = firstName;
                this.lastName = lastName;
                this.age = age;
                this.height = height;
                this.weight = weight;
        }

        public Long id() {
                return id;
        }

        public void setId(Long id) {
                this.id = id;
        }

        public String firstName() {
                return firstName;
        }

        public void setFirstName(String firstName) {
                this.firstName = firstName;
        }

        public String lastName() {
                return lastName;
        }

        public void setLastName(String lastName) {
                this.lastName = lastName;
        }

        public int age() {
                return age;
        }

        public void setAge(int age) {
                this.age = age;
        }

        public Float height() {
                return height;
        }

        public void setHeight(Float height) {
                this.height = height;
        }

        public Float weight() {
                return weight;
        }

        public void setWeight(Float weight) {
                this.weight = weight;
        }
}
