package com.wilton.playground.notification.service.dto.event;

public sealed interface ChatEvent permits ChatEventsStartedEvent, ChatRoomEvent {}
