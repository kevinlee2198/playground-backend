package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

public record NearLocationInputGraphQLDto(
        @DecimalMin(value = "-90", message = "Latitude must be between -90 and 90")
        @DecimalMax(value = "90", message = "Latitude must be between -90 and 90")
        double latitude,

        @DecimalMin(value = "-180", message = "Longitude must be between -180 and 180")
        @DecimalMax(value = "180", message = "Longitude must be between -180 and 180")
        double longitude,

        @DecimalMin(value = "160", message = "Radius must be between 160 and 160934 meters")
        @DecimalMax(value = "160934", message = "Radius must be between 160 and 160934 meters")
        double radiusMeters) {}
