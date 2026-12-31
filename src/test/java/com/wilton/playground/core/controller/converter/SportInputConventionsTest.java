package com.wilton.playground.core.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameStartInputGraphQLDto;
import com.wilton.playground.core.controller.dto.LogGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.LogGameRequest;
import java.lang.reflect.RecordComponent;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.BeanUtils;

@Tag("conventions")
class SportInputConventionsTest {

    @ParameterizedTest
    @EnumSource
    void everySport_givesTheSameRequestOfThatSport_whetherCreatedOrLogged(SportType sport) {
        Object settings = emptySettings(GameSportInputGraphQLDto.class, sport);
        GameSportInputGraphQLDto input = inputWithOnly(GameSportInputGraphQLDto.class, settings);

        CreateGameRequest created = new CreateGameInputGraphQLDtoToCreateGameRequest()
                .convert(new CreateGameInputGraphQLDto(
                        UUID.randomUUID(), input, null, "UTC", null, null, null, null, null, null, null));
        LogGameRequest logged = new LogGameInputGraphQLDtoToLogGameRequest()
                .convert(new LogGameInputGraphQLDto(
                        UUID.randomUUID().toString(),
                        input,
                        new GameStartInputGraphQLDto(LocalDate.of(2026, 6, 14), null, "UTC"),
                        List.of(),
                        null,
                        null,
                        null,
                        GameVisibility.PRIVATE,
                        null));

        assertThat(created.getMetadata().sportType()).isEqualTo(sport);
        assertThat(created.getMetadata()).isSameAs(settings);
        assertThat(logged.metadata().sportType()).isEqualTo(sport);
        assertThat(logged.metadata()).isSameAs(settings);
    }

    @ParameterizedTest
    @EnumSource
    void everySport_hasItsOwnUpdate(SportType sport) {
        Object settings = emptySettings(GameMetadataInputGraphQLDto.class, sport);

        assertThat(settings.getClass().getSimpleName()).isEqualToIgnoringCase(sport.name());
        assertThat(inputWithOnly(GameMetadataInputGraphQLDto.class, settings).metadata())
                .isSameAs(settings);
    }

    private static Object emptySettings(Class<?> input, SportType sport) {
        String field = sport.name().toLowerCase(Locale.ROOT);
        Class<?> settings = Arrays.stream(input.getRecordComponents())
                .filter(component -> component.getName().equals(field))
                .<Class<?>>map(RecordComponent::getType)
                .findFirst()
                .orElseThrow(() -> new AssertionError("%s needs a field %s".formatted(input.getSimpleName(), field)));
        return BeanUtils.instantiateClass(
                BeanUtils.getResolvableConstructor(settings), new Object[settings.getRecordComponents().length]);
    }

    private static <T> T inputWithOnly(Class<T> input, Object settings) {
        Object[] sports = Arrays.stream(input.getRecordComponents())
                .map(component -> component.getType().isInstance(settings) ? settings : null)
                .toArray();
        return BeanUtils.instantiateClass(BeanUtils.getResolvableConstructor(input), sports);
    }
}
