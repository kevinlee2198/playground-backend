package com.wilton.playground.user.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ReportedThing;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

public interface ReportablePeople {

    /**
     * Share-locks the account until the caller's transaction ends and gives what its profile says to this reader,
     * without the picture: a private profile gives its biography to followers only. Empty, for both alike, if there is
     * no such account or it is in a block with the reader.
     */
    Optional<ReportedThing> lockForReport(Long userId, PlaygroundPrincipal reader, BlockedUserContext readersBlocks);

    /**
     * Who these accounts are, by id. Nothing is hidden, not even from somebody in a block with them, so only the staff
     * page of reports may show it.
     */
    Map<Long, AccountNames> namesForStaff(Collection<Long> userIds);
}
