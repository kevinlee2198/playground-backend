package com.wilton.playground.common.api.geo.dto;

public class LocationGraphQLDto {
    private Long id;
    private String name;
    private AddressGraphQLDto address;
    private CoordinatesGraphQLDto coordinates;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public AddressGraphQLDto getAddress() {
        return address;
    }

    public void setAddress(AddressGraphQLDto address) {
        this.address = address;
    }

    public CoordinatesGraphQLDto getCoordinates() {
        return coordinates;
    }

    public void setCoordinates(CoordinatesGraphQLDto coordinates) {
        this.coordinates = coordinates;
    }
}
