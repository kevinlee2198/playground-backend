package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class PlayerDtoRequestSaveToPlayerSaveRequestTest {
    private PlayerDtoRequestSaveToPlayerSaveRequest converter;

    @BeforeEach
    public void setUp() {
        converter = new PlayerDtoRequestSaveToPlayerSaveRequest();
    }

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new PlayerDto.Request.Save(
                "",
                "",
                0,
                null,
                null
        )));
    }

    @Test
    public void testConvert() {
        PlayerDto.Request.Save request = new PlayerDto.Request.Save(
                "Kevin",
                "Lee",
                23,
                180F,
                80F
        );

        PlayerSaveRequest playerSaveRequest = converter.convert(request);

        assertNotNull(playerSaveRequest);
        assertEquals(request.firstName(), playerSaveRequest.getFirstName());
        assertEquals(request.lastName(), playerSaveRequest.getLastName());
        assertEquals(request.age(), playerSaveRequest.getAge());
        assertEquals(request.height(), playerSaveRequest.getHeight());
        assertEquals(request.weight(), playerSaveRequest.getWeight());
    }
}
