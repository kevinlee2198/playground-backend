package com.wilton.playground.league.casual.event;

public record GroupCreatedEvent(Long groupId, Long chatRoomId, Long createdById) {}
