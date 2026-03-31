package com.wilton.playground.notification.service.impl;

import com.wilton.playground.notification.service.dto.SendEmailRequest;
import java.util.List;

record SendEmailApplicationEvent(List<SendEmailRequest> requests) {}
