package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import com.wilton.playground.common.domain.LocaleAttributeConverter;
import com.wilton.playground.common.shared.AthleticProfileVisibility;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;

@Entity
@Table(
        name = "playground_user",
        uniqueConstraints = {
            @UniqueConstraint(columnNames = {"username"}),
            @UniqueConstraint(columnNames = {"keycloak_sub"})
        })
public class PlaygroundUser extends AbstractTimestampEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "playground_user_seq_gen")
    @SequenceGenerator(name = "playground_user_seq_gen", sequenceName = "playground_user_seq", allocationSize = 50)
    private Long id;

    @NotNull
    @Column(name = "keycloak_sub")
    private String keycloakSub;

    @Column(name = "username")
    private String username;

    @Column(name = "email")
    private String email;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String lastName;

    @Column(name = "display_name")
    private String displayName;

    @Column(name = "biography")
    private String biography;

    @NotNull
    @Column(name = "locale")
    @Convert(converter = LocaleAttributeConverter.class)
    private Locale locale = Locale.US;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Column(name = "height_cm")
    private Float height;

    @Column(name = "weight_kg")
    private Float weight;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "athletic_profile_visibility", nullable = false)
    private AthleticProfileVisibility athleticProfileVisibility = AthleticProfileVisibility.PRIVATE;

    @Column(name = "ical_token")
    private String icalToken;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getKeycloakSub() {
        return keycloakSub;
    }

    public void setKeycloakSub(String keycloakSub) {
        this.keycloakSub = keycloakSub;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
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

    public Locale getLocale() {
        return locale;
    }

    public void setLocale(Locale locale) {
        this.locale = locale;
    }

    public Optional<LocalDate> getBirthDate() {
        return Optional.ofNullable(birthDate);
    }

    public void setBirthDate(LocalDate birthDate) {
        this.birthDate = birthDate;
    }

    public Optional<Float> getHeight() {
        return Optional.ofNullable(height);
    }

    public void setHeight(Float height) {
        this.height = height;
    }

    public Optional<Float> getWeight() {
        return Optional.ofNullable(weight);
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

    public Optional<String> getIcalToken() {
        return Optional.ofNullable(icalToken);
    }

    public void setIcalToken(String icalToken) {
        this.icalToken = icalToken;
    }
}
