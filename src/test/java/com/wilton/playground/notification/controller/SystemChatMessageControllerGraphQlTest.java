package com.wilton.playground.notification.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.notification.controller.dto.MemberJoinedChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberLeftChatMessageGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(SystemChatMessageController.class)
class SystemChatMessageControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @Autowired
    private SystemChatMessageController controller;

    @BeforeEach
    void setUp() {
        setAuthentication(createPrincipal("user-1"));
    }

    // =========================================================================
    // BatchMapping: MemberJoinedChatMessage.member
    // =========================================================================

    @Test
    void memberJoinedMember_resolvesUsers() {
        var principal = createPrincipal("user-1");

        PlaygroundUser user = new PlaygroundUser();
        user.setId("user-42");
        user.setUsername("johndoe");

        UserGraphQLDto userDto = new UserGraphQLDto();
        userDto.setId("user-42");
        userDto.setUsername("johndoe");

        Window<PlaygroundUser> window = Window.from(List.of(user), i -> ScrollPosition.offset(), false);

        when(playgroundUserService.getUsers(any(), any(), eq(principal))).thenReturn(window);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(userDto);

        MemberJoinedChatMessageGraphQLDto message1 = new MemberJoinedChatMessageGraphQLDto();
        message1.setMemberId("user-42");

        MemberJoinedChatMessageGraphQLDto message2 = new MemberJoinedChatMessageGraphQLDto();
        message2.setMemberId("user-42");

        Map<MemberJoinedChatMessageGraphQLDto, UserGraphQLDto> result =
                controller.memberJoinedMember(List.of(message1, message2), principal);

        assertThat(result).hasSize(2);
        assertThat(result.get(message1)).isNotNull();
        assertThat(result.get(message1).getId()).isEqualTo("user-42");
        assertThat(result.get(message2)).isNotNull();
        assertThat(result.get(message2).getId()).isEqualTo("user-42");
    }

    @Test
    void memberJoinedMember_handlesNullMemberId() {
        var principal = createPrincipal("user-1");

        Window<PlaygroundUser> emptyWindow = Window.from(List.of(), i -> ScrollPosition.offset(), false);

        when(playgroundUserService.getUsers(any(), any(), eq(principal))).thenReturn(emptyWindow);

        MemberJoinedChatMessageGraphQLDto messageWithNullMemberId = new MemberJoinedChatMessageGraphQLDto();
        messageWithNullMemberId.setMemberId(null);

        Map<MemberJoinedChatMessageGraphQLDto, UserGraphQLDto> result =
                controller.memberJoinedMember(List.of(messageWithNullMemberId), principal);

        assertThat(result).isEmpty();
    }

    // =========================================================================
    // BatchMapping: MemberLeftChatMessage.member
    // =========================================================================

    @Test
    void memberLeftMember_resolvesUsers() {
        var principal = createPrincipal("user-1");

        PlaygroundUser user = new PlaygroundUser();
        user.setId("user-99");
        user.setUsername("janedoe");

        UserGraphQLDto userDto = new UserGraphQLDto();
        userDto.setId("user-99");
        userDto.setUsername("janedoe");

        Window<PlaygroundUser> window = Window.from(List.of(user), i -> ScrollPosition.offset(), false);

        when(playgroundUserService.getUsers(any(), any(), eq(principal))).thenReturn(window);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(userDto);

        MemberLeftChatMessageGraphQLDto message1 = new MemberLeftChatMessageGraphQLDto();
        message1.setMemberId("user-99");

        MemberLeftChatMessageGraphQLDto message2 = new MemberLeftChatMessageGraphQLDto();
        message2.setMemberId("user-99");

        Map<MemberLeftChatMessageGraphQLDto, UserGraphQLDto> result =
                controller.memberLeftMember(List.of(message1, message2), principal);

        assertThat(result).hasSize(2);
        assertThat(result.get(message1)).isNotNull();
        assertThat(result.get(message1).getId()).isEqualTo("user-99");
        assertThat(result.get(message2)).isNotNull();
        assertThat(result.get(message2).getId()).isEqualTo("user-99");
    }

    @Test
    void memberLeftMember_handlesNullMemberId() {
        var principal = createPrincipal("user-1");

        Window<PlaygroundUser> emptyWindow = Window.from(List.of(), i -> ScrollPosition.offset(), false);

        when(playgroundUserService.getUsers(any(), any(), eq(principal))).thenReturn(emptyWindow);

        MemberLeftChatMessageGraphQLDto messageWithNullMemberId = new MemberLeftChatMessageGraphQLDto();
        messageWithNullMemberId.setMemberId(null);

        Map<MemberLeftChatMessageGraphQLDto, UserGraphQLDto> result =
                controller.memberLeftMember(List.of(messageWithNullMemberId), principal);

        assertThat(result).isEmpty();
    }
}
