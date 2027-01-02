package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;

record PolicyFacts(
        GameAuthScope scope, GameOwnership ownership, StatEntryMode statEntryMode, boolean addedAndNeverCounted) {}
