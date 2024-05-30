package com.wilton.playground.api.graphql.game.dto;

/**
 * DTO used when creating / updating a player
 */
// todo - make this into a record
public class SavePlayerInput {
        private Long id;
        private String firstName;
        private String lastName;
        private int age;
        private Float height;
        private Float weight;
        private String biography;

        public SavePlayerInput() {}

        public SavePlayerInput(Long id, String firstName, String lastName, int age, Float height, Float weight, String biography) {
                this.id = id;
                this.firstName = firstName;
                this.lastName = lastName;
                this.age = age;
                this.height = height;
                this.weight = weight;
                this.biography = biography;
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

        public String biography() {
                return biography;
        }

        public void setBiography(String biography) {
                this.biography = biography;
        }
}
