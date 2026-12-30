package com.wilton.playground.resource.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.domain.UploadPurpose;
import java.util.Set;

/**
 * Extension point that lets the module owning an upload target decide whether a caller may change the
 * target's file (upload, confirm or remove), without the resource module depending on that module.
 *
 * <p>Implementations run inside {@code requestUpload}'s transaction and, for generically confirmed purposes, also
 * inside {@code confirmUpload}'s, {@code findConfirmedUpload}'s and {@code deleteResource}'s. They load with repository
 * {@code Optional} finders and must not inject a service that depends on {@link ResourceService}.
 */
public interface UploadTargetGuard {

    /** The purposes this guard answers for. Each purpose has exactly one guard. */
    Set<UploadPurpose> purposes();

    /** In this order: load, read, action, lifecycle. Logs its own denial. Never throws for a denial. */
    UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal);
}
