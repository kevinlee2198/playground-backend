package com.wilton.playground.core.controller.factory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.service.GameMetadataService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

class GameGraphQLDtoFactoryTest {

    @Mock
    private ConversionService conversionService;

    @Mock
    private GameMetadataService gameMetadataService;

    private GameGraphQLDtoFactory factory;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        factory = new GameGraphQLDtoFactory(conversionService, gameMetadataService);
    }

    @Nested
    class Create {

        @Test
        void create_convertsGameAndSetsParticipationType() {
            Game game = new Game();
            game.setId(1L);
            game.setSportType(SportType.BASKETBALL);

            GameGraphQLDto dto = new GameGraphQLDto();
            dto.setId(1L);

            BasketballGameMetadata metadata = new BasketballGameMetadata();
            metadata.setId(1L);
            metadata.setFormat(BasketballFormat.FIVE_ON_FIVE);

            when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
            when(gameMetadataService.getGameMetadata(game)).thenReturn(metadata);

            GameGraphQLDto result = factory.create(game);

            assertThat(result.getId()).isEqualTo(1L);
            assertThat(result.getParticipationType()).isEqualTo(ParticipationType.TEAM);
        }
    }

    @Nested
    class CreateMap {

        @Test
        void createMap_emptyInput_returnsEmptyMap() {
            Map<Long, GameGraphQLDto> result = factory.createMap(List.of());

            assertThat(result).isEmpty();
        }

        @Test
        void createMap_groupsBySportTypeAndEnrichesWithMetadata() {
            Game basketball1 = new Game();
            basketball1.setId(10L);
            basketball1.setSportType(SportType.BASKETBALL);

            Game basketball2 = new Game();
            basketball2.setId(11L);
            basketball2.setSportType(SportType.BASKETBALL);

            GameGraphQLDto dto10 = new GameGraphQLDto();
            dto10.setId(10L);

            GameGraphQLDto dto11 = new GameGraphQLDto();
            dto11.setId(11L);

            BasketballGameMetadata metadata10 = new BasketballGameMetadata();
            metadata10.setId(10L);
            metadata10.setFormat(BasketballFormat.FIVE_ON_FIVE);

            BasketballGameMetadata metadata11 = new BasketballGameMetadata();
            metadata11.setId(11L);
            metadata11.setFormat(BasketballFormat.THREE_ON_THREE);

            when(conversionService.convert(basketball1, GameGraphQLDto.class)).thenReturn(dto10);
            when(conversionService.convert(basketball2, GameGraphQLDto.class)).thenReturn(dto11);

            Window<GameMetadataEntity> metadataWindow =
                    Window.from(List.of(metadata10, metadata11), index -> ScrollPosition.offset(), false);

            when(gameMetadataService.getGameMetadata(anyCollection(), eq(SportType.BASKETBALL), any(Scrollable.class)))
                    .thenReturn(metadataWindow);

            Map<Long, GameGraphQLDto> result = factory.createMap(List.of(basketball1, basketball2));

            assertThat(result).hasSize(2);
            assertThat(result.get(10L).getParticipationType()).isEqualTo(ParticipationType.TEAM);
            assertThat(result.get(11L).getParticipationType()).isEqualTo(ParticipationType.TEAM);
        }

        @Test
        void createMap_noMetadataFound_doesNotSetParticipationType() {
            Game game = new Game();
            game.setId(20L);
            game.setSportType(SportType.BASKETBALL);

            GameGraphQLDto dto = new GameGraphQLDto();
            dto.setId(20L);

            when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);

            Window<GameMetadataEntity> emptyWindow = Window.from(List.of(), index -> ScrollPosition.offset(), false);
            when(gameMetadataService.getGameMetadata(anyCollection(), eq(SportType.BASKETBALL), any(Scrollable.class)))
                    .thenReturn(emptyWindow);

            Map<Long, GameGraphQLDto> result = factory.createMap(List.of(game));

            assertThat(result).hasSize(1);
            assertThat(result.get(20L).getParticipationType()).isNull();
        }

        @Test
        void createMap_multipleSporthTypes_callsGetGameMetadataOncePerSportType() {
            Game basketball = new Game();
            basketball.setId(30L);
            basketball.setSportType(SportType.BASKETBALL);

            Game tennis = new Game();
            tennis.setId(31L);
            tennis.setSportType(SportType.TENNIS);

            GameGraphQLDto basketballDto = new GameGraphQLDto();
            basketballDto.setId(30L);

            GameGraphQLDto tennisDto = new GameGraphQLDto();
            tennisDto.setId(31L);

            BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
            basketballMetadata.setId(30L);
            basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);

            TennisGameMetadata tennisMetadata = new TennisGameMetadata();
            tennisMetadata.setId(31L);
            tennisMetadata.setFormat(TennisFormat.SINGLES);

            when(conversionService.convert(basketball, GameGraphQLDto.class)).thenReturn(basketballDto);
            when(conversionService.convert(tennis, GameGraphQLDto.class)).thenReturn(tennisDto);

            Window<GameMetadataEntity> basketballWindow =
                    Window.from(List.of(basketballMetadata), index -> ScrollPosition.offset(), false);
            Window<GameMetadataEntity> tennisWindow =
                    Window.from(List.of(tennisMetadata), index -> ScrollPosition.offset(), false);

            when(gameMetadataService.getGameMetadata(anyCollection(), eq(SportType.BASKETBALL), any(Scrollable.class)))
                    .thenReturn(basketballWindow);
            when(gameMetadataService.getGameMetadata(anyCollection(), eq(SportType.TENNIS), any(Scrollable.class)))
                    .thenReturn(tennisWindow);

            Map<Long, GameGraphQLDto> result = factory.createMap(List.of(basketball, tennis));

            assertThat(result).hasSize(2);
            assertThat(result.get(30L).getParticipationType()).isEqualTo(ParticipationType.TEAM);
            assertThat(result.get(31L).getParticipationType()).isEqualTo(ParticipationType.INDIVIDUAL);

            Mockito.verify(gameMetadataService, Mockito.times(1))
                    .getGameMetadata(anyCollection(), eq(SportType.BASKETBALL), any(Scrollable.class));
            Mockito.verify(gameMetadataService, Mockito.times(1))
                    .getGameMetadata(anyCollection(), eq(SportType.TENNIS), any(Scrollable.class));
        }
    }
}
