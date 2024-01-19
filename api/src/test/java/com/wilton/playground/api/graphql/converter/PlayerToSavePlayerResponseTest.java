package com.wilton.playground.api.graphql.converter;

import com.wilton.playground.api.graphql.game.converter.PlayerToSavePlayerResponse;
import com.wilton.playground.api.graphql.game.dto.SavePlayerResponse;
import com.wilton.playground.domain.game.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class PlayerToSavePlayerResponseTest {
    private PlayerToSavePlayerResponse converter;

    @BeforeEach
    public void setUp() {
        converter = new PlayerToSavePlayerResponse();
    }

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new Player()));
    }

    @Test
    public void testConvert() {
        Player player = new Player();
        player.setId(1L);
        player.setFirstName("Kevin");
        player.setLastName("Lee");
        player.setAge(23);
        player.setHeight(180F);
        player.setWeight(80F);

        SavePlayerResponse response = converter.convert(player);

        assertNotNull(response);
        assertEquals(player.getId(), response.getId());
        assertEquals(player.getFirstName(), response.getFirstName());
        assertEquals(player.getLastName(), response.getLastName());
        assertEquals(player.getAge(), response.getAge());
        assertEquals(player.getHeight(), response.getHeight());
        assertEquals(player.getWeight(), response.getWeight());
    }
}
