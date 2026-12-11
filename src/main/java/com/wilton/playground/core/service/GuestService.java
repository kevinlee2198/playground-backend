package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.dto.OwnedGuest;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

public interface GuestService {
    Window<OwnedGuest> getOwnedGuests(String search, ScrollPosition position, int limit, PlaygroundPrincipal principal);
}
