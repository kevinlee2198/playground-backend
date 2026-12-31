package com.wilton.playground.core.domain;

public final class GameAudience {

    private static final String CLOSED_BY_THE_LEAGUE = "case when exists (select 1 from season s"
            + " join league l on l.id = s.league_id where l.visibility = 'UNLISTED' and s.id = ";

    public static final String SQL = CLOSED_BY_THE_LEAGUE + "g.season_id) then 'PRIVATE' else g.visibility end";

    static final String FORMULA = CLOSED_BY_THE_LEAGUE + "season_id) then 'PRIVATE' else visibility end";

    static final String CLOSED_FORMULA = CLOSED_BY_THE_LEAGUE + "season_id) then true else false end";

    private GameAudience() {}
}
