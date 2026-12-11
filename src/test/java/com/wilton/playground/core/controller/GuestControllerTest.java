package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.service.GuestService;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.pagination.CursorEncoder;
import org.springframework.graphql.data.pagination.CursorStrategy;
import org.springframework.graphql.data.query.ScrollPositionCursorStrategy;

class GuestControllerTest {

    @Mock
    private GuestService guestService;

    @Mock
    private ConversionService conversionService;

    private GuestController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new GuestController(
                guestService,
                conversionService,
                CursorStrategy.withEncoder(new ScrollPositionCursorStrategy(), CursorEncoder.base64()));
    }

    @Test
    void guests_brokenKeysetCursor_rethrownWithoutItsCause_noServiceCall() {
        String brokenJson = Base64.getEncoder().encodeToString("K_{\"name\":\"x\",".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> controller.guests(null, null, brokenJson, TestConstants.principal(1L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid cursor.")
                .hasNoCause();

        verifyNoInteractions(guestService);
    }
}
