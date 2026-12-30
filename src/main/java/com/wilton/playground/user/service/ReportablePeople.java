package com.wilton.playground.user.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.shared.ReportedThing;
import java.util.Optional;

public interface ReportablePeople {

    /**
     * Share-locks the account until the caller's transaction ends and gives what its profile says, without the
     * picture. Empty, for both alike, if there is no such account or it is in a block with the reader. Asks nothing
     * else, so the biography of a private profile is given too: do not show the result to the reader.
     */
    Optional<ReportedThing> lockForReport(Long userId, BlockedUserContext readersBlocks);
}
