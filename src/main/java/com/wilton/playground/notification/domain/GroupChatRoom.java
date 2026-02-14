package com.wilton.playground.notification.domain;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

@Entity
@DiscriminatorValue("GROUP")
public class GroupChatRoom extends ChatRoom {}
