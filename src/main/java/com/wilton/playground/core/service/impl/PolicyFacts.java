package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;

record PolicyFacts(
        GameAuthScope scope,
        GameOwnership ownership,
        GameInvitees invitees,
        boolean resultReported,
        SportType sportType,
        StatEntryMode statEntryMode) {}
