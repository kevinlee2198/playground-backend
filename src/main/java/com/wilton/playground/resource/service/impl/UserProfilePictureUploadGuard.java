package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Users may only upload, and remove, their own profile picture. Another user's id is {@code Denied}, not
 * {@code NotFound}: a profile picture is readable by anyone. That branch is reachable only from
 * {@code deleteResource}: {@code requestUpload} always targets the caller, and {@code confirmUpload} checks the
 * uploader first, who is a profile row's owner.
 */
@Component
public class UserProfilePictureUploadGuard implements UploadTargetGuard {
    private static final Logger log = LoggerFactory.getLogger(UserProfilePictureUploadGuard.class);

    @Override
    public Set<UploadPurpose> purposes() {
        return Set.of(UploadPurpose.USER_PROFILE_PICTURE);
    }

    @Override
    public UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal) {
        if (targetId.equals(principal.id())) {
            return new UploadTargetDecision.Allowed();
        }
        log.warn(
                "authz_denied principalId={} kind={} id={} action={} outcome={}",
                principal.id(),
                "user",
                targetId,
                PlaygroundResourceAction.UPDATE,
                "DENIED");
        return new UploadTargetDecision.Denied();
    }
}
