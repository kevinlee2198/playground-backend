package com.wilton.playground.notification.controller;

import com.wilton.playground.common.shared.Action;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatQuestion;
import graphql.GraphQLContext;
import graphql.schema.DataFetchingEnvironment;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class ChatActionController {

    // graphql-java dispatches a level's loader once for each question of that level. With one loader for both,
    // the later dispatches of the chat's level take the members' questions as they come in, in one batch or more.
    private static final String CHAT_ACTIONS_LOADER = "chatRoomActions";
    private static final String MEMBER_ACTIONS_LOADER = "chatMemberActions";
    private static final String PRINCIPAL_CONTEXT_KEY = "principal";

    @Autowired
    ChatActionController(ChatActions chatActions, BatchLoaderRegistry batchLoaderRegistry) {
        for (String loader : List.of(CHAT_ACTIONS_LOADER, MEMBER_ACTIONS_LOADER)) {
            batchLoaderRegistry
                    .<ChatQuestion, Boolean>forName(loader)
                    .registerMappedBatchLoader((questions, environment) -> Mono.fromCallable(() -> chatActions.can(
                            questions, environment.<GraphQLContext>getContext().get(PRINCIPAL_CONTEXT_KEY))));
        }
    }

    @SchemaMapping(typeName = "ChatRoom", field = "can")
    public CompletableFuture<Boolean> chatRoomCan(
            ChatRoomGraphQLDto chatRoom, @Argument Action action, DataFetchingEnvironment environment) {
        return answer(CHAT_ACTIONS_LOADER, ChatQuestion.ofChat(chatRoom.getId(), action), environment);
    }

    @SchemaMapping(typeName = "ChatRoomMember", field = "can")
    public CompletableFuture<Boolean> chatRoomMemberCan(
            ChatRoomMemberGraphQLDto member, @Argument Action action, DataFetchingEnvironment environment) {
        return answer(
                MEMBER_ACTIONS_LOADER,
                ChatQuestion.ofMember(member.chatRoomId(), member.userId(), action),
                environment);
    }

    private static CompletableFuture<Boolean> answer(
            String loaderName, ChatQuestion question, DataFetchingEnvironment environment) {
        DataLoader<ChatQuestion, Boolean> loader = environment.getDataLoader(loaderName);
        return loader.load(question);
    }
}
