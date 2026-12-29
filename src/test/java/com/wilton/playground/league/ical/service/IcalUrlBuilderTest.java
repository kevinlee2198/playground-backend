package com.wilton.playground.league.ical.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.ical.config.ApiBaseUrlProperties;
import java.net.URI;
import org.junit.jupiter.api.Test;

class IcalUrlBuilderTest {

    private final IcalUrlBuilder builder =
            new IcalUrlBuilder(new ApiBaseUrlProperties(URI.create("https://api.playground.test/")));

    @Test
    void leagueUrl_tokenless() {
        assertThat(builder.leagueFeedUrl(12L, null)).isEqualTo("https://api.playground.test/ical/league/12.ics");
    }

    @Test
    void groupUrl_withToken() {
        assertThat(builder.groupFeedUrl(34L, "v1.7.abc"))
                .isEqualTo("https://api.playground.test/ical/group/34.ics?token=v1.7.abc");
    }

    @Test
    void tokenIsEncoded() {
        assertThat(builder.groupFeedUrl(34L, "a+b&c"))
                .isEqualTo("https://api.playground.test/ical/group/34.ics?token=a%2Bb%26c");
    }
}
