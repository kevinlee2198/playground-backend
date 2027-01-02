CREATE
EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS unaccent;

CREATE FUNCTION search_text(value TEXT) RETURNS TEXT
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    RETURN trim(regexp_replace(replace(lower(unaccent('unaccent'::regdictionary, value)), '''', ''), '[^[:alnum:]]+', ' ', 'g'));

CREATE SEQUENCE playground_user_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE person_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE game_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE basketball_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE chat_room_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE chat_message_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE chat_room_member_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE follow_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE user_block_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE follow_request_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE game_side_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE game_athlete_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE game_media_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE notification_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE pickleball_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE tennis_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE football_offensive_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE football_defensive_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE football_special_teams_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE baseball_batting_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE baseball_pitching_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE baseball_fielding_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE user_preferences_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE venue_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE game_member_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE volleyball_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE points_score_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE sets_score_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE tennis_score_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE soccer_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE resource_metadata_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE community_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE membership_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE season_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE division_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE league_team_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE league_team_player_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE game_series_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE invitation_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE invite_link_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE game_change_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE report_case_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE report_action_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE report_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE playground_user
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('playground_user_seq'),
    keycloak_sub       TEXT NOT NULL,
    first_name         TEXT,
    last_name          TEXT,
    display_name       TEXT,
    biography          TEXT,
    email              TEXT,
    username           TEXT,
    locale                        TEXT NOT NULL,
    birth_date                    DATE NOT NULL,
    height_cm                     REAL,
    weight_kg                     REAL,
    athletic_profile_visibility   TEXT NOT NULL DEFAULT 'PRIVATE',
    created_date                  TIMESTAMPTZ,
    last_modified_date            TIMESTAMPTZ,
    search_names                  TEXT GENERATED ALWAYS AS (
        '| ' || search_text(COALESCE(username, '')) || ' | ' || search_text(COALESCE(display_name, '')) || ' |') STORED,
    search_real_name              TEXT GENERATED ALWAYS AS (
        ' ' || search_text(COALESCE(first_name, '') || ' ' || COALESCE(last_name, '')) || ' |') STORED,
    CONSTRAINT playground_user_username_uq UNIQUE (username),
    CONSTRAINT playground_user_keycloak_sub_uq UNIQUE (keycloak_sub),
    CONSTRAINT playground_user_athletic_visibility_ck CHECK (athletic_profile_visibility IN ('PUBLIC','FOLLOWERS_ONLY','PRIVATE'))
);

CREATE INDEX playground_user_search_idx ON playground_user
    USING gin ((search_names || search_real_name) gin_trgm_ops);

CREATE TABLE person (
    id                 BIGINT      PRIMARY KEY DEFAULT nextval('person_seq'),
    user_id            BIGINT,
    name               TEXT,
    added_by_user_id   BIGINT,
    source             TEXT,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_person_user FOREIGN KEY (user_id) REFERENCES playground_user (id),
    CONSTRAINT fk_person_added_by FOREIGN KEY (added_by_user_id) REFERENCES playground_user (id),
    CONSTRAINT person_source_chk CHECK (source IN ('ORGANIZER', 'MEMBER')),
    CONSTRAINT person_name_len CHECK (char_length(name) BETWEEN 1 AND 50),
    CONSTRAINT person_account_or_name CHECK (user_id IS NOT NULL OR name IS NOT NULL),
    CONSTRAINT person_own_row CHECK (
        source IS NOT NULL OR (user_id IS NOT NULL AND name IS NULL AND added_by_user_id IS NULL)
    ),
    CONSTRAINT person_typed_in_by_somebody CHECK (source IS NULL OR added_by_user_id IS NOT NULL)
);
CREATE UNIQUE INDEX person_own_row_uq ON person (user_id) WHERE source IS NULL;
CREATE INDEX person_user_id_idx ON person (user_id);
CREATE INDEX person_added_by_name_idx ON person (added_by_user_id, source, lower(name), id);


CREATE TABLE time_zone_area
(
    tzid TEXT                     NOT NULL,
    area geometry(Geometry, 4326) NOT NULL
);

CREATE INDEX time_zone_area_idx ON time_zone_area USING GIST (area);


CREATE TABLE venue
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('venue_seq'),
    name               TEXT                   NOT NULL,
    street             TEXT,
    city               TEXT                   NOT NULL,
    state              TEXT,
    postal_code        TEXT,
    country            TEXT                   NOT NULL,
    geo                geography(Point, 4326) NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    search_name        TEXT GENERATED ALWAYS AS (' ' || search_text(name)) STORED
);

CREATE INDEX venue_geo_idx ON venue USING GIST (geo);
CREATE INDEX venue_name_search_idx ON venue USING gin (search_name gin_trgm_ops);

CREATE TABLE venue_map_place
(
    source       TEXT   NOT NULL CHECK (source IN ('GEOAPIFY', 'OPENSTREETMAP')),
    map_place_id TEXT   NOT NULL,
    venue_id     BIGINT NOT NULL REFERENCES venue (id) ON DELETE CASCADE,
    PRIMARY KEY (source, map_place_id)
);

CREATE INDEX venue_map_place_venue_idx ON venue_map_place (venue_id);


CREATE TABLE game
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_seq'),
    sport_type         TEXT        NOT NULL,
    game_status        TEXT        NOT NULL,
    cancel_note        TEXT,
    description        TEXT,
    start_date         TIMESTAMPTZ NOT NULL,
    end_date           TIMESTAMPTZ,
    started_at         TIMESTAMPTZ,
    ended_at           TIMESTAMPTZ,
    time_zone          TEXT        NOT NULL,
    venue_id           BIGINT REFERENCES venue (id) ON DELETE RESTRICT,
    place_name         TEXT,
    place_street       TEXT,
    place_city         TEXT,
    place_state        TEXT,
    place_postal_code  TEXT,
    place_country      TEXT,
    place_geo          geography(Point, 4326),
    court              TEXT,
    visibility         TEXT        NOT NULL DEFAULT 'PUBLIC',
    stat_entry_mode    TEXT        DEFAULT 'OPEN',
    places             INT,
    origin                TEXT        NOT NULL DEFAULT 'PLANNED',
    start_day             DATE,
    result_recorded_at    TIMESTAMPTZ,
    result_recorded_by_id BIGINT,
    record_request_id     UUID,
    share_token           TEXT,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT game_status_chk CHECK (game_status IN ('SCHEDULED', 'IN_PROGRESS', 'COMPLETE', 'CANCELLED')),
    CONSTRAINT game_cancel_note_when_cancelled CHECK (cancel_note IS NULL OR game_status = 'CANCELLED'),
    CONSTRAINT game_place_address_whole CHECK ((place_city IS NULL) = (place_country IS NULL)),
    CONSTRAINT game_place_details_need_city CHECK (place_city IS NOT NULL
        OR num_nonnulls(place_street, place_state, place_postal_code, place_geo) = 0),
    CONSTRAINT game_place_name_length CHECK (char_length(place_name) BETWEEN 1 AND 200),
    CONSTRAINT game_place_or_venue CHECK (venue_id IS NULL OR num_nonnulls(
        place_name, place_street, place_city, place_state, place_postal_code, place_country, place_geo) = 0),
    CONSTRAINT game_court_needs_place CHECK (court IS NULL
        OR place_name IS NOT NULL OR place_city IS NOT NULL OR venue_id IS NOT NULL),
    CONSTRAINT game_court_length CHECK (char_length(court) BETWEEN 1 AND 50),
    CONSTRAINT game_places_positive CHECK (places > 0),
    CONSTRAINT game_origin_chk CHECK (origin IN ('PLANNED', 'LOGGED')),
    CONSTRAINT game_recording_atomic CHECK (
        (result_recorded_at IS NULL AND record_request_id IS NULL AND result_recorded_by_id IS NULL)
     OR (result_recorded_at IS NOT NULL AND record_request_id IS NOT NULL)),
    CONSTRAINT game_logged_is_recorded CHECK (origin = 'PLANNED' OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_start_day_recorded CHECK (start_day IS NULL OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_recorded_is_complete CHECK (result_recorded_at IS NULL OR game_status = 'COMPLETE'),
    CONSTRAINT game_recorded_self_report CHECK (result_recorded_at IS NULL OR stat_entry_mode = 'SELF_REPORT'),
    CONSTRAINT game_start_day_matches_date CHECK (start_day IS NULL OR start_date BETWEEN
          (start_day::timestamp AT TIME ZONE 'UTC') - interval '14 hours'
      AND (start_day::timestamp AT TIME ZONE 'UTC') + interval '12 hours'),
    CONSTRAINT game_share_token_iff_link CHECK ((visibility = 'LINK') = (share_token IS NOT NULL)),
    CONSTRAINT game_share_token_format CHECK (share_token IS NULL OR share_token ~ '^[A-Za-z0-9_-]{22}$'),
    CONSTRAINT fk_game_result_recorded_by FOREIGN KEY (result_recorded_by_id)
        REFERENCES playground_user (id) ON DELETE SET NULL
);

CREATE INDEX game_status_start_date_idx ON game (game_status, start_date);
CREATE INDEX game_status_played_at_idx ON game (game_status, COALESCE(started_at, start_date));
CREATE INDEX game_sport_played_at_idx ON game (sport_type, COALESCE(started_at, start_date));
CREATE INDEX game_last_played_at_idx ON game (COALESCE(ended_at, started_at, start_date));
CREATE INDEX game_venue_played_at_idx ON game (venue_id, COALESCE(started_at, start_date)) WHERE venue_id IS NOT NULL;
CREATE INDEX game_place_geo_idx ON game USING GIST (place_geo) WHERE place_geo IS NOT NULL;
CREATE UNIQUE INDEX game_record_request_uidx ON game (result_recorded_by_id, record_request_id)
    INCLUDE (result_recorded_at, origin)
    WHERE result_recorded_by_id IS NOT NULL;
CREATE UNIQUE INDEX game_share_token_uidx ON game (share_token) WHERE share_token IS NOT NULL;


CREATE TABLE game_member (
    id BIGINT PRIMARY KEY DEFAULT nextval('game_member_seq'),
    game_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role TEXT NOT NULL,
    created_by BIGINT,
    last_modified_by BIGINT,
    created_date TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT game_member_game_user_uq UNIQUE (game_id, user_id),
    CONSTRAINT fk_game_member_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_member_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX game_member_user_id_idx ON game_member (user_id);


CREATE TABLE chat_room
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('chat_room_seq'),
    name               TEXT,
    room_type          TEXT    NOT NULL   DEFAULT 'GROUP',
    read_only_at       TIMESTAMPTZ,
    last_message_date  TIMESTAMPTZ NOT NULL,
    request_id         UUID,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT chk_group_chat_has_name CHECK (room_type = 'DIRECT_MESSAGE' OR name IS NOT NULL)
);
CREATE INDEX chat_room_type_idx ON chat_room (room_type) WHERE room_type = 'DIRECT_MESSAGE';
CREATE UNIQUE INDEX chat_room_request_uidx ON chat_room (created_by, request_id) WHERE request_id IS NOT NULL;

CREATE TABLE chat_message
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('chat_message_seq'),
    room_id            BIGINT NOT NULL,
    sender_id          BIGINT,
    reply_to_id        BIGINT,

    message_type       TEXT   NOT NULL,
    system_message_type TEXT,
    metadata           JSONB,

    content            TEXT,
    caption            TEXT,

    request_id         UUID,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    deleted_date       TIMESTAMPTZ,

    CONSTRAINT fk_chat_message_room FOREIGN KEY (room_id) REFERENCES chat_room (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_message_sender FOREIGN KEY (sender_id) REFERENCES playground_user (id),
    CONSTRAINT fk_chat_message_reply FOREIGN KEY (reply_to_id) REFERENCES chat_message (id),
    CONSTRAINT chk_chat_message_user_msg_sender CHECK (message_type NOT IN ('TEXT', 'MEDIA') OR sender_id IS NOT NULL),
    CONSTRAINT chk_chat_message_system_msg_type CHECK (message_type <> 'SYSTEM' OR system_message_type IN ('MEMBER_JOINED', 'MEMBER_LEFT')),
    CONSTRAINT chk_chat_message_system_msg_no_reply CHECK (message_type <> 'SYSTEM' OR reply_to_id IS NULL),
    CONSTRAINT chk_chat_message_system_msg_no_delete CHECK (message_type <> 'SYSTEM' OR deleted_date IS NULL),
    CONSTRAINT chk_chat_message_text_has_content CHECK (
        message_type <> 'TEXT' OR deleted_date IS NOT NULL OR (content IS NOT NULL AND content <> '')),
    CONSTRAINT chk_chat_message_deleted_is_erased CHECK (deleted_date IS NULL OR (content IS NULL AND caption IS NULL))
);

CREATE INDEX chat_message_room_created_date_idx ON chat_message (room_id, created_date);
CREATE INDEX chat_message_sender_id_idx ON chat_message (sender_id);
CREATE UNIQUE INDEX chat_message_request_uidx ON chat_message (created_by, request_id) WHERE request_id IS NOT NULL;


CREATE TABLE chat_room_member
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('chat_room_member_seq'),
    chat_room_id       BIGINT NOT NULL,
    user_id            BIGINT NOT NULL,
    role               TEXT   NOT NULL,
    read_date          TIMESTAMPTZ NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT chat_room_member_room_user_uq UNIQUE (chat_room_id, user_id),
    CONSTRAINT fk_chat_room_member_room FOREIGN KEY (chat_room_id) REFERENCES chat_room (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_room_member_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX chat_room_member_user_id_idx ON chat_room_member (user_id);


CREATE TABLE follow
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('follow_seq'),
    follower_id        BIGINT NOT NULL,
    following_id       BIGINT NOT NULL,
    created_date       TIMESTAMPTZ NOT NULL,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_follow_follower FOREIGN KEY (follower_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_follow_following FOREIGN KEY (following_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT chk_no_self_follow CHECK (follower_id <> following_id)
);

CREATE UNIQUE INDEX follow_follower_following_ux ON follow (follower_id, following_id);
CREATE INDEX follow_following_id_created_idx ON follow (following_id, created_date DESC, id DESC);
CREATE INDEX follow_follower_id_created_idx ON follow (follower_id, created_date DESC, id DESC);

CREATE TABLE follow_request
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('follow_request_seq'),
    requester_id       BIGINT NOT NULL,
    target_id          BIGINT NOT NULL,
    created_date       TIMESTAMPTZ NOT NULL,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_follow_request_requester FOREIGN KEY (requester_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_follow_request_target FOREIGN KEY (target_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT chk_no_self_request CHECK (requester_id <> target_id)
);

CREATE UNIQUE INDEX follow_request_requester_target_ux ON follow_request (requester_id, target_id);
CREATE INDEX follow_request_target_created_idx ON follow_request (target_id, created_date DESC, id DESC);

CREATE TABLE user_block
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('user_block_seq'),
    blocker_id         BIGINT NOT NULL,
    blocked_id         BIGINT NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_user_block_blocker FOREIGN KEY (blocker_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_block_blocked FOREIGN KEY (blocked_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT chk_no_self_block CHECK (blocker_id <> blocked_id)
);

CREATE UNIQUE INDEX user_block_blocker_blocked_ux ON user_block (blocker_id, blocked_id);
CREATE INDEX user_block_blocked_blocker_idx ON user_block (blocked_id, blocker_id);

CREATE TABLE user_preferences
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('user_preferences_seq'),
    user_id            BIGINT      NOT NULL,
    profile_visibility VARCHAR(20) NOT NULL DEFAULT 'PUBLIC',
    show_game_history  BOOLEAN     NOT NULL DEFAULT TRUE,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT user_preferences_user_uq UNIQUE (user_id),
    CONSTRAINT fk_user_preferences_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE TABLE game_side
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_side_seq'),
    game_id            BIGINT NOT NULL,
    side_number        INTEGER NOT NULL,
    name               TEXT,
    description        TEXT,
    request_id         UUID,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT game_side_game_side_number_uq UNIQUE (game_id, side_number),
    CONSTRAINT game_side_id_game_uq UNIQUE (id, game_id),
    CONSTRAINT fk_game_side_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX game_side_request_uidx ON game_side (game_id, request_id)
    WHERE request_id IS NOT NULL;

CREATE TABLE game_athlete
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_athlete_seq'),
    game_id            BIGINT NOT NULL,
    side_id            BIGINT,
    person_id          BIGINT NOT NULL,
    request_id         UUID,
    answer             TEXT CHECK (answer IN ('IN', 'WAITING', 'OUT')),
    waiting_since      TIMESTAMPTZ,
    brought_by_athlete_id      BIGINT,
    invited_by_id      BIGINT,
    plays              BOOLEAN NOT NULL GENERATED ALWAYS AS (COALESCE(answer = 'IN', side_id IS NOT NULL)) STORED,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT game_athlete_waiting_since_when CHECK
        ((answer IS NOT DISTINCT FROM 'WAITING') = (waiting_since IS NOT NULL)),
    CONSTRAINT game_athlete_waits_without_side CHECK (answer IS DISTINCT FROM 'WAITING' OR side_id IS NULL),
    CONSTRAINT game_athlete_not_brought_by_themself CHECK (brought_by_athlete_id <> id),
    CONSTRAINT game_athlete_game_person_uq UNIQUE (game_id, person_id),
    CONSTRAINT game_athlete_id_game_uq UNIQUE (id, game_id),
    CONSTRAINT fk_game_athlete_brought_by
        FOREIGN KEY (brought_by_athlete_id, game_id) REFERENCES game_athlete (id, game_id)
        ON DELETE SET NULL (brought_by_athlete_id),
    CONSTRAINT fk_game_athlete_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_athlete_side
        FOREIGN KEY (side_id, game_id) REFERENCES game_side (id, game_id) ON DELETE CASCADE,
    CONSTRAINT fk_game_athlete_person FOREIGN KEY (person_id) REFERENCES person (id),
    CONSTRAINT fk_game_athlete_invited_by
        FOREIGN KEY (invited_by_id) REFERENCES playground_user (id) ON DELETE SET NULL
);

CREATE INDEX game_athlete_person_game_idx ON game_athlete (person_id, game_id) INCLUDE (plays, answer);
CREATE INDEX game_athlete_side_idx ON game_athlete (side_id);
CREATE INDEX game_athlete_brought_by_athlete_idx ON game_athlete (brought_by_athlete_id) WHERE brought_by_athlete_id IS NOT NULL;
CREATE INDEX game_athlete_invited_by_idx ON game_athlete (invited_by_id) WHERE invited_by_id IS NOT NULL;
CREATE UNIQUE INDEX game_athlete_request_uidx ON game_athlete (game_id, request_id)
    WHERE request_id IS NOT NULL;

CREATE TABLE game_tag
(
    game_id            BIGINT NOT NULL,
    user_id            BIGINT NOT NULL,
    tagged_by_id       BIGINT,
    dismissed_at       TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    PRIMARY KEY (game_id, user_id),
    CONSTRAINT game_tag_not_self CHECK (tagged_by_id IS NULL OR tagged_by_id <> user_id),
    CONSTRAINT fk_game_tag_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_tag_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_tag_tagged_by FOREIGN KEY (tagged_by_id) REFERENCES playground_user (id) ON DELETE SET NULL
);
CREATE INDEX game_tag_user_idx ON game_tag (user_id);
CREATE INDEX game_tag_tagged_by_idx ON game_tag (tagged_by_id) WHERE tagged_by_id IS NOT NULL;

CREATE TABLE game_self_removal
(
    game_id            BIGINT NOT NULL,
    user_id            BIGINT NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    PRIMARY KEY (game_id, user_id),
    CONSTRAINT fk_game_self_removal_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_self_removal_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);
CREATE INDEX game_self_removal_user_idx ON game_self_removal (user_id);

CREATE TABLE game_add_notice
(
    game_id            BIGINT NOT NULL,
    user_id            BIGINT NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    PRIMARY KEY (game_id, user_id),
    CONSTRAINT fk_game_add_notice_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_add_notice_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);
CREATE INDEX game_add_notice_user_idx ON game_add_notice (user_id);


CREATE TABLE notification
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('notification_seq'),
    user_id            BIGINT,
    cause_id           UUID    NOT NULL,
    template           TEXT    NOT NULL,
    token_map          JSONB,
    is_read            BOOLEAN NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT notification_cause_uq UNIQUE (cause_id, user_id, template),
    CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX notification_user_id_idx ON notification (user_id);
CREATE INDEX notification_unread_idx ON notification (user_id) WHERE NOT is_read;
CREATE INDEX notification_template_idx ON notification (template);


CREATE TABLE basketball_stats
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('basketball_stats_seq'),
    athlete_id                BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,

    points                    INTEGER,
    assists                   INTEGER,
    total_rebounds            INTEGER,
    offensive_rebounds        INTEGER,
    defensive_rebounds        INTEGER,
    steals                    INTEGER,
    blocks                    INTEGER,
    turnovers                 INTEGER,
    personal_fouls            INTEGER,

    field_goals_made          INTEGER,
    field_goals_attempted     INTEGER,
    field_goal_percentage     REAL,

    three_pointers_made       INTEGER,
    three_pointers_attempted  INTEGER,
    three_pointers_percentage REAL,

    two_pointers_made         INTEGER,
    two_pointers_attempted    INTEGER,
    two_pointer_percentage    REAL,

    free_throws_made          INTEGER,
    free_throws_attempted     INTEGER,
    free_throw_percentage     REAL,

    created_by                BIGINT,
    last_modified_by          BIGINT,
    created_date              TIMESTAMPTZ,
    last_modified_date        TIMESTAMPTZ,
    version                   BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT basketball_stats_ranges CHECK (
        assists BETWEEN 0 AND 999
        AND offensive_rebounds BETWEEN 0 AND 999
        AND defensive_rebounds BETWEEN 0 AND 999
        AND steals BETWEEN 0 AND 999
        AND blocks BETWEEN 0 AND 999
        AND turnovers BETWEEN 0 AND 999
        AND personal_fouls BETWEEN 0 AND 999
        AND three_pointers_made BETWEEN 0 AND 999
        AND three_pointers_attempted BETWEEN 0 AND 999
        AND two_pointers_made BETWEEN 0 AND 999
        AND two_pointers_attempted BETWEEN 0 AND 999
        AND free_throws_made BETWEEN 0 AND 999
        AND free_throws_attempted BETWEEN 0 AND 999
    ),
    CONSTRAINT basketball_stats_rules CHECK (
        two_pointers_made <= two_pointers_attempted
        AND three_pointers_made <= three_pointers_attempted
        AND free_throws_made <= free_throws_attempted
    )
);


CREATE TABLE pickleball_stats
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('pickleball_stats_seq'),
    athlete_id         BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,

    aces               INTEGER,
    double_faults      INTEGER,
    faults             INTEGER,
    points_won         INTEGER,
    winners            INTEGER,
    unforced_errors    INTEGER,
    forced_errors      INTEGER,
    dinks              INTEGER,
    drives             INTEGER,
    drops              INTEGER,
    lobs               INTEGER,
    volleys            INTEGER,
    overheads          INTEGER,

    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    version            BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT pickleball_stats_ranges CHECK (
        aces BETWEEN 0 AND 999
        AND double_faults BETWEEN 0 AND 999
        AND faults BETWEEN 0 AND 999
        AND points_won BETWEEN 0 AND 999
        AND winners BETWEEN 0 AND 999
        AND unforced_errors BETWEEN 0 AND 999
        AND forced_errors BETWEEN 0 AND 999
        AND dinks BETWEEN 0 AND 999
        AND drives BETWEEN 0 AND 999
        AND drops BETWEEN 0 AND 999
        AND lobs BETWEEN 0 AND 999
        AND volleys BETWEEN 0 AND 999
        AND overheads BETWEEN 0 AND 999
    )
);


CREATE TABLE tennis_stats
(
    id                          BIGINT PRIMARY KEY DEFAULT nextval('tennis_stats_seq'),
    athlete_id                  BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,

    aces                        INTEGER,
    double_faults               INTEGER,
    first_serves_in             INTEGER,
    first_serve_attempts        INTEGER,
    first_serve_points_won      INTEGER,
    first_serve_points_played   INTEGER,
    second_serve_points_won     INTEGER,
    second_serve_points_played  INTEGER,
    break_points_converted      INTEGER,
    break_point_opportunities   INTEGER,
    break_points_saved          INTEGER,
    break_points_faced          INTEGER,
    return_points_won           INTEGER,
    return_points_played        INTEGER,
    winners                     INTEGER,
    unforced_errors             INTEGER,
    total_points_won            INTEGER,

    created_by                  BIGINT,
    last_modified_by            BIGINT,
    created_date                TIMESTAMPTZ,
    last_modified_date          TIMESTAMPTZ,
    version                     BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT tennis_stats_ranges CHECK (
        aces BETWEEN 0 AND 999
        AND double_faults BETWEEN 0 AND 999
        AND first_serves_in BETWEEN 0 AND 999
        AND first_serve_attempts BETWEEN 0 AND 999
        AND first_serve_points_won BETWEEN 0 AND 999
        AND first_serve_points_played BETWEEN 0 AND 999
        AND second_serve_points_won BETWEEN 0 AND 999
        AND second_serve_points_played BETWEEN 0 AND 999
        AND break_points_converted BETWEEN 0 AND 999
        AND break_point_opportunities BETWEEN 0 AND 999
        AND break_points_saved BETWEEN 0 AND 999
        AND break_points_faced BETWEEN 0 AND 999
        AND return_points_won BETWEEN 0 AND 999
        AND return_points_played BETWEEN 0 AND 999
        AND winners BETWEEN 0 AND 999
        AND unforced_errors BETWEEN 0 AND 999
        AND total_points_won BETWEEN 0 AND 999
    ),
    CONSTRAINT tennis_stats_rules CHECK (
        first_serves_in <= first_serve_attempts
        AND first_serve_points_won <= first_serve_points_played
        AND second_serve_points_won <= second_serve_points_played
        AND break_points_converted <= break_point_opportunities
        AND break_points_saved <= break_points_faced
        AND return_points_won <= return_points_played
    )
);


CREATE TABLE football_offensive_stats
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('football_offensive_stats_seq'),
    athlete_id                BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,

    completions               INTEGER,
    pass_attempts             INTEGER,
    passing_yards             INTEGER,
    passing_touchdowns        INTEGER,
    interceptions_thrown      INTEGER,
    sacks_taken               INTEGER,
    sack_yards_lost           INTEGER,
    rush_attempts             INTEGER,
    rushing_yards             INTEGER,
    rushing_touchdowns        INTEGER,
    fumbles                   INTEGER,
    fumbles_lost              INTEGER,
    receptions                INTEGER,
    targets                   INTEGER,
    receiving_yards           INTEGER,
    receiving_touchdowns      INTEGER,

    created_by                BIGINT,
    last_modified_by          BIGINT,
    created_date              TIMESTAMPTZ,
    last_modified_date        TIMESTAMPTZ,
    version                   BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT football_offensive_stats_ranges CHECK (
        completions BETWEEN 0 AND 999
        AND pass_attempts BETWEEN 0 AND 999
        AND passing_yards BETWEEN -99 AND 999
        AND passing_touchdowns BETWEEN 0 AND 999
        AND interceptions_thrown BETWEEN 0 AND 999
        AND sacks_taken BETWEEN 0 AND 999
        AND sack_yards_lost BETWEEN 0 AND 999
        AND rush_attempts BETWEEN 0 AND 999
        AND rushing_yards BETWEEN -99 AND 999
        AND rushing_touchdowns BETWEEN 0 AND 999
        AND fumbles BETWEEN 0 AND 999
        AND fumbles_lost BETWEEN 0 AND 999
        AND receptions BETWEEN 0 AND 999
        AND targets BETWEEN 0 AND 999
        AND receiving_yards BETWEEN -99 AND 999
        AND receiving_touchdowns BETWEEN 0 AND 999
    ),
    CONSTRAINT football_offensive_stats_rules CHECK (
        completions <= pass_attempts
        AND fumbles_lost <= fumbles
        AND receptions <= targets
    )
);


CREATE TABLE football_defensive_stats
(
    id                                BIGINT PRIMARY KEY DEFAULT nextval('football_defensive_stats_seq'),
    athlete_id                        BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,

    solo_tackles                      INTEGER,
    assisted_tackles                  INTEGER,
    sacks                             INTEGER,
    tackles_for_loss                  INTEGER,
    passes_defended                   INTEGER,
    interceptions                     INTEGER,
    interception_return_yards         INTEGER,
    interception_return_touchdowns    INTEGER,
    forced_fumbles                    INTEGER,
    fumble_recoveries                 INTEGER,
    fumble_return_yards               INTEGER,
    fumble_return_touchdowns          INTEGER,
    safeties                          INTEGER,

    created_by                        BIGINT,
    last_modified_by                  BIGINT,
    created_date                      TIMESTAMPTZ,
    last_modified_date                TIMESTAMPTZ,
    version                           BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT football_defensive_stats_ranges CHECK (
        solo_tackles BETWEEN 0 AND 999
        AND assisted_tackles BETWEEN 0 AND 999
        AND sacks BETWEEN 0 AND 999
        AND tackles_for_loss BETWEEN 0 AND 999
        AND passes_defended BETWEEN 0 AND 999
        AND interceptions BETWEEN 0 AND 999
        AND interception_return_yards BETWEEN -99 AND 999
        AND interception_return_touchdowns BETWEEN 0 AND 999
        AND forced_fumbles BETWEEN 0 AND 999
        AND fumble_recoveries BETWEEN 0 AND 999
        AND fumble_return_yards BETWEEN -99 AND 999
        AND fumble_return_touchdowns BETWEEN 0 AND 999
        AND safeties BETWEEN 0 AND 999
    )
);


CREATE TABLE football_special_teams_stats
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('football_special_teams_stats_seq'),
    athlete_id                BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,

    field_goals_made          INTEGER,
    field_goals_attempted     INTEGER,
    longest_field_goal        INTEGER,
    extra_points_made         INTEGER,
    extra_points_attempted    INTEGER,
    punts                     INTEGER,
    punt_yards                INTEGER,
    longest_punt              INTEGER,
    punt_returns              INTEGER,
    punt_return_yards         INTEGER,
    punt_return_touchdowns    INTEGER,
    kick_returns              INTEGER,
    kick_return_yards         INTEGER,
    kick_return_touchdowns    INTEGER,

    created_by                BIGINT,
    last_modified_by          BIGINT,
    created_date              TIMESTAMPTZ,
    last_modified_date        TIMESTAMPTZ,
    version                   BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT football_special_teams_stats_ranges CHECK (
        field_goals_made BETWEEN 0 AND 999
        AND field_goals_attempted BETWEEN 0 AND 999
        AND longest_field_goal BETWEEN 0 AND 999
        AND extra_points_made BETWEEN 0 AND 999
        AND extra_points_attempted BETWEEN 0 AND 999
        AND punts BETWEEN 0 AND 999
        AND punt_yards BETWEEN 0 AND 999
        AND longest_punt BETWEEN 0 AND 999
        AND punt_returns BETWEEN 0 AND 999
        AND punt_return_yards BETWEEN -99 AND 999
        AND punt_return_touchdowns BETWEEN 0 AND 999
        AND kick_returns BETWEEN 0 AND 999
        AND kick_return_yards BETWEEN -99 AND 999
        AND kick_return_touchdowns BETWEEN 0 AND 999
    ),
    CONSTRAINT football_special_teams_stats_rules CHECK (
        field_goals_made <= field_goals_attempted
        AND extra_points_made <= extra_points_attempted
    )
);


CREATE TABLE baseball_batting_stats
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('baseball_batting_stats_seq'),
    athlete_id         BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,
    at_bats            INTEGER,
    runs               INTEGER,
    hits               INTEGER,
    doubles            INTEGER,
    triples            INTEGER,
    home_runs          INTEGER,
    rbi                INTEGER,
    walks              INTEGER,
    strikeouts         INTEGER,
    stolen_bases       INTEGER,
    caught_stealing    INTEGER,
    hit_by_pitch       INTEGER,
    sacrifices         INTEGER,
    batting_average    REAL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    version            BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT baseball_batting_stats_ranges CHECK (
        at_bats BETWEEN 0 AND 999
        AND runs BETWEEN 0 AND 999
        AND hits BETWEEN 0 AND 999
        AND doubles BETWEEN 0 AND 999
        AND triples BETWEEN 0 AND 999
        AND home_runs BETWEEN 0 AND 999
        AND rbi BETWEEN 0 AND 999
        AND walks BETWEEN 0 AND 999
        AND strikeouts BETWEEN 0 AND 999
        AND stolen_bases BETWEEN 0 AND 999
        AND caught_stealing BETWEEN 0 AND 999
        AND hit_by_pitch BETWEEN 0 AND 999
        AND sacrifices BETWEEN 0 AND 999
    ),
    CONSTRAINT baseball_batting_stats_rules CHECK (
        hits <= at_bats
        AND COALESCE(doubles, 0) + COALESCE(triples, 0) + COALESCE(home_runs, 0) <= hits
    )
);


CREATE TABLE baseball_pitching_stats
(
    id                     BIGINT PRIMARY KEY DEFAULT nextval('baseball_pitching_stats_seq'),
    athlete_id             BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,
    innings_pitched_thirds INTEGER,
    hits_allowed           INTEGER,
    runs_allowed           INTEGER,
    earned_runs            INTEGER,
    walks                  INTEGER,
    strikeouts             INTEGER,
    home_runs_allowed      INTEGER,
    hit_batsmen            INTEGER,
    wild_pitches           INTEGER,
    pitch_count            INTEGER,
    win                    BOOLEAN,
    loss                   BOOLEAN,
    credited_save          BOOLEAN,
    era                    REAL,
    created_by             BIGINT,
    last_modified_by       BIGINT,
    created_date           TIMESTAMPTZ,
    last_modified_date     TIMESTAMPTZ,
    version                BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT baseball_pitching_stats_ranges CHECK (
        innings_pitched_thirds BETWEEN 0 AND 2997
        AND hits_allowed BETWEEN 0 AND 999
        AND runs_allowed BETWEEN 0 AND 999
        AND earned_runs BETWEEN 0 AND 999
        AND walks BETWEEN 0 AND 999
        AND strikeouts BETWEEN 0 AND 999
        AND home_runs_allowed BETWEEN 0 AND 999
        AND hit_batsmen BETWEEN 0 AND 999
        AND wild_pitches BETWEEN 0 AND 999
        AND pitch_count BETWEEN 0 AND 999
    ),
    CONSTRAINT baseball_pitching_stats_rules CHECK (
        earned_runs <= runs_allowed
        AND COALESCE(win::int, 0) + COALESCE(loss::int, 0) + COALESCE(credited_save::int, 0) <= 1
    )
);


CREATE TABLE baseball_fielding_stats
(
    id                   BIGINT PRIMARY KEY DEFAULT nextval('baseball_fielding_stats_seq'),
    athlete_id           BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,
    putouts              INTEGER,
    assists              INTEGER,
    errors               INTEGER,
    fielding_percentage  REAL,
    created_by           BIGINT,
    last_modified_by     BIGINT,
    created_date         TIMESTAMPTZ,
    last_modified_date   TIMESTAMPTZ,
    version              BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT baseball_fielding_stats_ranges CHECK (
        putouts BETWEEN 0 AND 999
        AND assists BETWEEN 0 AND 999
        AND errors BETWEEN 0 AND 999
    )
);

CREATE TABLE baseball_game_metadata
(
    game_id            BIGINT PRIMARY KEY,
    innings            INTEGER,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_baseball_game_metadata_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE TABLE basketball_game_metadata
(
    game_id            BIGINT PRIMARY KEY,
    format             TEXT NOT NULL,
    periods            INTEGER,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_basketball_game_metadata_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE TABLE football_game_metadata
(
    game_id            BIGINT PRIMARY KEY,
    format             TEXT NOT NULL,
    periods            INTEGER,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_football_game_metadata_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE TABLE tennis_game_metadata
(
    game_id            BIGINT PRIMARY KEY,
    format             TEXT NOT NULL,
    best_of            INTEGER,
    tiebreak_final_set BOOLEAN,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_tennis_game_metadata_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE TABLE pickleball_game_metadata
(
    game_id            BIGINT PRIMARY KEY,
    format             TEXT NOT NULL,
    best_of            INTEGER,
    points_per_game    INTEGER,
    win_by_two         BOOLEAN,
    scoring_type       TEXT,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_pickleball_game_metadata_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE TABLE volleyball_game_metadata (
    game_id            BIGINT PRIMARY KEY,
    format             TEXT NOT NULL,
    best_of            INTEGER,
    points_per_set     INTEGER,
    points_per_final_set INTEGER,
    win_by_two         BOOLEAN,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_volleyball_game_metadata_game
        FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE TABLE soccer_game_metadata
(
    game_id            BIGINT PRIMARY KEY,
    format             TEXT NOT NULL,
    periods            INTEGER,
    minutes_per_period INTEGER,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_soccer_game_metadata_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE TABLE points_score
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('points_score_seq'),
    side_id            BIGINT NOT NULL UNIQUE,
    points             INTEGER NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_points_score_side FOREIGN KEY (side_id) REFERENCES game_side (id) ON DELETE CASCADE,
    CONSTRAINT points_score_range CHECK (points BETWEEN 0 AND 999)
);

CREATE TABLE sets_score
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('sets_score_seq'),
    side_id            BIGINT NOT NULL UNIQUE,
    sets_won           INTEGER NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_sets_score_side FOREIGN KEY (side_id) REFERENCES game_side (id) ON DELETE CASCADE,
    CONSTRAINT sets_score_range CHECK (sets_won BETWEEN 0 AND 25)
);

CREATE TABLE sets_score_set
(
    sets_score_id BIGINT  NOT NULL,
    set_number    INTEGER NOT NULL,
    points        INTEGER NOT NULL,

    CONSTRAINT sets_score_set_pkey PRIMARY KEY (sets_score_id, set_number),
    CONSTRAINT fk_sets_score_set_score FOREIGN KEY (sets_score_id) REFERENCES sets_score (id) ON DELETE CASCADE,
    CONSTRAINT sets_score_set_number CHECK (set_number BETWEEN 1 AND 25),
    CONSTRAINT sets_score_set_range CHECK (points BETWEEN 0 AND 999)
);

CREATE TABLE tennis_score
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('tennis_score_seq'),
    side_id            BIGINT NOT NULL UNIQUE,
    sets_won           INTEGER NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_tennis_score_side FOREIGN KEY (side_id) REFERENCES game_side (id) ON DELETE CASCADE,
    CONSTRAINT tennis_score_range CHECK (sets_won BETWEEN 0 AND 25)
);

CREATE TABLE tennis_score_set
(
    tennis_score_id BIGINT  NOT NULL,
    set_number      INTEGER NOT NULL,
    games           INTEGER NOT NULL,
    tiebreak_points INTEGER,

    CONSTRAINT tennis_score_set_pkey PRIMARY KEY (tennis_score_id, set_number),
    CONSTRAINT fk_tennis_score_set_score FOREIGN KEY (tennis_score_id) REFERENCES tennis_score (id) ON DELETE CASCADE,
    CONSTRAINT tennis_score_set_number CHECK (set_number BETWEEN 1 AND 25),
    CONSTRAINT tennis_score_set_range CHECK (games BETWEEN 0 AND 99 AND tiebreak_points BETWEEN 0 AND 99)
);

CREATE TABLE volleyball_stats (
    id                 BIGINT DEFAULT nextval('volleyball_stats_seq') PRIMARY KEY,
    athlete_id         BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,
    kills              INTEGER,
    attack_errors      INTEGER,
    attack_attempts    INTEGER,
    aces               INTEGER,
    service_errors     INTEGER,
    blocks             INTEGER,
    block_errors       INTEGER,
    digs               INTEGER,
    reception_errors   INTEGER,
    assists            INTEGER,
    points             INTEGER,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    version            BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT volleyball_stats_ranges CHECK (
        kills BETWEEN 0 AND 999
        AND attack_errors BETWEEN 0 AND 999
        AND attack_attempts BETWEEN 0 AND 999
        AND aces BETWEEN 0 AND 999
        AND service_errors BETWEEN 0 AND 999
        AND blocks BETWEEN 0 AND 999
        AND block_errors BETWEEN 0 AND 999
        AND digs BETWEEN 0 AND 999
        AND reception_errors BETWEEN 0 AND 999
        AND assists BETWEEN 0 AND 999
    ),
    CONSTRAINT volleyball_stats_rules CHECK (
        COALESCE(kills, 0) + COALESCE(attack_errors, 0) <= attack_attempts
    )
);

CREATE TABLE soccer_stats
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('soccer_stats_seq'),
    athlete_id         BIGINT NOT NULL UNIQUE REFERENCES game_athlete (id) ON DELETE CASCADE,
    goals              INTEGER,
    assists            INTEGER,
    shots              INTEGER,
    shots_on_target    INTEGER,
    saves              INTEGER,
    yellow_cards       INTEGER,
    red_cards          INTEGER,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    version            BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT soccer_stats_ranges CHECK (
        goals BETWEEN 0 AND 999
        AND assists BETWEEN 0 AND 999
        AND shots BETWEEN 0 AND 999
        AND shots_on_target BETWEEN 0 AND 999
        AND saves BETWEEN 0 AND 999
        AND yellow_cards BETWEEN 0 AND 999
        AND red_cards BETWEEN 0 AND 999
    ),
    CONSTRAINT soccer_stats_rules CHECK (
        shots_on_target <= shots
    )
);


CREATE TABLE event_publication
(
    id                     UUID PRIMARY KEY,
    event_type             TEXT,
    listener_id            TEXT,
    serialized_event       TEXT,
    status                 TEXT,
    publication_date       TIMESTAMPTZ,
    completion_date        TIMESTAMPTZ,
    last_resubmission_date TIMESTAMPTZ,
    completion_attempts    INTEGER NOT NULL
);

CREATE INDEX event_publication_status_idx ON event_publication (status);
CREATE INDEX event_publication_listener_id_idx ON event_publication (listener_id);
CREATE INDEX event_publication_event_type_idx ON event_publication (event_type);


CREATE TABLE resource_metadata
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('resource_metadata_seq'),
    purpose            TEXT        NOT NULL,
    owner_entity_id    BIGINT      NOT NULL,
    user_id            BIGINT      NOT NULL REFERENCES playground_user (id),
    key                TEXT        NOT NULL,
    size               BIGINT      NOT NULL DEFAULT 0,
    format             TEXT        NOT NULL,
    resource_status    TEXT        NOT NULL,
    upload_id          TEXT,
    part_size          BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,

    CONSTRAINT resource_metadata_key_uq UNIQUE (key),
    CONSTRAINT resource_metadata_parts_chk CHECK ((upload_id IS NULL) = (part_size IS NULL)),
    CONSTRAINT resource_metadata_purpose_chk CHECK (purpose IN
        ('USER_PROFILE_PICTURE','GAME_MEDIA','CHAT_MEDIA','LEAGUE_LOGO','GROUP_LOGO','ORGANIZATION_LOGO')),
    CONSTRAINT resource_metadata_format_chk CHECK (format IN
        ('JPEG','PNG','WEBP','GIF','MP4','QUICKTIME','WEBM')),
    CONSTRAINT resource_metadata_status_chk CHECK (resource_status IN ('REQUESTED','PERMANENT','REMOVED'))
);

CREATE INDEX resource_metadata_owner_idx ON resource_metadata (purpose, owner_entity_id);
CREATE INDEX resource_metadata_cleanup_idx ON resource_metadata (resource_status, created_date);
CREATE INDEX resource_metadata_user_idx ON resource_metadata (user_id);
CREATE UNIQUE INDEX resource_metadata_single_current_uidx ON resource_metadata (purpose, owner_entity_id)
    WHERE resource_status = 'PERMANENT'
      AND purpose IN ('USER_PROFILE_PICTURE', 'LEAGUE_LOGO', 'GROUP_LOGO', 'ORGANIZATION_LOGO');


CREATE TABLE game_media
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_media_seq'),
    game_id            BIGINT      NOT NULL,
    user_id            BIGINT      NOT NULL,
    media_type         TEXT        NOT NULL,
    media_source       TEXT        NOT NULL,
    url                TEXT        NOT NULL CHECK (length(url) <= 2048),
    embed_url          TEXT,
    thumbnail_url      TEXT,
    title              TEXT,
    resource_id        BIGINT,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_game_media_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_media_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_media_resource FOREIGN KEY (resource_id) REFERENCES resource_metadata (id) ON DELETE CASCADE
);

CREATE INDEX game_media_game_id_idx ON game_media (game_id);
CREATE UNIQUE INDEX game_media_url_game_uniq ON game_media (url, game_id);
CREATE INDEX game_media_user_idx ON game_media (user_id);
CREATE INDEX game_media_resource_idx ON game_media (resource_id) WHERE resource_id IS NOT NULL;

-- https://github.com/quartz-scheduler/quartz/blob/main/quartz/src/main/resources/org/quartz/impl/jdbcjobstore/tables_postgres.sql
CREATE TABLE qrtz_job_details
(
    sched_name        TEXT    NOT NULL,
    job_name          TEXT    NOT NULL,
    job_group         TEXT    NOT NULL,
    description       TEXT,
    job_class_name    TEXT    NOT NULL,
    is_durable        BOOLEAN NOT NULL,
    is_nonconcurrent  BOOLEAN NOT NULL,
    is_update_data    BOOLEAN NOT NULL,
    requests_recovery BOOLEAN NOT NULL,
    job_data          BYTEA,

    PRIMARY KEY (sched_name, job_name, job_group)
);

CREATE TABLE qrtz_triggers
(
    sched_name     TEXT    NOT NULL,
    trigger_name   TEXT    NOT NULL,
    trigger_group  TEXT    NOT NULL,
    job_name       TEXT    NOT NULL,
    job_group      TEXT    NOT NULL,
    description    TEXT,
    next_fire_time BIGINT,
    prev_fire_time BIGINT,
    priority       INTEGER,
    trigger_state  TEXT    NOT NULL,
    trigger_type   TEXT    NOT NULL,
    start_time     BIGINT  NOT NULL,
    end_time       BIGINT,
    calendar_name  TEXT,
    misfire_instr  SMALLINT,
    job_data       BYTEA,

    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    CONSTRAINT fk_qrtz_triggers_job_details
        FOREIGN KEY (sched_name, job_name, job_group)
            REFERENCES qrtz_job_details (sched_name, job_name, job_group)
);

CREATE TABLE qrtz_simple_triggers
(
    sched_name      TEXT   NOT NULL,
    trigger_name    TEXT   NOT NULL,
    trigger_group   TEXT   NOT NULL,
    repeat_count    BIGINT NOT NULL,
    repeat_interval BIGINT NOT NULL,
    times_triggered BIGINT NOT NULL,

    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    CONSTRAINT fk_qrtz_simple_triggers
        FOREIGN KEY (sched_name, trigger_name, trigger_group)
            REFERENCES qrtz_triggers (sched_name, trigger_name, trigger_group)
);

CREATE TABLE qrtz_cron_triggers
(
    sched_name      TEXT NOT NULL,
    trigger_name    TEXT NOT NULL,
    trigger_group   TEXT NOT NULL,
    cron_expression TEXT NOT NULL,
    time_zone_id    TEXT,

    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    CONSTRAINT fk_qrtz_cron_triggers
        FOREIGN KEY (sched_name, trigger_name, trigger_group)
            REFERENCES qrtz_triggers (sched_name, trigger_name, trigger_group)
);

CREATE TABLE qrtz_simprop_triggers
(
    sched_name    TEXT NOT NULL,
    trigger_name  TEXT NOT NULL,
    trigger_group TEXT NOT NULL,
    str_prop_1    TEXT,
    str_prop_2    TEXT,
    str_prop_3    TEXT,
    int_prop_1    INTEGER,
    int_prop_2    INTEGER,
    long_prop_1   BIGINT,
    long_prop_2   BIGINT,
    dec_prop_1    NUMERIC(13, 4),
    dec_prop_2    NUMERIC(13, 4),
    bool_prop_1   BOOLEAN,
    bool_prop_2   BOOLEAN,

    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    CONSTRAINT fk_qrtz_simprop_triggers
        FOREIGN KEY (sched_name, trigger_name, trigger_group)
            REFERENCES qrtz_triggers (sched_name, trigger_name, trigger_group)
);

CREATE TABLE qrtz_blob_triggers
(
    sched_name    TEXT NOT NULL,
    trigger_name  TEXT NOT NULL,
    trigger_group TEXT NOT NULL,
    blob_data     BYTEA,

    PRIMARY KEY (sched_name, trigger_name, trigger_group),
    CONSTRAINT fk_qrtz_blob_triggers
        FOREIGN KEY (sched_name, trigger_name, trigger_group)
            REFERENCES qrtz_triggers (sched_name, trigger_name, trigger_group)
);

CREATE TABLE qrtz_calendars
(
    sched_name    TEXT  NOT NULL,
    calendar_name TEXT  NOT NULL,
    calendar      BYTEA NOT NULL,

    PRIMARY KEY (sched_name, calendar_name)
);

CREATE TABLE qrtz_paused_trigger_grps
(
    sched_name    TEXT NOT NULL,
    trigger_group TEXT NOT NULL,

    PRIMARY KEY (sched_name, trigger_group)
);

CREATE TABLE qrtz_fired_triggers
(
    sched_name        TEXT    NOT NULL,
    entry_id          TEXT    NOT NULL,
    trigger_name      TEXT    NOT NULL,
    trigger_group     TEXT    NOT NULL,
    instance_name     TEXT    NOT NULL,
    fired_time        BIGINT  NOT NULL,
    sched_time        BIGINT  NOT NULL,
    priority          INTEGER NOT NULL,
    state             TEXT    NOT NULL,
    job_name          TEXT,
    job_group         TEXT,
    is_nonconcurrent  BOOLEAN,
    requests_recovery BOOLEAN,

    PRIMARY KEY (sched_name, entry_id)
);

CREATE TABLE qrtz_scheduler_state
(
    sched_name        TEXT   NOT NULL,
    instance_name     TEXT   NOT NULL,
    last_checkin_time BIGINT NOT NULL,
    checkin_interval  BIGINT NOT NULL,

    PRIMARY KEY (sched_name, instance_name)
);

CREATE TABLE qrtz_locks
(
    sched_name TEXT NOT NULL,
    lock_name  TEXT NOT NULL,

    PRIMARY KEY (sched_name, lock_name)
);

CREATE INDEX idx_qrtz_j_req_recovery ON qrtz_job_details (sched_name, requests_recovery);
CREATE INDEX idx_qrtz_j_grp ON qrtz_job_details (sched_name, job_group);
CREATE INDEX idx_qrtz_t_j ON qrtz_triggers (sched_name, job_name, job_group);
CREATE INDEX idx_qrtz_t_jg ON qrtz_triggers (sched_name, job_group);
CREATE INDEX idx_qrtz_t_c ON qrtz_triggers (sched_name, calendar_name);
CREATE INDEX idx_qrtz_t_g ON qrtz_triggers (sched_name, trigger_group);
CREATE INDEX idx_qrtz_t_state ON qrtz_triggers (sched_name, trigger_state);
CREATE INDEX idx_qrtz_t_n_state ON qrtz_triggers (sched_name, trigger_name, trigger_group, trigger_state);
CREATE INDEX idx_qrtz_t_n_g_state ON qrtz_triggers (sched_name, trigger_group, trigger_state);
CREATE INDEX idx_qrtz_t_next_fire_time ON qrtz_triggers (sched_name, next_fire_time);
CREATE INDEX idx_qrtz_t_nft_st ON qrtz_triggers (sched_name, trigger_state, next_fire_time);
CREATE INDEX idx_qrtz_t_nft_misfire ON qrtz_triggers (sched_name, misfire_instr, next_fire_time);
CREATE INDEX idx_qrtz_t_nft_st_misfire ON qrtz_triggers (sched_name, misfire_instr, next_fire_time, trigger_state);
CREATE INDEX idx_qrtz_t_nft_st_misfire_grp ON qrtz_triggers (sched_name, misfire_instr, next_fire_time, trigger_group, trigger_state);
CREATE INDEX idx_qrtz_ft_trig_inst_name ON qrtz_fired_triggers (sched_name, instance_name);
CREATE INDEX idx_qrtz_ft_inst_job_req_rcvry ON qrtz_fired_triggers (sched_name, instance_name, requests_recovery);
CREATE INDEX idx_qrtz_ft_j_g ON qrtz_fired_triggers (sched_name, job_name, job_group);
CREATE INDEX idx_qrtz_ft_jg ON qrtz_fired_triggers (sched_name, job_group);
CREATE INDEX idx_qrtz_ft_t_g ON qrtz_fired_triggers (sched_name, trigger_name, trigger_group);
CREATE INDEX idx_qrtz_ft_tg ON qrtz_fired_triggers (sched_name, trigger_group);

CREATE TABLE community (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('community_seq'),
    kind               TEXT NOT NULL,
    name               TEXT NOT NULL,
    description        TEXT,
    archived_at        TIMESTAMPTZ,
    created_by_id      BIGINT NOT NULL REFERENCES playground_user(id),
    request_id         UUID,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    CONSTRAINT community_kind_known CHECK (kind IN ('LEAGUE', 'GROUP', 'ORGANIZATION')),
    CONSTRAINT community_name_not_empty CHECK (name ~ '\S'),
    CONSTRAINT community_name_length CHECK (kind = 'ORGANIZATION' OR char_length(name) <= 60),
    CONSTRAINT community_id_kind_unique UNIQUE (id, kind)
);
CREATE UNIQUE INDEX community_request_uidx ON community(created_by_id, request_id) WHERE request_id IS NOT NULL;
CREATE INDEX community_active_league_idx ON community(id) WHERE kind = 'LEAGUE' AND archived_at IS NULL;

CREATE TABLE membership (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('membership_seq'),
    community_id       BIGINT NOT NULL REFERENCES community(id) ON DELETE CASCADE,
    person_id          BIGINT NOT NULL REFERENCES person(id),
    role               TEXT NOT NULL,
    joined_at          TIMESTAMPTZ NOT NULL,
    ended_at           TIMESTAMPTZ,
    end_reason         TEXT,
    request_id         UUID,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    CONSTRAINT membership_role_known CHECK (role IN ('ADMIN', 'SCOREKEEPER', 'MEMBER')),
    CONSTRAINT membership_end_reason_known CHECK (end_reason IN ('REMOVED', 'CLAIMED')),
    CONSTRAINT membership_reason_only_with_an_end CHECK (end_reason IS NULL OR ended_at IS NOT NULL)
);
CREATE UNIQUE INDEX membership_active_uidx ON membership(community_id, person_id) WHERE ended_at IS NULL;
CREATE UNIQUE INDEX membership_request_uidx ON membership(community_id, request_id) WHERE request_id IS NOT NULL;
CREATE INDEX membership_active_person_idx ON membership(person_id) WHERE ended_at IS NULL;
CREATE INDEX membership_claimed_person_idx ON membership(person_id) WHERE end_reason = 'CLAIMED';
CREATE INDEX membership_list_idx
    ON membership(community_id, (CASE WHEN role = 'ADMIN' THEN 0 ELSE 1 END), joined_at, id) WHERE ended_at IS NULL;

CREATE TABLE organization (
    id   BIGINT PRIMARY KEY,
    kind TEXT NOT NULL DEFAULT 'ORGANIZATION',
    CONSTRAINT organization_kind CHECK (kind = 'ORGANIZATION'),
    CONSTRAINT organization_is_a_community FOREIGN KEY (id, kind) REFERENCES community(id, kind) ON DELETE CASCADE
);

CREATE TABLE league (
    id                 BIGINT PRIMARY KEY,
    kind               TEXT NOT NULL DEFAULT 'LEAGUE',
    organization_id    BIGINT REFERENCES organization(id) ON DELETE RESTRICT,
    sport_type         TEXT NOT NULL,
    sport_subtype      TEXT,
    visibility         TEXT NOT NULL DEFAULT 'PUBLIC',
    stat_entry_mode    TEXT NOT NULL DEFAULT 'SELF_REPORT',
    timezone           TEXT NOT NULL,
    game_defaults      JSONB,
    CONSTRAINT league_kind CHECK (kind = 'LEAGUE'),
    CONSTRAINT league_is_a_community FOREIGN KEY (id, kind) REFERENCES community(id, kind) ON DELETE CASCADE
);
CREATE INDEX league_organization_idx ON league(organization_id, id);
CREATE INDEX league_sport_idx ON league(sport_type);

CREATE TABLE season (
    id                       BIGINT PRIMARY KEY DEFAULT nextval('season_seq'),
    league_id                BIGINT NOT NULL REFERENCES league(id) ON DELETE CASCADE,
    name                     TEXT NOT NULL,
    status                   TEXT NOT NULL DEFAULT 'ACTIVE',
    start_date               DATE,
    end_date                 DATE,
    created_date             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by               BIGINT,
    last_modified_by         BIGINT,
    request_id               UUID,
    CONSTRAINT season_name_not_empty CHECK (name ~ '\S'),
    CONSTRAINT season_name_length CHECK (char_length(name) <= 60),
    CONSTRAINT season_dates_order CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);
CREATE UNIQUE INDEX season_request_uidx ON season(created_by, request_id) WHERE request_id IS NOT NULL;
CREATE INDEX season_league_newest_idx ON season(league_id, created_date DESC, id DESC);
CREATE INDEX season_end_date_idx ON season(end_date) WHERE status = 'ACTIVE';

CREATE TABLE division (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('division_seq'),
    season_id          BIGINT NOT NULL REFERENCES season(id) ON DELETE CASCADE,
    name               TEXT NOT NULL,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    request_id         UUID,
    CONSTRAINT division_name_not_empty CHECK (name ~ '\S'),
    CONSTRAINT division_name_length CHECK (char_length(name) <= 60),
    CONSTRAINT division_id_and_season UNIQUE (id, season_id)
);
CREATE UNIQUE INDEX division_name_uidx ON division(season_id, lower(name));
CREATE UNIQUE INDEX division_request_uidx ON division(season_id, request_id) WHERE request_id IS NOT NULL;

CREATE TABLE league_team (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('league_team_seq'),
    season_id          BIGINT NOT NULL REFERENCES season(id) ON DELETE CASCADE,
    division_id        BIGINT,
    name               TEXT NOT NULL,
    color              TEXT,
    archived_at        TIMESTAMPTZ,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    request_id         UUID,
    CONSTRAINT league_team_name_length CHECK (char_length(name) <= 60),
    CONSTRAINT league_team_division_of_its_season FOREIGN KEY (division_id, season_id) REFERENCES division(id, season_id)
);
CREATE INDEX league_team_season_idx ON league_team(season_id);
CREATE INDEX league_team_division_idx ON league_team(division_id) WHERE division_id IS NOT NULL;
CREATE UNIQUE INDEX league_team_request_uidx ON league_team(season_id, request_id) WHERE request_id IS NOT NULL;

CREATE TABLE league_team_player (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('league_team_player_seq'),
    team_id            BIGINT NOT NULL REFERENCES league_team(id) ON DELETE CASCADE,
    person_id          BIGINT NOT NULL REFERENCES person(id),
    captain            BOOLEAN NOT NULL DEFAULT FALSE,
    number             TEXT,
    joined_at          TIMESTAMPTZ NOT NULL,
    ended_at           TIMESTAMPTZ,
    end_reason         TEXT,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    CONSTRAINT league_team_player_number_digits CHECK (number ~ '^[0-9]{1,3}$'),
    CONSTRAINT league_team_player_end_reason_known CHECK (end_reason IN ('REMOVED', 'CLAIMED')),
    CONSTRAINT league_team_player_reason_only_with_an_end CHECK (end_reason IS NULL OR ended_at IS NOT NULL)
);
CREATE UNIQUE INDEX league_team_player_active_uidx
    ON league_team_player(team_id, person_id) WHERE ended_at IS NULL;
CREATE UNIQUE INDEX league_team_player_captain_uidx
    ON league_team_player(team_id) WHERE ended_at IS NULL AND captain;
CREATE INDEX league_team_player_active_person_idx ON league_team_player(person_id) WHERE ended_at IS NULL;
CREATE INDEX league_team_player_claimed_person_idx ON league_team_player(person_id) WHERE end_reason = 'CLAIMED';
CREATE INDEX league_team_player_team_person_idx ON league_team_player(team_id, person_id, id);

CREATE TABLE casual_group (
    id                 BIGINT PRIMARY KEY,
    kind               TEXT NOT NULL DEFAULT 'GROUP',
    sport_type         TEXT,
    sport_subtype      TEXT,
    timezone           TEXT NOT NULL,
    CONSTRAINT casual_group_kind CHECK (kind = 'GROUP'),
    CONSTRAINT casual_group_is_a_community FOREIGN KEY (id, kind) REFERENCES community(id, kind) ON DELETE CASCADE
);

CREATE TABLE game_series (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_series_seq'),
    group_id           BIGINT NOT NULL REFERENCES casual_group(id) ON DELETE CASCADE,
    name               TEXT,
    every_weeks        INT NOT NULL CHECK (every_weeks IN (1, 2)),
    days               TEXT[] NOT NULL,
    first_day          DATE NOT NULL,
    last_day           DATE,
    start_time         TIME NOT NULL,
    duration_minutes   INT NOT NULL CHECK (duration_minutes > 0),
    places             INT CHECK (places > 0),
    time_zone          TEXT,
    venue_id           BIGINT REFERENCES venue (id) ON DELETE RESTRICT,
    place_name         TEXT,
    place_street       TEXT,
    place_city         TEXT,
    place_state        TEXT,
    place_postal_code  TEXT,
    place_country      TEXT,
    place_geo          geography(Point, 4326),
    court              TEXT,
    sport_type         TEXT NOT NULL,
    game_defaults      JSONB NOT NULL,
    skip_dates         DATE[] NOT NULL DEFAULT ARRAY[]::DATE[],
    request_id         UUID NOT NULL,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,

    CONSTRAINT game_series_days CHECK (cardinality(days) > 0 AND days <@ ARRAY[
        'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']),
    CONSTRAINT game_series_request_key UNIQUE (group_id, request_id),
    CONSTRAINT game_series_place_address_whole CHECK ((place_city IS NULL) = (place_country IS NULL)),
    CONSTRAINT game_series_place_details_need_city CHECK (place_city IS NOT NULL
        OR num_nonnulls(place_street, place_state, place_postal_code, place_geo) = 0),
    CONSTRAINT game_series_place_name_length CHECK (char_length(place_name) BETWEEN 1 AND 200),
    CONSTRAINT game_series_place_or_venue CHECK (venue_id IS NULL OR num_nonnulls(
        place_name, place_street, place_city, place_state, place_postal_code, place_country, place_geo) = 0),
    CONSTRAINT game_series_court_needs_place CHECK (court IS NULL
        OR place_name IS NOT NULL OR place_city IS NOT NULL OR venue_id IS NOT NULL),
    CONSTRAINT game_series_court_length CHECK (char_length(court) BETWEEN 1 AND 50),
    CONSTRAINT game_series_id_group_key UNIQUE (id, group_id)
);
CREATE INDEX game_series_venue_idx ON game_series(venue_id) WHERE venue_id IS NOT NULL;

CREATE TABLE series_regular (
    series_id          BIGINT NOT NULL REFERENCES game_series(id) ON DELETE CASCADE,
    person_id          BIGINT NOT NULL REFERENCES person(id),
    since              TIMESTAMPTZ NOT NULL,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (series_id, person_id)
);
CREATE INDEX series_regular_person_idx ON series_regular(person_id);

CREATE TABLE invitation (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('invitation_seq'),
    community_id       BIGINT NOT NULL REFERENCES community(id) ON DELETE CASCADE,
    invitee_user_id    BIGINT NOT NULL REFERENCES playground_user(id),
    invited_by_id      BIGINT NOT NULL REFERENCES playground_user(id),
    status             TEXT NOT NULL DEFAULT 'SENT',
    sent_at            TIMESTAMPTZ NOT NULL,
    answered_at        TIMESTAMPTZ,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    CONSTRAINT invitation_status_known CHECK (status IN ('SENT', 'ACCEPTED', 'DECLINED', 'REVOKED')),
    CONSTRAINT invitation_answered CHECK ((answered_at IS NOT NULL) = (status IN ('ACCEPTED', 'DECLINED')))
);
CREATE UNIQUE INDEX invitation_open_uidx ON invitation(community_id, invitee_user_id) WHERE status = 'SENT';
CREATE INDEX invitation_community_invitee_idx ON invitation(community_id, invitee_user_id);
CREATE INDEX invitation_open_invitee_newest_idx
    ON invitation(invitee_user_id, created_date DESC, id DESC) WHERE status = 'SENT';

CREATE TABLE invite_link (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('invite_link_seq'),
    community_id       BIGINT NOT NULL REFERENCES community(id) ON DELETE CASCADE,
    team_id            BIGINT REFERENCES league_team(id) ON DELETE CASCADE,
    created_by_id      BIGINT NOT NULL REFERENCES playground_user(id),
    token              VARCHAR(64) NOT NULL UNIQUE,
    expires_at         TIMESTAMPTZ NOT NULL,
    revoked_at         TIMESTAMPTZ,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT
);
CREATE UNIQUE INDEX invite_link_not_revoked_uidx ON invite_link(community_id)
    WHERE revoked_at IS NULL AND team_id IS NULL;
CREATE UNIQUE INDEX invite_link_team_not_revoked_uidx ON invite_link(team_id) WHERE revoked_at IS NULL;

CREATE TABLE game_result (
    id                     BIGINT PRIMARY KEY REFERENCES game(id) ON DELETE CASCADE,
    reported_by_id         BIGINT REFERENCES playground_user(id),
    reported_side_id       BIGINT,
    reported_at            TIMESTAMPTZ,
    objected_at            TIMESTAMPTZ,
    confirmed_by_id        BIGINT REFERENCES playground_user(id),
    confirmed_at           TIMESTAMPTZ,
    stated                 TEXT CHECK (stated IN ('WON_NOT_COUNTED', 'FORFEIT')),
    stated_winner_side_id  BIGINT,
    created_date           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    last_modified_by       BIGINT,
    CONSTRAINT game_result_report_is_whole CHECK (num_nulls(reported_by_id, reported_side_id, reported_at) IN (0, 3)),
    CONSTRAINT game_result_confirmer_has_a_moment CHECK (confirmed_by_id IS NULL OR confirmed_at IS NOT NULL),
    CONSTRAINT game_result_winner_is_stated CHECK (stated_winner_side_id IS NULL OR stated IS NOT NULL),
    CONSTRAINT game_result_not_counted_has_a_winner
        CHECK (stated IS DISTINCT FROM 'WON_NOT_COUNTED' OR stated_winner_side_id IS NOT NULL),
    CONSTRAINT game_result_forfeit_is_confirmed CHECK (stated IS DISTINCT FROM 'FORFEIT' OR confirmed_at IS NOT NULL),
    CONSTRAINT game_result_says_something
        CHECK (num_nonnulls(reported_at, objected_at, confirmed_at, stated) > 0),
    CONSTRAINT fk_game_result_reported_side FOREIGN KEY (reported_side_id, id)
        REFERENCES game_side (id, game_id) ON DELETE CASCADE,
    CONSTRAINT fk_game_result_stated_winner FOREIGN KEY (stated_winner_side_id, id)
        REFERENCES game_side (id, game_id) ON DELETE CASCADE
);
CREATE INDEX game_result_reported_by_idx    ON game_result (reported_by_id) WHERE reported_by_id IS NOT NULL;
CREATE INDEX game_result_confirmed_by_idx   ON game_result (confirmed_by_id) WHERE confirmed_by_id IS NOT NULL;
CREATE INDEX game_result_reported_side_idx  ON game_result (reported_side_id) WHERE reported_side_id IS NOT NULL;
CREATE INDEX game_result_stated_winner_idx  ON game_result (stated_winner_side_id)
    WHERE stated_winner_side_id IS NOT NULL;
CREATE INDEX game_result_unanswered_idx     ON game_result (reported_at, id)
    WHERE reported_at IS NOT NULL AND objected_at IS NULL AND confirmed_at IS NULL;

CREATE TABLE game_change (
    id           BIGINT PRIMARY KEY DEFAULT nextval('game_change_seq'),
    game_id      BIGINT NOT NULL REFERENCES game(id) ON DELETE CASCADE,
    action       TEXT NOT NULL,
    by_user_id   BIGINT REFERENCES playground_user(id),
    side_id      BIGINT,
    score_before INTEGER[],
    score_after  INTEGER[],
    note         TEXT,
    changed_at   TIMESTAMPTZ NOT NULL,
    CONSTRAINT game_change_action_known CHECK (action IN (
        'RESULT_SENT', 'RESULT_OBJECTED', 'RESULT_TAKEN_BACK', 'RESULT_CONFIRMED', 'RESULT_REOPENED', 'SCORE_SET',
        'WINNER_STATED', 'GAME_FORFEITED', 'KIND_CHANGED')),
    CONSTRAINT game_change_note_length CHECK (char_length(note) BETWEEN 1 AND 1000),
    CONSTRAINT game_change_note_has_a_place CHECK (note IS NULL OR action IN ('RESULT_OBJECTED', 'RESULT_REOPENED')),
    CONSTRAINT game_change_reopening_has_a_reason CHECK (action <> 'RESULT_REOPENED' OR note IS NOT NULL),
    CONSTRAINT fk_game_change_side FOREIGN KEY (side_id, game_id)
        REFERENCES game_side (id, game_id) ON DELETE SET NULL (side_id)
);
CREATE INDEX game_change_game_idx ON game_change (game_id, changed_at DESC, id DESC);
CREATE INDEX game_change_side_idx ON game_change (side_id) WHERE side_id IS NOT NULL;
CREATE INDEX game_change_by_user_idx ON game_change (by_user_id) WHERE by_user_id IS NOT NULL;

CREATE TABLE game_reminder_sent (
    game_id BIGINT      NOT NULL REFERENCES game(id) ON DELETE CASCADE,
    kind    TEXT        NOT NULL CHECK (kind IN ('QUESTION', 'DAY_BEFORE')),
    sent_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (game_id, kind)
);

ALTER TABLE game ADD COLUMN group_id               BIGINT REFERENCES casual_group(id) ON DELETE RESTRICT;
ALTER TABLE game ADD COLUMN season_id              BIGINT REFERENCES season(id)       ON DELETE RESTRICT;
ALTER TABLE game ADD COLUMN kind                   TEXT CHECK (kind IN ('REGULAR', 'PLAYOFF', 'FRIENDLY'));
ALTER TABLE game ADD COLUMN source_series_id       BIGINT;
ALTER TABLE game ADD COLUMN source_occurrence_date DATE;
ALTER TABLE game ADD COLUMN create_request_id      UUID;
ALTER TABLE game ADD CONSTRAINT game_source_series_atomic
    CHECK ((source_series_id IS NULL AND source_occurrence_date IS NULL)
        OR (source_series_id IS NOT NULL AND source_occurrence_date IS NOT NULL));
ALTER TABLE game ADD CONSTRAINT game_series_of_group FOREIGN KEY (source_series_id, group_id)
    REFERENCES game_series (id, group_id) ON DELETE RESTRICT;
ALTER TABLE game ADD CONSTRAINT game_series_in_group CHECK (source_series_id IS NULL OR group_id IS NOT NULL);
ALTER TABLE game ADD CONSTRAINT game_season_or_group CHECK (season_id IS NULL OR group_id IS NULL);
ALTER TABLE game ADD CONSTRAINT game_kind_in_season CHECK ((season_id IS NULL) = (kind IS NULL));
ALTER TABLE game ADD CONSTRAINT game_stat_entry_mode_outside_seasons
    CHECK ((season_id IS NULL) = (stat_entry_mode IS NOT NULL));
ALTER TABLE game ADD CONSTRAINT game_season_visibility
    CHECK (season_id IS NULL OR visibility IN ('PUBLIC', 'PRIVATE'));
ALTER TABLE game ADD CONSTRAINT game_group_visibility
    CHECK (group_id IS NULL OR visibility IN ('PUBLIC', 'LINK', 'PRIVATE'));
ALTER TABLE game ADD CONSTRAINT game_logged_shape CHECK (origin = 'PLANNED' OR (
    source_series_id IS NULL AND (season_id IS NOT NULL OR visibility IN ('LINK', 'PRIVATE'))));
ALTER TABLE game ADD CONSTRAINT game_recorded_standalone CHECK (result_recorded_at IS NULL OR (
    source_series_id IS NULL AND (season_id IS NULL OR origin = 'LOGGED')));
ALTER TABLE game ADD CONSTRAINT game_season_without_places CHECK (season_id IS NULL OR places IS NULL);
CREATE INDEX game_season_start_idx ON game(season_id, start_date) WHERE season_id IS NOT NULL;
CREATE INDEX game_group_start_idx ON game(group_id, start_date) WHERE group_id IS NOT NULL;
CREATE UNIQUE INDEX game_series_occurrence_uidx
    ON game(source_series_id, source_occurrence_date)
    WHERE source_series_id IS NOT NULL;
CREATE UNIQUE INDEX game_create_request_uidx ON game (created_by, create_request_id)
    WHERE create_request_id IS NOT NULL;

ALTER TABLE game_side ADD COLUMN league_team_id BIGINT REFERENCES league_team(id);
ALTER TABLE game_side ADD CONSTRAINT game_side_named_by_its_league_team CHECK (league_team_id IS NULL OR name IS NULL);
CREATE INDEX game_side_league_team_idx ON game_side(league_team_id) WHERE league_team_id IS NOT NULL;

CREATE TABLE user_ical_token (
    user_id    BIGINT PRIMARY KEY REFERENCES playground_user(id) ON DELETE CASCADE,
    token      VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE sign_in_removal (
    keycloak_sub TEXT PRIMARY KEY,
    removed_at   TIMESTAMPTZ
);

ALTER TABLE chat_room ADD COLUMN community_id BIGINT REFERENCES community(id) ON DELETE CASCADE;
ALTER TABLE chat_room ADD CONSTRAINT chat_room_owner_by_type
    CHECK ((room_type = 'COMMUNITY') = (community_id IS NOT NULL));
ALTER TABLE chat_room ADD CONSTRAINT chat_room_read_only_by_type
    CHECK (read_only_at IS NULL OR room_type = 'COMMUNITY');
CREATE UNIQUE INDEX chat_room_community_uidx ON chat_room(community_id) WHERE community_id IS NOT NULL;

CREATE TABLE stats_save_request
(
    id         UUID PRIMARY KEY,
    game_id    BIGINT      NOT NULL REFERENCES game (id) ON DELETE CASCADE,
    saver_id   BIGINT      NOT NULL REFERENCES playground_user (id) ON DELETE CASCADE,
    category   TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_stats_save_request_created ON stats_save_request (created_at);
CREATE INDEX idx_stats_save_request_game ON stats_save_request (game_id);
CREATE INDEX idx_stats_save_request_saver ON stats_save_request (saver_id);

CREATE TABLE report_case
(
    id              BIGINT PRIMARY KEY DEFAULT nextval('report_case_seq'),
    kind            TEXT NOT NULL CHECK (kind IN ('PERSON', 'GAME', 'CHAT_MESSAGE', 'GAME_MEDIA')),
    user_id         BIGINT REFERENCES playground_user (id),
    game_id         BIGINT REFERENCES game (id) ON DELETE SET NULL,
    chat_message_id BIGINT REFERENCES chat_message (id) ON DELETE SET NULL,
    game_media_id   BIGINT REFERENCES game_media (id) ON DELETE SET NULL,
    responsible_id  BIGINT REFERENCES playground_user (id),
    CONSTRAINT report_case_target_fits_kind CHECK (
        (user_id IS NULL OR kind = 'PERSON')
        AND (game_id IS NULL OR kind = 'GAME')
        AND (chat_message_id IS NULL OR kind = 'CHAT_MESSAGE')
        AND (game_media_id IS NULL OR kind = 'GAME_MEDIA'))
);

CREATE UNIQUE INDEX report_case_user_uq ON report_case (user_id);
CREATE UNIQUE INDEX report_case_game_uq ON report_case (game_id);
CREATE UNIQUE INDEX report_case_message_uq ON report_case (chat_message_id);
CREATE UNIQUE INDEX report_case_media_uq ON report_case (game_media_id);

CREATE TABLE report_action
(
    id             BIGINT PRIMARY KEY DEFAULT nextval('report_action_seq'),
    case_id        BIGINT      NOT NULL REFERENCES report_case (id),
    decision       TEXT        NOT NULL
        CHECK (decision IN ('DISMISS', 'REMOVE', 'SHOW_AGAIN', 'SUSPEND', 'LIFT_SUSPENSION')),
    decided_by_id  BIGINT      NOT NULL REFERENCES playground_user (id),
    to_authorities BOOLEAN     NOT NULL DEFAULT FALSE,
    created_date   TIMESTAMPTZ NOT NULL,
    CONSTRAINT report_action_authorities_ck CHECK (NOT to_authorities OR decision IN ('REMOVE', 'SUSPEND'))
);

CREATE INDEX report_action_newest_idx ON report_action (created_date DESC, id DESC);
CREATE INDEX report_action_case_idx ON report_action (case_id, created_date, id);

CREATE TABLE report
(
    id           BIGINT PRIMARY KEY DEFAULT nextval('report_seq'),
    case_id      BIGINT      NOT NULL REFERENCES report_case (id),
    number       INTEGER     NOT NULL,
    reporter_id  BIGINT      NOT NULL REFERENCES playground_user (id),
    request_id   UUID        NOT NULL,
    reason       TEXT        NOT NULL CHECK (reason IN ('DANGER', 'INTIMATE_IMAGE', 'OTHER')),
    note         TEXT CHECK (char_length(note) BETWEEN 1 AND 1000),
    file_key     TEXT,
    file_type    TEXT,
    action_id    BIGINT REFERENCES report_action (id),
    created_date TIMESTAMPTZ NOT NULL,
    CONSTRAINT report_number_uq UNIQUE (case_id, number),
    CONSTRAINT report_request_uq UNIQUE (reporter_id, request_id),
    CONSTRAINT report_file_whole CHECK ((file_key IS NULL) = (file_type IS NULL))
);

CREATE INDEX report_waiting_idx ON report (case_id) WHERE action_id IS NULL;
CREATE INDEX report_action_ref_idx ON report (action_id);
CREATE INDEX report_file_idx ON report (file_key) WHERE file_key IS NOT NULL;

CREATE TABLE report_line
(
    report_id  BIGINT  NOT NULL REFERENCES report (id) ON DELETE CASCADE,
    position   INTEGER NOT NULL,
    part       TEXT    NOT NULL,
    text       TEXT,
    author_id  BIGINT REFERENCES playground_user (id),
    written_at TIMESTAMPTZ,
    PRIMARY KEY (report_id, position)
);

CREATE TABLE game_revision
(
    game_id  BIGINT PRIMARY KEY,
    revision BIGINT NOT NULL,
    CONSTRAINT game_revision_positive CHECK (revision >= 1),
    CONSTRAINT fk_game_revision_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);
