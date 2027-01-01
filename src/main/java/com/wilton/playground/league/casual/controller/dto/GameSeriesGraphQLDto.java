package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public class GameSeriesGraphQLDto {
    private Long id;
    private Long groupId;
    private String name;
    private Integer everyWeeks;
    private List<DayOfWeek> days;
    private LocalDate firstDay;
    private LocalDate lastDay;
    private LocalTime startTime;
    private Integer durationMinutes;
    private Integer places;
    private Place place;
    private String placeTimeZone;
    private SportType sportType;
    private GameMetadataRequest gameDefaults;
    private List<LocalDate> skipDates;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getEveryWeeks() {
        return everyWeeks;
    }

    public void setEveryWeeks(Integer everyWeeks) {
        this.everyWeeks = everyWeeks;
    }

    public List<DayOfWeek> getDays() {
        return days;
    }

    public void setDays(List<DayOfWeek> days) {
        this.days = days;
    }

    public LocalDate getFirstDay() {
        return firstDay;
    }

    public void setFirstDay(LocalDate firstDay) {
        this.firstDay = firstDay;
    }

    public LocalDate getLastDay() {
        return lastDay;
    }

    public void setLastDay(LocalDate lastDay) {
        this.lastDay = lastDay;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public void setStartTime(LocalTime startTime) {
        this.startTime = startTime;
    }

    public Integer getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(Integer durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public Integer getPlaces() {
        return places;
    }

    public void setPlaces(Integer places) {
        this.places = places;
    }

    public Place getPlace() {
        return place;
    }

    public void setPlace(Place place) {
        this.place = place;
    }

    public String getCourt() {
        return place == null ? null : place.court();
    }

    public String getPlaceTimeZone() {
        return placeTimeZone;
    }

    public void setPlaceTimeZone(String placeTimeZone) {
        this.placeTimeZone = placeTimeZone;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public GameMetadataRequest getGameDefaults() {
        return gameDefaults;
    }

    public void setGameDefaults(GameMetadataRequest gameDefaults) {
        this.gameDefaults = gameDefaults;
    }

    public List<LocalDate> getSkipDates() {
        return skipDates;
    }

    public void setSkipDates(List<LocalDate> skipDates) {
        this.skipDates = skipDates;
    }
}
