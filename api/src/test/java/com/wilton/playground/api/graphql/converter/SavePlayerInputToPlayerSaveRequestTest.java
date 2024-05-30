package com.wilton.playground.api.graphql.converter;

import com.wilton.playground.api.graphql.game.converter.SavePlayerInputToPlayerSaveRequest;
import com.wilton.playground.api.graphql.game.dto.SavePlayerInput;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class SavePlayerInputToPlayerSaveRequestTest {
    private SavePlayerInputToPlayerSaveRequest converter;

    @BeforeEach
    public void setUp() {
        converter = new SavePlayerInputToPlayerSaveRequest();
    }

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new SavePlayerInput(
                null,
                "",
                "",
                0,
                null,
                null,
                null
        )));
    }

    @Test
    public void testConvert() {
        SavePlayerInput request = new SavePlayerInput(
                null,
                "Kevin",
                "Lee",
                23,
                180F,
                80F,
                null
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
