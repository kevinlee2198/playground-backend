package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ReportPart;
import com.wilton.playground.common.shared.ReportedLine;
import com.wilton.playground.common.shared.ReportedThing;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.CommunityChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.domain.UserChatMessage;
import com.wilton.playground.notification.repository.ChatMessageRepository;
import com.wilton.playground.notification.service.CommunityChatNames;
import com.wilton.playground.notification.service.ReportableMessages;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
class ReportableMessagesImpl implements ReportableMessages {

    private static final int EARLIER_MESSAGES = 5;

    private final ChatMessageRepository chatMessageRepository;
    private final ResourceService resourceService;
    private final CommunityChatNames communityChatNames;

    @Autowired
    ReportableMessagesImpl(
            ChatMessageRepository chatMessageRepository,
            ResourceService resourceService,
            CommunityChatNames communityChatNames) {
        this.chatMessageRepository = chatMessageRepository;
        this.resourceService = resourceService;
        this.communityChatNames = communityChatNames;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ReportedThing> lockForReport(Long messageId, PlaygroundPrincipal reader) {
        return chatMessageRepository
                .findWithShareLockById(messageId)
                .filter(UserChatMessage.class::isInstance)
                .map(UserChatMessage.class::cast)
                .filter(message -> message.getDeletedDate() == null)
                .filter(message -> chatMessageRepository.existsByIdAndRoom_IdAndRoom_Members_User_Id(
                        messageId, message.getRoom().getId(), reader.id()))
                .map(message ->
                        new ReportedThing(message.getSender().getId(), linesAround(message), pictureOf(message)));
    }

    private List<ReportedLine> linesAround(UserChatMessage message) {
        return Stream.of(
                        linesOf(ReportPart.MESSAGE, message),
                        chatMessageRepository.findWrittenBefore(message.getId(), EARLIER_MESSAGES).reversed().stream()
                                .flatMap(earlier -> linesOf(ReportPart.EARLIER_MESSAGE, earlier)),
                        nameOf(message.getRoom()))
                .flatMap(Function.identity())
                .toList();
    }

    private static Stream<ReportedLine> linesOf(ReportPart part, ChatMessage message) {
        return switch (Hibernate.unproxy(message, ChatMessage.class)) {
            case TextChatMessage text -> Stream.of(line(part, text, text.getContent()));
            case MediaChatMessage picture ->
                StringUtils.hasText(picture.getCaption())
                        ? Stream.of(line(part, picture, null), line(part, picture, picture.getCaption()))
                        : Stream.of(line(part, picture, null));
            default -> Stream.empty();
        };
    }

    private Stream<ReportedLine> nameOf(ChatRoom room) {
        return switch (Hibernate.unproxy(room, ChatRoom.class)) {
            case GroupChatRoom group -> ReportedLine.of(ReportPart.CHAT_NAME, group.getName());
            case CommunityChatRoom community ->
                ReportedLine.of(ReportPart.CHAT_NAME, communityChatNames.nameOf(community.getCommunityId()));
            default -> Stream.empty();
        };
    }

    private static ReportedLine line(ReportPart part, UserChatMessage message, String text) {
        return new ReportedLine(part, text, message.getSender().getId(), message.getCreatedDate());
    }

    private ReportedThing.File pictureOf(UserChatMessage message) {
        return resourceService
                .getResourcesByOwner(UploadPurpose.CHAT_MEDIA, message.getId(), Scrollable.ofSize(1))
                .stream()
                .findFirst()
                .map(file ->
                        new ReportedThing.File(file.getKey(), file.getFormat().mimeType()))
                .orElse(null);
    }
}
