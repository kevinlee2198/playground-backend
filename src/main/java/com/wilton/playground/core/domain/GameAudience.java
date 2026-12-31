package com.wilton.playground.core.domain;

public final class GameAudience {

    private static final String CLOSED_BY_THE_LEAGUE = "exists (select 1 from season s"
            + " join league l on l.id = s.league_id where l.visibility = 'UNLISTED' and s.id = ";

    public static final String SQL =
            "case when " + CLOSED_BY_THE_LEAGUE + "g.season_id) then 'PRIVATE' else g.visibility end";

    static final String CLOSED_FORMULA = CLOSED_BY_THE_LEAGUE + "season_id)";

    static final String FORMULA = "case when " + CLOSED_FORMULA + " then 'PRIVATE' else visibility end";

    private GameAudience() {}
}
