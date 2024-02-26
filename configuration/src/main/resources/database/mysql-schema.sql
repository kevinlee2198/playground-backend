DROP TABLE if EXISTS basketball_box_score;
DROP TABLE if EXISTS livestream;
DROP TABLE if EXISTS team_instance_player;
DROP TABLE if EXISTS team_instance;
DROP TABLE if EXISTS team_player;
DROP TABLE if EXISTS team;
DROP TABLE if EXISTS game;
DROP TABLE if EXISTS player;

CREATE TABLE player (
    id BIGINT NOT NULL auto_increment,
    age INTEGER,
    height FLOAT(23),
    weight FLOAT(23),
    first_name VARCHAR(255),
    last_name VARCHAR(255),
    created_date DATETIME(6) NOT NULL,
    modified_date DATETIME(6) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    modified_by VARCHAR(255),
    PRIMARY KEY (id),
    UNIQUE INDEX (created_by)
);

CREATE TABLE game (
    id BIGINT NOT NULL auto_increment,
    sport_type enum ('BASKETBALL','FOOTBALL','BASEBALL','SWIM') NOT NULL,
    game_status enum ('PENDING','LIVE','COMPLETE') NOT NULL,
    start_date DATETIME(6) NOT NULL,
    end_date DATETIME(6),
    created_date DATETIME(6) NOT NULL,
    modified_date DATETIME(6) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    modified_by VARCHAR(255),
    PRIMARY KEY (id)
);

CREATE TABLE team (
    id BIGINT NOT NULL auto_increment,
    name VARCHAR(255),
    description VARCHAR(255),
    created_date DATETIME(6) NOT NULL,
    modified_date DATETIME(6) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    modified_by VARCHAR(255),
    PRIMARY KEY (id)
);

CREATE TABLE team_player (
    player_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    PRIMARY KEY (player_id, team_id),
    FOREIGN KEY (player_id) REFERENCES player(id),
    FOREIGN KEY (team_id) REFERENCES team(id)
);

CREATE TABLE team_instance (
    id BIGINT NOT NULL auto_increment,
    name VARCHAR(255),
    description VARCHAR(255),
    game_id BIGINT NOT NULL,
    team_id BIGINT,
    attributes VARCHAR(255),
    created_date DATETIME(6) NOT NULL,
    modified_date DATETIME(6) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    modified_by VARCHAR(255),
    PRIMARY KEY (id),
    FOREIGN KEY (game_id) REFERENCES game(id),
    FOREIGN KEY (team_id) REFERENCES team(id)
);

CREATE TABLE team_instance_player (
    player_id BIGINT NOT NULL,
    team_instance_id BIGINT NOT NULL,
    PRIMARY KEY (player_id, team_instance_id),
    FOREIGN KEY (player_id) REFERENCES player(id),
    FOREIGN KEY (team_instance_id) REFERENCES team_instance(id)
);


CREATE TABLE livestream (
    url VARCHAR(255),
    streamer VARCHAR(255) NOT NULL,
    start_date DATETIME(6),
    end_date DATETIME(6),
    game_id BIGINT NOT NULL,
    created_date DATETIME(6) NOT NULL,
    modified_date DATETIME(6) NOT NULL,
    PRIMARY KEY (game_id, streamer),
    FOREIGN KEY (game_id) REFERENCES game(id)
);

CREATE TABLE basketball_box_score (
    assists INTEGER,
    blocks INTEGER,
    defensive_rebounds INTEGER,
    field_goal_percentage FLOAT(23),
    field_goals_attempted INTEGER,
    field_goals_made INTEGER,
    free_throw_percentage FLOAT(23),
    free_throws_attempted INTEGER,
    free_throws_made INTEGER,
    offensive_rebounds INTEGER,
    personal_fouls INTEGER,
    points INTEGER,
    steals INTEGER,
    three_pointers_attempted INTEGER,
    three_pointers_made INTEGER,
    three_pointers_percentage FLOAT(23),
    total_rebounds INTEGER,
    turnovers INTEGER,
    two_pointer_percentage FLOAT(23),
    two_pointers_attempted INTEGER,
    two_pointers_made INTEGER,
    game_id BIGINT NOT NULL,
    player_id BIGINT NOT NULL,
    created_date DATETIME(6) NOT NULL,
    modified_date DATETIME(6) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    modified_by VARCHAR(255),
    PRIMARY KEY (game_id, player_id),
    FOREIGN KEY (game_id) REFERENCES game(id),
    FOREIGN KEY (player_id) REFERENCES player(id)
);