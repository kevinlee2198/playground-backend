package com.wilton.playground.notification.service;

/** Knows what the league or group of a chat is called. The name stored with such a chat is not one people see. */
public interface CommunityChatNames {

    String nameOf(Long communityId);
}
