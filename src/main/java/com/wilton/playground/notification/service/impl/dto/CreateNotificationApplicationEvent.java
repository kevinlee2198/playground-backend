package com.wilton.playground.notification.service.impl.dto;

import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;

public record CreateNotificationApplicationEvent(List<CreateNotificationRequest> requests) {}
