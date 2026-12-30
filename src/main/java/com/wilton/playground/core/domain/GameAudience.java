package com.wilton.playground.core.domain;

/**
 * Who sees a game: the visibility chosen for it, but PRIVATE in a season of an UNLISTED league. Whatever lets a person
 * see a game asks this, never the stored visibility.
 */
public final class GameAudience {

    private static final String CLOSED_BY_THE_LEAGUE = "case when exists (select 1 from season s"
            + " join league l on l.id = s.league_id where l.visibility = 'UNLISTED' and s.id = ";

    /** For a query on a {@code game} named {@code g}. */
    public static final String SQL = CLOSED_BY_THE_LEAGUE + "g.season_id) then 'PRIVATE' else g.visibility end";

    static final String FORMULA = CLOSED_BY_THE_LEAGUE + "season_id) then 'PRIVATE' else visibility end";

    private GameAudience() {}
}
