package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetGuard;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Looks up the guard for a purpose, and refuses to start unless every purpose has exactly one. */
@Component
public class UploadTargetGuards {

    private final Map<UploadPurpose, UploadTargetGuard> guardsByPurpose = new EnumMap<>(UploadPurpose.class);

    @Autowired
    public UploadTargetGuards(List<UploadTargetGuard> guards) {
        for (UploadTargetGuard guard : guards) {
            for (UploadPurpose purpose : guard.purposes()) {
                if (guardsByPurpose.putIfAbsent(purpose, guard) != null) {
                    throw new IllegalStateException("More than one UploadTargetGuard claims " + purpose);
                }
            }
        }
        for (UploadPurpose purpose : UploadPurpose.values()) {
            if (!guardsByPurpose.containsKey(purpose)) {
                throw new IllegalStateException("No UploadTargetGuard claims " + purpose);
            }
        }
    }

    public UploadTargetGuard forPurpose(UploadPurpose purpose) {
        UploadTargetGuard guard = guardsByPurpose.get(purpose);
        if (guard == null) {
            throw new IllegalStateException("No UploadTargetGuard claims " + purpose);
        }
        return guard;
    }
}
