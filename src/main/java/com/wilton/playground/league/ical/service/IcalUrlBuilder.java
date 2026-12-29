package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.IcalFeedPaths;
import com.wilton.playground.league.ical.config.ApiBaseUrlProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class IcalUrlBuilder {

    private final ApiBaseUrlProperties apiBaseUrl;

    @Autowired
    public IcalUrlBuilder(ApiBaseUrlProperties apiBaseUrl) {
        this.apiBaseUrl = apiBaseUrl;
    }

    public String leagueFeedUrl(Long leagueId, String token) {
        return build(IcalFeedPaths.LEAGUE, leagueId, token);
    }

    public String groupFeedUrl(Long groupId, String token) {
        return build(IcalFeedPaths.GROUP, groupId, token);
    }

    private String build(String path, Long id, String token) {
        UriComponentsBuilder uri =
                UriComponentsBuilder.fromUri(apiBaseUrl.apiBaseUrl()).path(path);
        if (token != null) {
            return uri.queryParam("token", "{token}")
                    .encode()
                    .buildAndExpand(id, token)
                    .toUriString();
        }
        return uri.encode().buildAndExpand(id).toUriString();
    }
}
