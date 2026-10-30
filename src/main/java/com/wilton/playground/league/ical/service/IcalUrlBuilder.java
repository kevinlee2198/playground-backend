package com.wilton.playground.league.ical.service;

import com.wilton.playground.league.ical.IcalFeedPaths;
import com.wilton.playground.league.ical.config.ApiBaseUrlProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/** Builds absolute calendar feed URLs from the configured API base URL (never from request headers). */
@Component
public class IcalUrlBuilder {

    private final ApiBaseUrlProperties apiBaseUrl;

    @Autowired
    public IcalUrlBuilder(ApiBaseUrlProperties apiBaseUrl) {
        this.apiBaseUrl = apiBaseUrl;
    }

    public String leagueFeedUrl(String orgSlug, String leagueSlug, String token) {
        return build(IcalFeedPaths.LEAGUE, token, orgSlug, leagueSlug);
    }

    public String groupFeedUrl(String groupSlug, String token) {
        return build(IcalFeedPaths.GROUP, token, groupSlug);
    }

    private String build(String path, String token, Object... slugs) {
        UriComponentsBuilder uri =
                UriComponentsBuilder.fromUri(apiBaseUrl.apiBaseUrl()).path(path);
        if (token != null) {
            uri.queryParam("token", "{token}");
            Object[] vars = new Object[slugs.length + 1];
            System.arraycopy(slugs, 0, vars, 0, slugs.length);
            vars[slugs.length] = token;
            return uri.encode().buildAndExpand(vars).toUriString();
        }
        return uri.encode().buildAndExpand(slugs).toUriString();
    }
}
