package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.GameParticipantRemovalHook;
import com.wilton.playground.statistic.repository.BaseballBattingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballFieldingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.repository.FootballDefensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballOffensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballSpecialTeamsStatsRepository;
import com.wilton.playground.statistic.repository.PickleballStatsRepository;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class StatisticParticipantRemovalHook implements GameParticipantRemovalHook {

    private final BasketballStatsRepository basketballStatsRepository;
    private final PickleballStatsRepository pickleballStatsRepository;
    private final TennisStatsRepository tennisStatsRepository;
    private final VolleyballStatsRepository volleyballStatsRepository;
    private final FootballOffensiveStatsRepository footballOffensiveStatsRepository;
    private final FootballDefensiveStatsRepository footballDefensiveStatsRepository;
    private final FootballSpecialTeamsStatsRepository footballSpecialTeamsStatsRepository;
    private final BaseballBattingStatsRepository baseballBattingStatsRepository;
    private final BaseballPitchingStatsRepository baseballPitchingStatsRepository;
    private final BaseballFieldingStatsRepository baseballFieldingStatsRepository;

    @Autowired
    public StatisticParticipantRemovalHook(
            BasketballStatsRepository basketballStatsRepository,
            PickleballStatsRepository pickleballStatsRepository,
            TennisStatsRepository tennisStatsRepository,
            VolleyballStatsRepository volleyballStatsRepository,
            FootballOffensiveStatsRepository footballOffensiveStatsRepository,
            FootballDefensiveStatsRepository footballDefensiveStatsRepository,
            FootballSpecialTeamsStatsRepository footballSpecialTeamsStatsRepository,
            BaseballBattingStatsRepository baseballBattingStatsRepository,
            BaseballPitchingStatsRepository baseballPitchingStatsRepository,
            BaseballFieldingStatsRepository baseballFieldingStatsRepository) {
        this.basketballStatsRepository = basketballStatsRepository;
        this.pickleballStatsRepository = pickleballStatsRepository;
        this.tennisStatsRepository = tennisStatsRepository;
        this.volleyballStatsRepository = volleyballStatsRepository;
        this.footballOffensiveStatsRepository = footballOffensiveStatsRepository;
        this.footballDefensiveStatsRepository = footballDefensiveStatsRepository;
        this.footballSpecialTeamsStatsRepository = footballSpecialTeamsStatsRepository;
        this.baseballBattingStatsRepository = baseballBattingStatsRepository;
        this.baseballPitchingStatsRepository = baseballPitchingStatsRepository;
        this.baseballFieldingStatsRepository = baseballFieldingStatsRepository;
    }

    @Override
    public void onAccountsRemoved(Long gameId, SportType sportType, Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return;
        }
        List<BiFunction<Long, Collection<Long>, Integer>> deletes =
                switch (sportType) {
                    case BASKETBALL -> List.of(basketballStatsRepository::deleteForGameAndUsers);
                    case PICKLEBALL -> List.of(pickleballStatsRepository::deleteForGameAndUsers);
                    case TENNIS -> List.of(tennisStatsRepository::deleteForGameAndUsers);
                    case VOLLEYBALL -> List.of(volleyballStatsRepository::deleteForGameAndUsers);
                    case FOOTBALL ->
                        List.of(
                                footballOffensiveStatsRepository::deleteForGameAndUsers,
                                footballDefensiveStatsRepository::deleteForGameAndUsers,
                                footballSpecialTeamsStatsRepository::deleteForGameAndUsers);
                    case BASEBALL ->
                        List.of(
                                baseballBattingStatsRepository::deleteForGameAndUsers,
                                baseballPitchingStatsRepository::deleteForGameAndUsers,
                                baseballFieldingStatsRepository::deleteForGameAndUsers);
                    case SOFTBALL, SWIM -> List.of();
                };
        deletes.forEach(delete -> delete.apply(gameId, userIds));
    }
}
