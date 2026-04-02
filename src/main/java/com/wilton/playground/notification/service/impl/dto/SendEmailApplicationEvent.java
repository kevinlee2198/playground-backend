package com.wilton.playground.notification.service.impl.dto;

import com.wilton.playground.notification.service.dto.SendEmailRequest;
import java.util.List;

public record SendEmailApplicationEvent(List<SendEmailRequest> requests) {}
