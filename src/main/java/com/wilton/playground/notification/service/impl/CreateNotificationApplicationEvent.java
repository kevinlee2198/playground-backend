package com.wilton.playground.notification.service.impl;

import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;

record CreateNotificationApplicationEvent(List<CreateNotificationRequest> requests) {}
