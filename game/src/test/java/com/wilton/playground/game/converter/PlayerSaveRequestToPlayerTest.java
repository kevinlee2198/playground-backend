package com.wilton.playground.game.converter;

import com.wilton.playground.domain.game.Player;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class PlayerSaveRequestToPlayerTest {

    @Test
    public void testConvert() {
        PlayerSaveRequest saveRequest = new PlayerSaveRequest(5L, "Kevin", "Lee", 25, 65F, 70F, null);

        Player expected = new Player();
        expected.setId(5L);
        expected.setFirstName("Kevin");
        expected.setLastName("Lee");
        expected.setAge(25);
        expected.setHeight(65F);
        expected.setWeight(70F);

        Player result = new PlayerSaveRequestToPlayer().convert(saveRequest);

        assertEquals(expected.getId(), result.getId());
        assertEquals(expected.getFirstName()  , result.getFirstName());
        assertEquals(expected.getLastName(), result.getLastName());
        assertEquals(expected.getAge(), result.getAge());
        assertEquals(expected.getHeight(), result.getHeight());
        assertEquals(expected.getWeight(), result.getWeight());
    }
}
