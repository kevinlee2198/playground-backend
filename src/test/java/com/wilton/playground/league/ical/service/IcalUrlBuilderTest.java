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
        assertThat(builder.leagueFeedUrl("acme", "spring", null))
                .isEqualTo("https://api.playground.test/ical/league/acme/spring.ics");
    }

    @Test
    void groupUrl_withToken() {
        assertThat(builder.groupFeedUrl("sunday-hoops", "v1.7.abc"))
                .isEqualTo("https://api.playground.test/ical/group/sunday-hoops.ics?token=v1.7.abc");
    }

    @Test
    void tokenIsEncoded() {
        assertThat(builder.groupFeedUrl("g", "a+b&c"))
                .isEqualTo("https://api.playground.test/ical/group/g.ics?token=a%2Bb%26c");
    }

    @Test
    void slugIsEncoded() {
        assertThat(builder.groupFeedUrl("a b/c", null))
                .isEqualTo("https://api.playground.test/ical/group/a%20b%2Fc.ics");
    }
}
