package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.repository.GuestParticipantRepository;
import com.wilton.playground.core.repository.OwnedGuestRow;
import com.wilton.playground.core.service.GuestService;
import com.wilton.playground.core.service.dto.OwnedGuest;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GuestServiceImpl implements GuestService {
    private static final String NAME_KEY = "name";
    private static final String ID_KEY = "id";
    private static final String INVALID_CURSOR = "Invalid cursor.";

    private final GuestParticipantRepository guestParticipantRepository;

    @Autowired
    public GuestServiceImpl(GuestParticipantRepository guestParticipantRepository) {
        this.guestParticipantRepository = guestParticipantRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<OwnedGuest> getOwnedGuests(
            String search, ScrollPosition position, int limit, PlaygroundPrincipal principal) {
        String prefix = search == null ? "" : search.strip();
        List<OwnedGuestRow> rows = fetch(principal.id(), prefix, position, limit + 1);
        boolean hasNext = rows.size() > limit;
        List<OwnedGuestRow> page = hasNext ? rows.subList(0, limit) : rows;
        return Window.from(
                page.stream().map(GuestServiceImpl::toOwnedGuest).toList(),
                index -> ScrollPosition.forward(Map.of(
                        NAME_KEY,
                        page.get(index).getSortName(),
                        ID_KEY,
                        page.get(index).getId())),
                hasNext);
    }

    private List<OwnedGuestRow> fetch(Long ownerId, String search, ScrollPosition position, int fetchSize) {
        if (!(position instanceof KeysetScrollPosition keyset) || !keyset.scrollsForward()) {
            throw new IllegalArgumentException(INVALID_CURSOR);
        }
        Map<String, Object> keys = keyset.getKeys();
        if (keys.isEmpty()) {
            return guestParticipantRepository.findOwnedGuests(ownerId, search, fetchSize);
        }
        if (keys.size() != 2
                || !(keys.get(NAME_KEY) instanceof String afterName)
                || afterName.indexOf('\0') >= 0
                || !(keys.get(ID_KEY) instanceof Number afterId)) {
            throw new IllegalArgumentException(INVALID_CURSOR);
        }
        return guestParticipantRepository.findOwnedGuestsAfter(
                ownerId, search, afterName, afterId.longValue(), fetchSize);
    }

    private static OwnedGuest toOwnedGuest(OwnedGuestRow row) {
        return new OwnedGuest(
                row.getId(),
                row.getDisplayName(),
                row.getAddedByUserId(),
                row.getGameCount().intValue());
    }
}
