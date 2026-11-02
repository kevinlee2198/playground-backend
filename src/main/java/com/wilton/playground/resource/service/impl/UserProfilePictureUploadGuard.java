package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Users may only upload their own profile picture. The API always targets the caller, so this is a backstop. */
@Component
public class UserProfilePictureUploadGuard implements UploadTargetGuard {

    @Override
    public Set<UploadPurpose> purposes() {
        return Set.of(UploadPurpose.USER_PROFILE_PICTURE);
    }

    @Override
    public UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal) {
        return targetId.equals(principal.id())
                ? new UploadTargetDecision.Allowed()
                : new UploadTargetDecision.NotFound();
    }
}
