package com.wilton.playground.game.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "player")
public class Player extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @NotBlank
    @Column(name = "first_name")
    private String firstName;

    @NotBlank
    @Column(name = "last_name")
    private String lastName;

    @Column(name = "age")
    private int age;

    @Column(name = "height")
    private Float height; // in cm

    @Column(name = "weight")
    private Float weight; // in kg

    @ManyToMany(mappedBy = "players")
    private Set<Team> teams = new HashSet<>();

    public Player() {
    }

    public Player(Long id) {
        this.id = id;
    }

    public Player(PlayerSaveRequest playerSaveRequest) {
        this.id = playerSaveRequest.getId();
        this.firstName = playerSaveRequest.getFirstName();
        this.lastName = playerSaveRequest.getLastName();
        this.age = playerSaveRequest.getAge();
        this.height = playerSaveRequest.getHeight();
        this.weight = playerSaveRequest.getWeight();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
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

    public int getAge() {
        return age;
    }

    public void setAge(int age) {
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

    public Set<Team> getTeams() {
        return teams;
    }

    public void setTeams(Set<Team> teams) {
        this.teams = teams;
    }

    public void addTeam(Team team) {
        teams.add(team);
    }
}