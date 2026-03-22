package com.wilton.playground.common.api.geo.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.api.geo.dto.AddressGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesGraphQLDto;
import com.wilton.playground.common.api.geo.dto.LocationGraphQLDto;
import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.core.controller.GameController;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({LocationController.class, GameController.class})
class LocationControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private LocationService locationService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    // =========================================================================
    // BatchMapping: location (via Game)
    // =========================================================================

    @Test
    void location_resolvesFromGame() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(1L);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setResultsFinalized(false);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        gameDto.setLocationId(10L);

        Location location = new Location();
        location.setId(10L);
        location.setName("Main Court");

        AddressGraphQLDto addressDto = new AddressGraphQLDto();
        addressDto.setStreet("123 Main St");
        addressDto.setCity("Springfield");
        addressDto.setState("IL");
        addressDto.setPostalCode("62701");
        addressDto.setCountry("US");

        CoordinatesGraphQLDto coordinatesDto = new CoordinatesGraphQLDto();
        coordinatesDto.setLatitude(39.7817);
        coordinatesDto.setLongitude(-89.6501);

        LocationGraphQLDto locationDto = new LocationGraphQLDto();
        locationDto.setId(10L);
        locationDto.setName("Main Court");
        locationDto.setAddress(addressDto);
        locationDto.setCoordinates(coordinatesDto);

        Window<Location> locationWindow = Window.from(List.of(location), ScrollPosition::offset, false);

        when(gameService.getGameStrict(eq(1L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);
        when(locationService.getLocations(eq(Set.of(10L)), any(Scrollable.class)))
                .thenReturn(locationWindow);
        when(conversionService.convert(location, LocationGraphQLDto.class)).thenReturn(locationDto);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            location {
                              id
                              name
                              address {
                                city
                              }
                              coordinates {
                                latitude
                                longitude
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.location.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("game.location.name")
                .entity(String.class)
                .isEqualTo("Main Court")
                .path("game.location.address.city")
                .entity(String.class)
                .isEqualTo("Springfield")
                .path("game.location.coordinates.latitude")
                .entity(Double.class)
                .isEqualTo(39.7817)
                .path("game.location.coordinates.longitude")
                .entity(Double.class)
                .isEqualTo(-89.6501);
    }

    @Test
    void location_returnsNullForOptionalAddressFields() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(2L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-14T03:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(2L);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-14T03:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setResultsFinalized(false);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        gameDto.setLocationId(20L);

        Location location = new Location();
        location.setId(20L);
        location.setName("Palo Alto Court");

        AddressGraphQLDto addressDto = new AddressGraphQLDto();
        addressDto.setCity("Palo Alto");
        addressDto.setState("California");
        addressDto.setCountry("United States");

        CoordinatesGraphQLDto coordinatesDto = new CoordinatesGraphQLDto();
        coordinatesDto.setLatitude(37.4211047);
        coordinatesDto.setLongitude(-122.1147444);

        LocationGraphQLDto locationDto = new LocationGraphQLDto();
        locationDto.setId(20L);
        locationDto.setName("Palo Alto Court");
        locationDto.setAddress(addressDto);
        locationDto.setCoordinates(coordinatesDto);

        Window<Location> locationWindow = Window.from(List.of(location), ScrollPosition::offset, false);

        when(gameService.getGameStrict(eq(2L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);
        when(locationService.getLocations(eq(Set.of(20L)), any(Scrollable.class)))
                .thenReturn(locationWindow);
        when(conversionService.convert(location, LocationGraphQLDto.class)).thenReturn(locationDto);

        graphQlTester
                .document("""
                        query {
                          game(id: 2) {
                            location {
                              id
                              name
                              address {
                                street
                                city
                                state
                                postalCode
                                country
                              }
                              coordinates {
                                latitude
                                longitude
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.location.address.street")
                .valueIsNull()
                .path("game.location.address.city")
                .entity(String.class)
                .isEqualTo("Palo Alto")
                .path("game.location.address.state")
                .entity(String.class)
                .isEqualTo("California")
                .path("game.location.address.postalCode")
                .valueIsNull()
                .path("game.location.address.country")
                .entity(String.class)
                .isEqualTo("United States");
    }
}
