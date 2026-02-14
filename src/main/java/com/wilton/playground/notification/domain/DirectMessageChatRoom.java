package com.wilton.playground.notification.domain;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

@Entity
@DiscriminatorValue("DIRECT_MESSAGE")
public class DirectMessageChatRoom extends ChatRoom {}
