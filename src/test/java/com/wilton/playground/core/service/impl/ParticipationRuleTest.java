package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ParticipationRuleTest {

    @Test
    void everyFormatOfEverySport_matchesItsMetadataEntity() {
        Map<GameMetadataRequest, GameMetadataEntity> pairs = new LinkedHashMap<>();
        for (TennisFormat format : TennisFormat.values()) {
            TennisGameMetadata entity = new TennisGameMetadata();
            entity.setFormat(format);
            pairs.put(new TennisGameMetadataRequest(format, null, null), entity);
        }
        for (PickleballFormat format : PickleballFormat.values()) {
            PickleballGameMetadata entity = new PickleballGameMetadata();
            entity.setFormat(format);
            pairs.put(new PickleballGameMetadataRequest(format, null, null, null, null), entity);
        }
        for (BasketballFormat format : BasketballFormat.values()) {
            BasketballGameMetadata entity = new BasketballGameMetadata();
            entity.setFormat(format);
            pairs.put(new BasketballGameMetadataRequest(format, null), entity);
        }
        for (FootballFormat format : FootballFormat.values()) {
            FootballGameMetadata entity = new FootballGameMetadata();
            entity.setFormat(format);
            pairs.put(new FootballGameMetadataRequest(format, null), entity);
        }
        for (VolleyballFormat format : VolleyballFormat.values()) {
            VolleyballGameMetadata entity = new VolleyballGameMetadata();
            entity.setFormat(format);
            pairs.put(new VolleyballGameMetadataRequest(format, null, null, null, null), entity);
        }
        pairs.put(new BaseballGameMetadataRequest(null), new BaseballGameMetadata());

        assertThat(pairs)
                .hasSize(TennisFormat.values().length
                        + PickleballFormat.values().length
                        + BasketballFormat.values().length
                        + FootballFormat.values().length
                        + VolleyballFormat.values().length
                        + 1);
        pairs.forEach((request, entity) -> assertThat(ParticipationRule.of(request))
                .as(request.toString())
                .isEqualTo(new ParticipationRule(entity.getParticipationType(), entity.getMaxTeamSize())));
    }
}
