CREATE
EXTENSION IF NOT EXISTS pg_trgm;

CREATE SEQUENCE playground_user_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE guest_participant_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE game_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE basketball_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE chat_room_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE chat_message_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE chat_room_member_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE follow_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE user_block_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE follow_request_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE team_instance_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE individual_participant_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE game_media_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE location_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE notification_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE pickleball_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE pickleball_game_score_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE tennis_set_score_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE tennis_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE football_offensive_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE football_defensive_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE football_special_teams_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE baseball_batting_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE baseball_pitching_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE baseball_fielding_stats_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE user_preferences_seq START WITH 1 INCREMENT BY 50 CACHE 50;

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
    birth_date                    DATE,
    height_cm                     REAL,
    weight_kg                     REAL,
    athletic_profile_visibility   TEXT NOT NULL DEFAULT 'PRIVATE',
    created_date                  TIMESTAMPTZ,
    last_modified_date            TIMESTAMPTZ,
    CONSTRAINT playground_user_username_uq UNIQUE (username),
    CONSTRAINT playground_user_keycloak_sub_uq UNIQUE (keycloak_sub),
    CONSTRAINT playground_user_athletic_visibility_ck CHECK (athletic_profile_visibility IN ('PUBLIC','FOLLOWERS_ONLY','PRIVATE'))
);

CREATE INDEX playground_user_search_idx ON playground_user
    USING gin ((COALESCE(first_name, '') || ' ' || COALESCE(last_name, '') || ' ' || COALESCE(display_name, '') || ' ' || COALESCE(email, '')) gin_trgm_ops);

CREATE TABLE guest_participant (
    id                 BIGINT      PRIMARY KEY DEFAULT nextval('guest_participant_seq'),
    display_name       TEXT        NOT NULL,
    added_by_user_id   BIGINT      NOT NULL,
    source             TEXT        NOT NULL DEFAULT 'ORGANIZER',
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_guest_participant_added_by FOREIGN KEY (added_by_user_id)
        REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT guest_participant_source_chk CHECK (source IN ('ORGANIZER', 'RSVP')),
    CONSTRAINT guest_participant_display_name_len CHECK (char_length(display_name) BETWEEN 1 AND 50)
);
CREATE INDEX guest_participant_owner_name_idx ON guest_participant (added_by_user_id, source, lower(display_name), id);


CREATE TABLE location
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('location_seq'),
    name               TEXT,
    street             TEXT NOT NULL DEFAULT '',
    city               TEXT NOT NULL DEFAULT '',
    state              TEXT,
    postal_code        TEXT NOT NULL DEFAULT '',
    country            TEXT NOT NULL DEFAULT '',
    geo                geography(Point, 4326),
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ
);

CREATE UNIQUE INDEX location_address_uq ON location (street, city, COALESCE(state, ''), postal_code, country);

CREATE INDEX location_geo_idx ON location USING GIST (geo);


CREATE TABLE game
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_seq'),
    sport_type         TEXT        NOT NULL,
    game_status        TEXT        NOT NULL,
    description        TEXT,
    start_date         TIMESTAMPTZ NOT NULL,
    end_date           TIMESTAMPTZ,
    location_id        BIGINT,
    visibility         TEXT        NOT NULL DEFAULT 'PUBLIC',
    stat_entry_mode    TEXT        NOT NULL DEFAULT 'OPEN',
    origin                TEXT        NOT NULL DEFAULT 'PLANNED',
    start_day             DATE,
    result_recorded_at    TIMESTAMPTZ,
    result_recorded_by_id BIGINT,
    record_request_id     UUID,
    score_recorded        BOOLEAN     NOT NULL DEFAULT TRUE,
    share_token           TEXT,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_game_location FOREIGN KEY (location_id) REFERENCES location (id),
    CONSTRAINT game_origin_chk CHECK (origin IN ('PLANNED', 'LOGGED')),
    CONSTRAINT game_recording_atomic CHECK (
        (result_recorded_at IS NULL AND record_request_id IS NULL AND result_recorded_by_id IS NULL)
     OR (result_recorded_at IS NOT NULL AND record_request_id IS NOT NULL)),
    CONSTRAINT game_logged_is_recorded CHECK (origin = 'PLANNED' OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_start_day_recorded CHECK (start_day IS NULL OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_recorded_is_complete CHECK (result_recorded_at IS NULL OR game_status = 'COMPLETE'),
    CONSTRAINT game_recorded_self_report CHECK (result_recorded_at IS NULL OR stat_entry_mode = 'SELF_REPORT'),
    CONSTRAINT game_unscored_is_recorded CHECK (score_recorded OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_start_day_matches_date CHECK (start_day IS NULL OR start_date BETWEEN
          (start_day::timestamp AT TIME ZONE 'UTC') - interval '14 hours'
      AND (start_day::timestamp AT TIME ZONE 'UTC') + interval '12 hours'),
    CONSTRAINT game_share_token_iff_logged CHECK ((origin = 'LOGGED') = (share_token IS NOT NULL)),
    CONSTRAINT game_share_token_format CHECK (share_token IS NULL OR share_token ~ '^[A-Za-z0-9_-]{22}$'),
    CONSTRAINT fk_game_result_recorded_by FOREIGN KEY (result_recorded_by_id)
        REFERENCES playground_user (id) ON DELETE SET NULL
);

CREATE INDEX game_status_start_date_idx ON game (game_status, start_date);
CREATE INDEX game_sport_start_date_idx ON game (sport_type, start_date);
CREATE INDEX game_location_idx ON game (location_id) WHERE location_id IS NOT NULL;
CREATE UNIQUE INDEX game_record_request_uidx ON game (result_recorded_by_id, record_request_id)
    INCLUDE (result_recorded_at, origin)
    WHERE result_recorded_by_id IS NOT NULL;
CREATE UNIQUE INDEX game_share_token_uidx ON game (share_token) WHERE share_token IS NOT NULL;


CREATE SEQUENCE game_member_seq START WITH 1 INCREMENT BY 50 CACHE 50;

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


CREATE SEQUENCE game_invitation_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE game_invitation (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_invitation_seq'),
    game_id            BIGINT NOT NULL,
    inviter_id         BIGINT NOT NULL,
    invitee_id         BIGINT NOT NULL,
    status             TEXT NOT NULL,
    accepted_date      TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT game_invitation_game_invitee_uq UNIQUE (game_id, invitee_id),
    CONSTRAINT fk_game_invitation_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_invitation_inviter FOREIGN KEY (inviter_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_invitation_invitee FOREIGN KEY (invitee_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX game_invitation_invitee_status_idx ON game_invitation (invitee_id, status);
CREATE INDEX game_invitation_game_status_idx ON game_invitation (game_id, status);


CREATE TABLE basketball_stats
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('basketball_stats_seq'),
    game_id                   BIGINT NOT NULL,
    user_id                   BIGINT NOT NULL,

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

    CONSTRAINT basketball_stats_user_game_uq UNIQUE (user_id, game_id),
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
    ),
    CONSTRAINT fk_basketball_stats_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_basketball_stats_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX basketball_stats_game_id_idx ON basketball_stats (game_id);


CREATE TABLE chat_room
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('chat_room_seq'),
    name               TEXT,
    room_type          TEXT    NOT NULL   DEFAULT 'GROUP',
    read_only_at       TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT chk_group_chat_has_name CHECK (room_type = 'DIRECT_MESSAGE' OR name IS NOT NULL)
);
CREATE INDEX chat_room_type_idx ON chat_room (room_type) WHERE room_type = 'DIRECT_MESSAGE';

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


CREATE TABLE chat_room_member
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('chat_room_member_seq'),
    chat_room_id       BIGINT NOT NULL,
    user_id            BIGINT NOT NULL,
    role               TEXT   NOT NULL,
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

CREATE TABLE team_instance
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('team_instance_seq'),
    game_id            BIGINT NOT NULL,
    name               TEXT,
    description        TEXT,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_team_instance_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE INDEX team_instance_game_name_id_idx ON team_instance (game_id, name, id);


CREATE TABLE team_instance_members (
    team_instance_id BIGINT      NOT NULL,
    user_id          BIGINT      NOT NULL,
    added_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT team_instance_members_pkey PRIMARY KEY (team_instance_id, user_id),
    CONSTRAINT fk_team_instance_members_team_instance
        FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE,
    CONSTRAINT fk_team_instance_members_user
        FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);
CREATE INDEX team_instance_members_user_id_idx ON team_instance_members (user_id);

CREATE TABLE team_instance_guests (
    team_instance_id     BIGINT      NOT NULL,
    guest_participant_id BIGINT      NOT NULL,
    added_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT team_instance_guests_pkey PRIMARY KEY (team_instance_id, guest_participant_id),
    CONSTRAINT fk_team_instance_guests_team_instance
        FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE,
    CONSTRAINT fk_team_instance_guests_guest_participant
        FOREIGN KEY (guest_participant_id) REFERENCES guest_participant (id) ON DELETE CASCADE
);
CREATE INDEX team_instance_guests_guest_id_idx ON team_instance_guests (guest_participant_id);

CREATE TABLE individual_participant
(
    id                   BIGINT PRIMARY KEY DEFAULT nextval('individual_participant_seq'),
    game_id              BIGINT NOT NULL,
    user_id              BIGINT,
    guest_participant_id BIGINT,
    vacated_at           TIMESTAMPTZ,
    created_by           BIGINT,
    last_modified_by     BIGINT,
    created_date         TIMESTAMPTZ,
    last_modified_date   TIMESTAMPTZ,

    CONSTRAINT individual_participant_identity CHECK (
        (user_id IS NOT NULL AND guest_participant_id IS NULL     AND vacated_at IS NULL)
     OR (user_id IS NULL     AND guest_participant_id IS NOT NULL AND vacated_at IS NULL)
     OR (user_id IS NULL     AND guest_participant_id IS NULL     AND vacated_at IS NOT NULL)
    ),
    CONSTRAINT fk_individual_participant_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_individual_participant_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_individual_participant_guest_participant FOREIGN KEY (guest_participant_id) REFERENCES guest_participant (id) ON DELETE CASCADE
);

CREATE INDEX individual_participant_game_id_idx ON individual_participant (game_id);
CREATE UNIQUE INDEX individual_participant_game_user_uq
    ON individual_participant (game_id, user_id)
    WHERE user_id IS NOT NULL;
CREATE UNIQUE INDEX individual_participant_game_guest_uq
    ON individual_participant (game_id, guest_participant_id)
    WHERE guest_participant_id IS NOT NULL;
CREATE INDEX individual_participant_user_id_idx
    ON individual_participant (user_id) WHERE user_id IS NOT NULL;
CREATE INDEX individual_participant_guest_id_idx
    ON individual_participant (guest_participant_id) WHERE guest_participant_id IS NOT NULL;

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
    template           TEXT    NOT NULL,
    token_map          JSONB,
    is_read            BOOLEAN NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX notification_user_id_idx ON notification (user_id);
CREATE INDEX notification_template_idx ON notification (template);


CREATE TABLE pickleball_stats
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('pickleball_stats_seq'),
    game_id            BIGINT NOT NULL,
    user_id            BIGINT NOT NULL,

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

    CONSTRAINT uq_pickleball_user_game UNIQUE (user_id, game_id),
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
    ),
    CONSTRAINT fk_pickleball_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_pickleball_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX pickleball_game_id_idx ON pickleball_stats (game_id);


CREATE TABLE tennis_stats
(
    id                          BIGINT PRIMARY KEY DEFAULT nextval('tennis_stats_seq'),
    game_id                     BIGINT NOT NULL,
    user_id                     BIGINT NOT NULL,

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

    CONSTRAINT uq_tennis_user_game UNIQUE (user_id, game_id),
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
    ),
    CONSTRAINT fk_tennis_stats_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_tennis_stats_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX tennis_stats_game_id_idx ON tennis_stats (game_id);


CREATE TABLE football_offensive_stats
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('football_offensive_stats_seq'),
    game_id                   BIGINT NOT NULL,
    user_id                   BIGINT NOT NULL,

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

    CONSTRAINT uq_football_offensive_user_game UNIQUE (user_id, game_id),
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
    ),
    CONSTRAINT fk_football_offensive_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_football_offensive_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX football_offensive_game_id_idx ON football_offensive_stats (game_id);


CREATE TABLE football_defensive_stats
(
    id                                BIGINT PRIMARY KEY DEFAULT nextval('football_defensive_stats_seq'),
    game_id                           BIGINT NOT NULL,
    user_id                           BIGINT NOT NULL,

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

    CONSTRAINT uq_football_defensive_user_game UNIQUE (user_id, game_id),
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
    ),
    CONSTRAINT fk_football_defensive_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_football_defensive_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX football_defensive_game_id_idx ON football_defensive_stats (game_id);


CREATE TABLE football_special_teams_stats
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('football_special_teams_stats_seq'),
    game_id                   BIGINT NOT NULL,
    user_id                   BIGINT NOT NULL,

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

    CONSTRAINT uq_football_special_teams_user_game UNIQUE (user_id, game_id),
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
    ),
    CONSTRAINT fk_football_special_teams_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_football_special_teams_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX football_special_teams_game_id_idx ON football_special_teams_stats (game_id);


CREATE TABLE baseball_batting_stats
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('baseball_batting_stats_seq'),
    game_id            BIGINT  NOT NULL,
    user_id            BIGINT  NOT NULL,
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
    CONSTRAINT baseball_batting_stats_user_game_uq UNIQUE (user_id, game_id),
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
    ),
    CONSTRAINT fk_baseball_batting_stats_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_baseball_batting_stats_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX baseball_batting_stats_game_id_idx ON baseball_batting_stats (game_id);


CREATE TABLE baseball_pitching_stats
(
    id                     BIGINT PRIMARY KEY DEFAULT nextval('baseball_pitching_stats_seq'),
    game_id                BIGINT  NOT NULL,
    user_id                BIGINT  NOT NULL,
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

    CONSTRAINT baseball_pitching_stats_user_game_uq UNIQUE (user_id, game_id),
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
    ),
    CONSTRAINT fk_baseball_pitching_stats_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_baseball_pitching_stats_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX baseball_pitching_stats_game_id_idx ON baseball_pitching_stats (game_id);


CREATE TABLE baseball_fielding_stats
(
    id                   BIGINT PRIMARY KEY DEFAULT nextval('baseball_fielding_stats_seq'),
    game_id              BIGINT  NOT NULL,
    user_id              BIGINT  NOT NULL,
    putouts              INTEGER,
    assists              INTEGER,
    errors               INTEGER,
    fielding_percentage  REAL,
    created_by           BIGINT,
    last_modified_by     BIGINT,
    created_date         TIMESTAMPTZ,
    last_modified_date   TIMESTAMPTZ,
    version              BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT baseball_fielding_stats_user_game_uq UNIQUE (user_id, game_id),
    CONSTRAINT baseball_fielding_stats_ranges CHECK (
        putouts BETWEEN 0 AND 999
        AND assists BETWEEN 0 AND 999
        AND errors BETWEEN 0 AND 999
    ),
    CONSTRAINT fk_baseball_fielding_stats_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_baseball_fielding_stats_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE INDEX baseball_fielding_stats_game_id_idx ON baseball_fielding_stats (game_id);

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

CREATE TABLE baseball_team_metadata
(
    team_instance_id   BIGINT PRIMARY KEY,
    score              INTEGER NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_baseball_team_metadata_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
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

CREATE TABLE basketball_team_metadata
(
    team_instance_id   BIGINT PRIMARY KEY,
    score              INTEGER NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_basketball_team_metadata_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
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

CREATE TABLE football_team_metadata
(
    team_instance_id   BIGINT PRIMARY KEY,
    score              INTEGER NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_football_team_metadata_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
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

CREATE TABLE tennis_team_metadata
(
    team_instance_id   BIGINT PRIMARY KEY,
    sets_won           INTEGER NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_tennis_team_metadata_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
);

CREATE TABLE tennis_individual_metadata
(
    individual_participant_id BIGINT PRIMARY KEY,
    sets_won                 INTEGER NOT NULL,
    created_by               BIGINT,
    last_modified_by         BIGINT,
    created_date             TIMESTAMPTZ,
    last_modified_date       TIMESTAMPTZ,

    CONSTRAINT fk_tennis_individual_metadata_participant FOREIGN KEY (individual_participant_id) REFERENCES individual_participant (id) ON DELETE CASCADE
);

CREATE TABLE tennis_set_score
(
    id                           BIGINT PRIMARY KEY DEFAULT nextval('tennis_set_score_seq'),
    set_number                   INTEGER NOT NULL,
    games_won                    INTEGER NOT NULL,
    tiebreak_points              INTEGER,
    tennis_individual_metadata_id BIGINT,
    tennis_team_metadata_id      BIGINT,
    created_by                   BIGINT,
    last_modified_by             BIGINT,
    created_date                 TIMESTAMPTZ,
    last_modified_date           TIMESTAMPTZ,

    CONSTRAINT fk_tennis_set_score_individual FOREIGN KEY (tennis_individual_metadata_id) REFERENCES tennis_individual_metadata (individual_participant_id) ON DELETE CASCADE,
    CONSTRAINT fk_tennis_set_score_team FOREIGN KEY (tennis_team_metadata_id) REFERENCES tennis_team_metadata (team_instance_id) ON DELETE CASCADE,
    CONSTRAINT chk_tennis_set_score_exactly_one_parent CHECK (
        (tennis_individual_metadata_id IS NOT NULL AND tennis_team_metadata_id IS NULL) OR
        (tennis_individual_metadata_id IS NULL AND tennis_team_metadata_id IS NOT NULL)
    )
);

CREATE INDEX idx_tennis_set_score_individual ON tennis_set_score (tennis_individual_metadata_id);
CREATE INDEX idx_tennis_set_score_team ON tennis_set_score (tennis_team_metadata_id);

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

CREATE TABLE pickleball_team_metadata
(
    team_instance_id   BIGINT PRIMARY KEY,
    games_won          INTEGER NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_pickleball_team_metadata_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
);

CREATE TABLE pickleball_individual_metadata
(
    individual_participant_id BIGINT PRIMARY KEY,
    games_won                INTEGER NOT NULL,
    created_by               BIGINT,
    last_modified_by         BIGINT,
    created_date             TIMESTAMPTZ,
    last_modified_date       TIMESTAMPTZ,

    CONSTRAINT fk_pickleball_individual_metadata_participant FOREIGN KEY (individual_participant_id) REFERENCES individual_participant (id) ON DELETE CASCADE
);

CREATE TABLE pickleball_game_score
(
    id                              BIGINT PRIMARY KEY DEFAULT nextval('pickleball_game_score_seq'),
    game_number                     INTEGER NOT NULL,
    points_scored                   INTEGER NOT NULL,
    pickleball_individual_metadata_id BIGINT,
    pickleball_team_metadata_id     BIGINT,
    created_by                      BIGINT,
    last_modified_by                BIGINT,
    created_date                    TIMESTAMPTZ,
    last_modified_date              TIMESTAMPTZ,

    CONSTRAINT fk_pickleball_game_score_individual FOREIGN KEY (pickleball_individual_metadata_id) REFERENCES pickleball_individual_metadata (individual_participant_id) ON DELETE CASCADE,
    CONSTRAINT fk_pickleball_game_score_team FOREIGN KEY (pickleball_team_metadata_id) REFERENCES pickleball_team_metadata (team_instance_id) ON DELETE CASCADE,
    CONSTRAINT chk_pickleball_game_score_exactly_one_parent CHECK (
        (pickleball_individual_metadata_id IS NOT NULL AND pickleball_team_metadata_id IS NULL) OR
        (pickleball_individual_metadata_id IS NULL AND pickleball_team_metadata_id IS NOT NULL)
    )
);

CREATE INDEX idx_pickleball_game_score_individual ON pickleball_game_score (pickleball_individual_metadata_id);
CREATE INDEX idx_pickleball_game_score_team ON pickleball_game_score (pickleball_team_metadata_id);

CREATE SEQUENCE volleyball_set_score_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE volleyball_stats_seq START WITH 1 INCREMENT BY 50;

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

CREATE TABLE volleyball_team_metadata (
    team_instance_id   BIGINT PRIMARY KEY,
    sets_won           INTEGER NOT NULL DEFAULT 0,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_volleyball_team_metadata_team
        FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
);

CREATE TABLE volleyball_set_score (
    id                          BIGINT DEFAULT nextval('volleyball_set_score_seq') PRIMARY KEY,
    volleyball_team_metadata_id BIGINT NOT NULL,
    set_number                  INTEGER NOT NULL,
    points_scored               INTEGER NOT NULL,
    created_by                  BIGINT,
    last_modified_by            BIGINT,
    created_date                TIMESTAMPTZ,
    last_modified_date          TIMESTAMPTZ,
    CONSTRAINT fk_volleyball_set_score_team_metadata
        FOREIGN KEY (volleyball_team_metadata_id) REFERENCES volleyball_team_metadata (team_instance_id) ON DELETE CASCADE
);

CREATE INDEX idx_volleyball_set_score_team ON volleyball_set_score (volleyball_team_metadata_id);

CREATE SEQUENCE points_score_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE points_score
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('points_score_seq'),
    team_instance_id          BIGINT UNIQUE,
    individual_participant_id BIGINT UNIQUE,
    points                    INTEGER NOT NULL,
    created_by                BIGINT,
    last_modified_by          BIGINT,
    created_date              TIMESTAMPTZ,
    last_modified_date        TIMESTAMPTZ,

    CONSTRAINT fk_points_score_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE,
    CONSTRAINT fk_points_score_individual FOREIGN KEY (individual_participant_id) REFERENCES individual_participant (id) ON DELETE CASCADE,
    CONSTRAINT points_score_one_side CHECK (num_nonnulls(team_instance_id, individual_participant_id) = 1),
    CONSTRAINT points_score_range CHECK (points BETWEEN 0 AND 999)
);

CREATE SEQUENCE sets_score_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE sets_score
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('sets_score_seq'),
    team_instance_id          BIGINT UNIQUE,
    individual_participant_id BIGINT UNIQUE,
    sets_won                  INTEGER NOT NULL,
    created_by                BIGINT,
    last_modified_by          BIGINT,
    created_date              TIMESTAMPTZ,
    last_modified_date        TIMESTAMPTZ,

    CONSTRAINT fk_sets_score_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE,
    CONSTRAINT fk_sets_score_individual FOREIGN KEY (individual_participant_id) REFERENCES individual_participant (id) ON DELETE CASCADE,
    CONSTRAINT sets_score_one_side CHECK (num_nonnulls(team_instance_id, individual_participant_id) = 1),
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

CREATE SEQUENCE tennis_score_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE tennis_score
(
    id                        BIGINT PRIMARY KEY DEFAULT nextval('tennis_score_seq'),
    team_instance_id          BIGINT UNIQUE,
    individual_participant_id BIGINT UNIQUE,
    sets_won                  INTEGER NOT NULL,
    created_by                BIGINT,
    last_modified_by          BIGINT,
    created_date              TIMESTAMPTZ,
    last_modified_date        TIMESTAMPTZ,

    CONSTRAINT fk_tennis_score_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE,
    CONSTRAINT fk_tennis_score_individual FOREIGN KEY (individual_participant_id) REFERENCES individual_participant (id) ON DELETE CASCADE,
    CONSTRAINT tennis_score_one_side CHECK (num_nonnulls(team_instance_id, individual_participant_id) = 1),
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
    user_id            BIGINT NOT NULL,
    game_id            BIGINT NOT NULL,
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
    CONSTRAINT fk_volleyball_stats_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_volleyball_stats_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT uq_volleyball_stats_user_game UNIQUE (user_id, game_id),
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

CREATE INDEX volleyball_game_id_idx ON volleyball_stats (game_id);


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


CREATE SEQUENCE resource_metadata_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE resource_metadata
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('resource_metadata_seq'),
    purpose            TEXT        NOT NULL,
    owner_entity_id    BIGINT      NOT NULL,
    user_id            BIGINT      NOT NULL REFERENCES playground_user (id),
    filename           TEXT        NOT NULL,
    key                TEXT        NOT NULL,
    size               BIGINT      NOT NULL DEFAULT 0,
    mime_type          TEXT        NOT NULL,
    resource_status    TEXT        NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,

    CONSTRAINT resource_metadata_key_uq UNIQUE (key),
    CONSTRAINT resource_metadata_purpose_chk CHECK (purpose IN
        ('USER_PROFILE_PICTURE','GAME_MEDIA','CHAT_MEDIA','LEAGUE_LOGO','GROUP_LOGO','ORGANIZATION_LOGO')),
    CONSTRAINT resource_metadata_status_chk CHECK (resource_status IN ('REQUESTED','PERMANENT'))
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

CREATE SEQUENCE organization_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE organization_admin_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE league_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE league_membership_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE season_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE league_team_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE league_team_roster_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE league_player_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE casual_group_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE group_membership_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE group_player_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE game_series_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE occurrence_rsvp_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE standing_rsvp_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE invitation_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE invite_link_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE organization (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('organization_seq'),
    slug               TEXT NOT NULL UNIQUE,
    name               TEXT NOT NULL,
    description        TEXT,
    archived_at        TIMESTAMPTZ,
    created_by_id      BIGINT NOT NULL REFERENCES playground_user(id),
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    version            BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX organization_slug_idx ON organization(slug);
CREATE INDEX organization_active_idx ON organization(id) WHERE archived_at IS NULL;

CREATE TABLE organization_admin (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('organization_admin_seq'),
    organization_id    BIGINT NOT NULL REFERENCES organization(id) ON DELETE CASCADE,
    user_id            BIGINT NOT NULL REFERENCES playground_user(id),
    invited_by_id      BIGINT REFERENCES playground_user(id),
    accepted_at        TIMESTAMPTZ,
    departed_at        TIMESTAMPTZ,
    departure_reason   TEXT,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT
);
CREATE UNIQUE INDEX organization_admin_active_uidx
    ON organization_admin(organization_id, user_id) WHERE departed_at IS NULL;
CREATE INDEX organization_admin_user_idx ON organization_admin(user_id);

CREATE TABLE league (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('league_seq'),
    organization_id    BIGINT NOT NULL REFERENCES organization(id) ON DELETE RESTRICT,
    slug               TEXT NOT NULL,
    name               TEXT NOT NULL,
    sport_type         TEXT NOT NULL,
    sport_subtype      TEXT,
    description        TEXT,
    visibility         TEXT NOT NULL DEFAULT 'PUBLIC',
    status             TEXT NOT NULL DEFAULT 'ACTIVE',
    timezone           TEXT NOT NULL,
    chat_room_id       BIGINT UNIQUE REFERENCES chat_room(id) ON DELETE RESTRICT,
    created_by_id      BIGINT NOT NULL REFERENCES playground_user(id),
    game_defaults      JSONB,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    version            BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX league_slug_in_org_uidx ON league(organization_id, slug);
CREATE INDEX league_sport_idx ON league(sport_type);
CREATE INDEX league_status_idx ON league(status) WHERE status = 'ACTIVE';

CREATE TABLE league_membership (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('league_membership_seq'),
    league_id          BIGINT NOT NULL REFERENCES league(id) ON DELETE CASCADE,
    user_id            BIGINT NOT NULL REFERENCES playground_user(id),
    role               TEXT NOT NULL,
    invited_by_id      BIGINT REFERENCES playground_user(id),
    accepted_at        TIMESTAMPTZ,
    departed_at        TIMESTAMPTZ,
    departure_reason   TEXT,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT
);
CREATE UNIQUE INDEX league_membership_active_uidx
    ON league_membership(league_id, user_id) WHERE departed_at IS NULL;
CREATE INDEX league_membership_user_idx ON league_membership(user_id);
CREATE INDEX league_membership_league_departed_idx ON league_membership(league_id, id) WHERE departed_at IS NOT NULL;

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
    version                  BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT season_dates_order CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);
CREATE INDEX season_league_idx ON season(league_id);
CREATE INDEX season_end_date_idx ON season(end_date) WHERE status = 'ACTIVE';

CREATE TABLE league_player (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('league_player_seq'),
    league_id          BIGINT NOT NULL REFERENCES league(id) ON DELETE CASCADE,
    user_id            BIGINT REFERENCES playground_user(id),
    display_name       TEXT NOT NULL,
    status             TEXT NOT NULL DEFAULT 'ACTIVE',
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT
);
CREATE UNIQUE INDEX league_player_user_active_uidx
    ON league_player(league_id, user_id) WHERE user_id IS NOT NULL AND status != 'REMOVED';
CREATE INDEX league_player_league_idx ON league_player(league_id);

CREATE TABLE league_team (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('league_team_seq'),
    season_id          BIGINT NOT NULL REFERENCES season(id) ON DELETE CASCADE,
    name               TEXT NOT NULL,
    color              TEXT,
    captain_user_id    BIGINT REFERENCES playground_user(id),
    archived_at        TIMESTAMPTZ,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    version            BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX league_team_season_idx ON league_team(season_id);
CREATE INDEX league_team_captain_idx ON league_team(captain_user_id) WHERE captain_user_id IS NOT NULL;

CREATE TABLE league_team_roster (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('league_team_roster_seq'),
    team_id            BIGINT NOT NULL REFERENCES league_team(id) ON DELETE CASCADE,
    player_id          BIGINT NOT NULL REFERENCES league_player(id) ON DELETE CASCADE,
    added_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    removed_at         TIMESTAMPTZ,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT
);
CREATE UNIQUE INDEX league_team_roster_active_uidx
    ON league_team_roster(team_id, player_id) WHERE removed_at IS NULL;
CREATE INDEX league_team_roster_player_idx ON league_team_roster(player_id);

CREATE TABLE casual_group (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('casual_group_seq'),
    slug               TEXT NOT NULL UNIQUE,
    name               TEXT NOT NULL,
    sport_type         TEXT,
    sport_subtype      TEXT,
    description        TEXT,
    visibility         TEXT NOT NULL DEFAULT 'UNLISTED',
    status             TEXT NOT NULL DEFAULT 'ACTIVE',
    timezone           TEXT NOT NULL,
    chat_room_id       BIGINT UNIQUE REFERENCES chat_room(id) ON DELETE RESTRICT,
    created_by_id      BIGINT NOT NULL REFERENCES playground_user(id),
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    version            BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX casual_group_slug_idx ON casual_group(slug);

CREATE TABLE group_membership (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('group_membership_seq'),
    group_id           BIGINT NOT NULL REFERENCES casual_group(id) ON DELETE CASCADE,
    user_id            BIGINT NOT NULL REFERENCES playground_user(id),
    role               TEXT NOT NULL,
    invited_by_id      BIGINT REFERENCES playground_user(id),
    accepted_at        TIMESTAMPTZ,
    departed_at        TIMESTAMPTZ,
    departure_reason   TEXT,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT
);
CREATE UNIQUE INDEX group_membership_active_uidx
    ON group_membership(group_id, user_id) WHERE departed_at IS NULL;
CREATE INDEX group_membership_user_idx ON group_membership(user_id);

CREATE TABLE group_player (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('group_player_seq'),
    group_id           BIGINT NOT NULL REFERENCES casual_group(id) ON DELETE CASCADE,
    user_id            BIGINT REFERENCES playground_user(id),
    display_name       TEXT NOT NULL,
    status             TEXT NOT NULL DEFAULT 'ACTIVE',
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT
);
CREATE UNIQUE INDEX group_player_user_active_uidx
    ON group_player(group_id, user_id) WHERE user_id IS NOT NULL AND status != 'REMOVED';
CREATE INDEX group_player_group_idx ON group_player(group_id);

CREATE TABLE game_series (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('game_series_seq'),
    group_id           BIGINT NOT NULL REFERENCES casual_group(id) ON DELETE CASCADE,
    name               TEXT,
    rrule              TEXT NOT NULL,
    dtstart            TIMESTAMPTZ NOT NULL,
    duration_minutes   INT NOT NULL CHECK (duration_minutes > 0),
    location_name      TEXT,
    location_geo       geography(Point, 4326),
    sport_type         TEXT NOT NULL,
    game_defaults      JSONB NOT NULL,
    skip_dates         DATE[] NOT NULL DEFAULT ARRAY[]::DATE[],
    max_participants   INT CHECK (max_participants > 0),
    status             TEXT NOT NULL DEFAULT 'ACTIVE',
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    version            BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX game_series_group_idx ON game_series(group_id);
CREATE INDEX game_series_status_idx ON game_series(status) WHERE status = 'ACTIVE';
CREATE INDEX game_series_geo_idx ON game_series USING GIST(location_geo);

CREATE TABLE occurrence_rsvp (
    id                    BIGINT PRIMARY KEY DEFAULT nextval('occurrence_rsvp_seq'),
    series_id             BIGINT NOT NULL REFERENCES game_series(id) ON DELETE CASCADE,
    local_occurrence_date DATE NOT NULL,
    user_id               BIGINT NOT NULL REFERENCES playground_user(id),
    status                TEXT NOT NULL,
    source                TEXT NOT NULL,
    guest_name            TEXT,
    resolved_to_game_id   BIGINT REFERENCES game(id) ON DELETE SET NULL,
    tombstoned_at         TIMESTAMPTZ,
    waitlisted_at         TIMESTAMPTZ,
    promoted_guest_participant_id BIGINT REFERENCES individual_participant(id) ON DELETE SET NULL,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT occurrence_rsvp_waitlisted_at_iff_waitlist
        CHECK ((status = 'WAITLIST') = (waitlisted_at IS NOT NULL)),
    CONSTRAINT occurrence_rsvp_guest_name_len CHECK (char_length(guest_name) BETWEEN 1 AND 50)
);
CREATE UNIQUE INDEX occurrence_rsvp_identity_uidx
    ON occurrence_rsvp(series_id, local_occurrence_date, user_id);
CREATE INDEX occurrence_rsvp_waitlist_idx
    ON occurrence_rsvp(series_id, local_occurrence_date, waitlisted_at, id)
    WHERE status = 'WAITLIST';
CREATE INDEX occurrence_rsvp_user_upcoming_idx
    ON occurrence_rsvp(user_id, local_occurrence_date)
    WHERE tombstoned_at IS NULL;
CREATE INDEX occurrence_rsvp_standing_derived_sweep_idx
    ON occurrence_rsvp(series_id, user_id, local_occurrence_date)
    WHERE source = 'STANDING_DERIVED' AND tombstoned_at IS NULL AND resolved_to_game_id IS NULL;
CREATE INDEX occurrence_rsvp_resolved_game_idx
    ON occurrence_rsvp(resolved_to_game_id)
    WHERE resolved_to_game_id IS NOT NULL;
CREATE INDEX occurrence_rsvp_promoted_guest_idx
    ON occurrence_rsvp(promoted_guest_participant_id)
    WHERE promoted_guest_participant_id IS NOT NULL;

CREATE TABLE standing_rsvp (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('standing_rsvp_seq'),
    series_id          BIGINT NOT NULL REFERENCES game_series(id) ON DELETE CASCADE,
    user_id            BIGINT NOT NULL REFERENCES playground_user(id),
    default_status     TEXT NOT NULL,
    starts_from_date   DATE,
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT
);
CREATE UNIQUE INDEX standing_rsvp_uidx ON standing_rsvp(series_id, user_id);

CREATE TABLE invitation (
    id                  BIGINT PRIMARY KEY DEFAULT nextval('invitation_seq'),
    owner_type          TEXT NOT NULL,
    owner_id            BIGINT NOT NULL,
    email               TEXT,
    invitee_user_id     BIGINT REFERENCES playground_user(id),
    invited_by_id       BIGINT NOT NULL REFERENCES playground_user(id),
    role                TEXT NOT NULL,
    status              TEXT NOT NULL DEFAULT 'SENT',
    token               VARCHAR(64) NOT NULL UNIQUE,
    expires_at          TIMESTAMPTZ NOT NULL,
    sent_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_event_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    accepted_by_user_id BIGINT REFERENCES playground_user(id),
    created_date        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by          BIGINT,
    last_modified_by    BIGINT,
    CONSTRAINT invitation_recipient_exactly_one
        CHECK ((email IS NOT NULL AND invitee_user_id IS NULL)
            OR (email IS NULL AND invitee_user_id IS NOT NULL))
);
CREATE UNIQUE INDEX invitation_pending_email_uidx
    ON invitation(owner_type, owner_id, email) WHERE status = 'SENT' AND email IS NOT NULL;
CREATE UNIQUE INDEX invitation_pending_user_uidx
    ON invitation(owner_type, owner_id, invitee_user_id) WHERE status = 'SENT' AND invitee_user_id IS NOT NULL;
CREATE INDEX invitation_owner_status_idx ON invitation(owner_type, owner_id, status, id);
CREATE INDEX invitation_expiry_sweep_idx ON invitation(expires_at) WHERE status = 'SENT';

CREATE TABLE invite_link (
    id                 BIGINT PRIMARY KEY DEFAULT nextval('invite_link_seq'),
    owner_type         TEXT NOT NULL,
    owner_id           BIGINT NOT NULL,
    created_by_id      BIGINT NOT NULL REFERENCES playground_user(id),
    token              VARCHAR(64) NOT NULL UNIQUE,
    role               TEXT NOT NULL DEFAULT 'MEMBER',
    max_uses           INT,
    uses_remaining     INT,
    expires_at         TIMESTAMPTZ,
    revoked_at         TIMESTAMPTZ,
    revoked_by_id      BIGINT REFERENCES playground_user(id),
    created_date       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by         BIGINT,
    last_modified_by   BIGINT,
    CONSTRAINT invite_link_uses_consistent
        CHECK ((max_uses IS NULL AND uses_remaining IS NULL)
            OR (max_uses IS NOT NULL AND uses_remaining IS NOT NULL AND uses_remaining >= 0))
);
CREATE INDEX invite_link_owner_idx ON invite_link(owner_type, owner_id, id);

CREATE TABLE invite_link_redemption (
    invite_link_id BIGINT NOT NULL REFERENCES invite_link(id) ON DELETE CASCADE,
    user_id        BIGINT NOT NULL REFERENCES playground_user(id),
    redeemed_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (invite_link_id, user_id)
);

CREATE TABLE game_result (
    id                              BIGINT PRIMARY KEY REFERENCES game(id) ON DELETE CASCADE,
    reported_by_id                  BIGINT NOT NULL REFERENCES playground_user(id),
    reported_at                     TIMESTAMPTZ NOT NULL,
    confirmed_by_id                 BIGINT REFERENCES playground_user(id),
    confirmed_at                    TIMESTAMPTZ,
    forfeit_winner_team_instance_id BIGINT REFERENCES team_instance(id) DEFERRABLE INITIALLY DEFERRED,
    created_date                    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by                      BIGINT,
    last_modified_by                BIGINT
);
CREATE INDEX game_result_reported_by_idx    ON game_result (reported_by_id);
CREATE INDEX game_result_confirmed_by_idx   ON game_result (confirmed_by_id) WHERE confirmed_by_id IS NOT NULL;
CREATE INDEX game_result_forfeit_winner_idx ON game_result (forfeit_winner_team_instance_id)
    WHERE forfeit_winner_team_instance_id IS NOT NULL;

CREATE SEQUENCE game_result_audit_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE TABLE game_result_audit (
    id                      BIGINT PRIMARY KEY DEFAULT nextval('game_result_audit_seq'),
    game_id                 BIGINT NOT NULL REFERENCES game(id) ON DELETE CASCADE,
    action                  TEXT NOT NULL,
    actor_id                BIGINT NOT NULL REFERENCES playground_user(id),
    reason                  TEXT,
    winner_team_instance_id BIGINT REFERENCES team_instance(id) ON DELETE SET NULL,
    snapshot                JSONB NOT NULL,
    created_date            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_modified_date      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by              BIGINT,
    last_modified_by        BIGINT,
    CONSTRAINT game_result_audit_action_chk CHECK (action IN ('DISPUTE','VOID','UNFINALIZE','SCORE_EDIT')),
    CONSTRAINT game_result_audit_reason_chk CHECK (action <> 'VOID' OR reason IS NOT NULL),
    CONSTRAINT game_result_audit_snapshot_chk CHECK (jsonb_typeof(snapshot) = 'object')
);
CREATE INDEX game_result_audit_game_idx ON game_result_audit (game_id, created_date);
CREATE INDEX game_result_audit_winner_idx ON game_result_audit (winner_team_instance_id) WHERE winner_team_instance_id IS NOT NULL;
CREATE INDEX game_result_audit_actor_idx ON game_result_audit (actor_id);

CREATE TABLE game_series_occurrence_notification_sent (
    series_id             BIGINT NOT NULL REFERENCES game_series(id) ON DELETE CASCADE,
    local_occurrence_date DATE NOT NULL,
    template              TEXT NOT NULL,
    sent_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (series_id, local_occurrence_date, template),
    CONSTRAINT game_series_occurrence_notification_sent_template_chk
        CHECK (template IN ('GAME_SERIES_OCCURRENCE_UPCOMING', 'GAME_SERIES_OCCURRENCE_REMINDER'))
);

CREATE TABLE game_reminder_sent (
    game_id BIGINT PRIMARY KEY REFERENCES game(id) ON DELETE CASCADE,
    sent_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE game ADD COLUMN league_id              BIGINT REFERENCES league(id)       ON DELETE SET NULL;
ALTER TABLE game ADD COLUMN group_id               BIGINT REFERENCES casual_group(id) ON DELETE SET NULL;
ALTER TABLE game ADD COLUMN season_id              BIGINT REFERENCES season(id)       ON DELETE SET NULL;
ALTER TABLE game ADD COLUMN source_series_id       BIGINT REFERENCES game_series(id)  ON DELETE RESTRICT;
ALTER TABLE game ADD COLUMN source_occurrence_date DATE;
ALTER TABLE game ADD COLUMN create_request_id      UUID;
ALTER TABLE game ADD CONSTRAINT game_source_series_atomic
    CHECK ((source_series_id IS NULL AND source_occurrence_date IS NULL)
        OR (source_series_id IS NOT NULL AND source_occurrence_date IS NOT NULL));
ALTER TABLE game ADD CONSTRAINT game_league_or_group_not_both
    CHECK (NOT (league_id IS NOT NULL AND group_id IS NOT NULL));
ALTER TABLE game ADD CONSTRAINT game_logged_shape CHECK (origin = 'PLANNED' OR (
    visibility IN ('PUBLIC', 'PRIVATE') AND league_id IS NULL AND group_id IS NULL AND source_series_id IS NULL));
ALTER TABLE game ADD CONSTRAINT game_recorded_standalone CHECK (result_recorded_at IS NULL OR (
    league_id IS NULL AND group_id IS NULL AND source_series_id IS NULL));
CREATE INDEX game_league_season_idx ON game(league_id, season_id) WHERE league_id IS NOT NULL;
CREATE INDEX game_season_idx ON game(season_id) WHERE season_id IS NOT NULL;
CREATE INDEX game_league_start_idx ON game(league_id, start_date) WHERE league_id IS NOT NULL;
CREATE INDEX game_group_start_idx ON game(group_id, start_date) WHERE group_id IS NOT NULL;
CREATE UNIQUE INDEX game_series_occurrence_uidx
    ON game(source_series_id, source_occurrence_date)
    WHERE source_series_id IS NOT NULL;
CREATE UNIQUE INDEX game_create_request_uidx ON game (created_by, create_request_id)
    WHERE create_request_id IS NOT NULL;

ALTER TABLE team_instance ADD COLUMN source_team_id BIGINT;
ALTER TABLE team_instance ADD COLUMN color          TEXT;
ALTER TABLE team_instance ADD COLUMN request_id     UUID;
CREATE INDEX team_instance_source_team_idx
    ON team_instance(source_team_id) WHERE source_team_id IS NOT NULL;
CREATE UNIQUE INDEX team_instance_request_uidx ON team_instance (game_id, request_id)
    WHERE request_id IS NOT NULL;

ALTER TABLE location ADD COLUMN timezone TEXT;

CREATE TABLE user_ical_token (
    user_id    BIGINT PRIMARY KEY REFERENCES playground_user(id) ON DELETE CASCADE,
    token      VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE chat_room ADD COLUMN league_id BIGINT REFERENCES league(id)       ON DELETE CASCADE;
ALTER TABLE chat_room ADD COLUMN group_id  BIGINT REFERENCES casual_group(id) ON DELETE CASCADE;
ALTER TABLE chat_room ADD CONSTRAINT chat_room_owner_by_type CHECK (
    (room_type = 'LEAGUE'       AND league_id IS NOT NULL AND group_id IS NULL) OR
    (room_type = 'CASUAL_GROUP' AND group_id  IS NOT NULL AND league_id IS NULL) OR
    (room_type NOT IN ('LEAGUE', 'CASUAL_GROUP') AND league_id IS NULL AND group_id IS NULL)
);
ALTER TABLE chat_room ADD CONSTRAINT chat_room_read_only_by_type
    CHECK (read_only_at IS NULL OR room_type IN ('LEAGUE', 'CASUAL_GROUP'));
CREATE UNIQUE INDEX chat_room_league_uidx ON chat_room(league_id) WHERE league_id IS NOT NULL;
CREATE UNIQUE INDEX chat_room_group_uidx  ON chat_room(group_id)  WHERE group_id  IS NOT NULL;

CREATE TABLE stats_save_request
(
    id         UUID PRIMARY KEY,
    game_id    BIGINT      NOT NULL REFERENCES game (id) ON DELETE CASCADE,
    saver_id   BIGINT      NOT NULL REFERENCES playground_user (id) ON DELETE CASCADE,
    category   TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    refused    TEXT[]      NOT NULL DEFAULT '{}'
);

CREATE INDEX idx_stats_save_request_created ON stats_save_request (created_at);
CREATE INDEX idx_stats_save_request_game ON stats_save_request (game_id);
CREATE INDEX idx_stats_save_request_saver ON stats_save_request (saver_id);

CREATE TABLE game_revision
(
    game_id  BIGINT PRIMARY KEY,
    revision BIGINT NOT NULL,
    CONSTRAINT game_revision_positive CHECK (revision >= 1),
    CONSTRAINT fk_game_revision_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);
