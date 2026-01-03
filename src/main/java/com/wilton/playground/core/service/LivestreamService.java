package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import org.springframework.data.domain.Window;

public interface LivestreamService {
    Window<Livestream> getLivestreamsForGame(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    Livestream startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal);

    Livestream endLivestream(EndLivestreamRequest request, PlaygroundPrincipal principal);
}
