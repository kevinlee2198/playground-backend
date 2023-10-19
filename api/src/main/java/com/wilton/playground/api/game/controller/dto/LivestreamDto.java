package com.wilton.playground.api.game.controller.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;

import java.net.URI;
import java.time.Instant;

public enum LivestreamDto {
    ;

    public enum Request {
        ;

        public record Save(
                @NotNull URI url,
                @NotNull
                @JsonProperty("start_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant startDate,
                @NotNull
                @JsonProperty("game_id")
                Long gameId
        ) {
        }
    }

    public enum Response {
        ;

        public record Full(
                @NotBlank String streamer,
                @NotNull URI url,
                @NotNull
                @JsonProperty("start_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant startDate,
                @JsonProperty("end_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant endDate,
                @NotNull
                @JsonProperty("game_id")
                Long gameId
        ) {
        }
    }
}
