-- 선수 폼 조회용 테이블 두 개. 하루 2번 도는 계산 잡이 전체를 다시 계산해 바뀐 행만 쓴다.
-- 원본이 아니라 언제든 다시 만들 수 있는 계산 결과라서 대리키를 두지 않고, 다른 테이블로 FK도 걸지 않는다.
-- core 삭제나 선수 병합을 이 테이블이 막지 않게 하려는 것이다.
-- 경기·팀 조회는 team_core_id 로 시작해 PK 로 찾는다. 선수 조회는 player_form 을 전체 훑지만 선수당 몇 행뿐인
-- 작은 테이블이라 PK 말고 다른 인덱스는 두지 않는다.

-- 한 행 = 한 팀 소속으로 뛴 한 선수의 한 대회 폼 평가. 점수는 같은 대회 선수끼리 비교한다.
-- 출전이 부족한 선수이거나 선수 간 차이를 운과 구분할 수 없는 대회면 eligible 이 false 이고 form_score 는 NULL 이다.
CREATE TABLE player_form
(
    team_core_id     BIGINT        NOT NULL,
    player_core_id   BIGINT        NOT NULL,
    league_core_id   BIGINT        NOT NULL,
    position         VARCHAR(1)    NOT NULL,
    form_score       NUMERIC(5, 2),
    avg_rating       NUMERIC(5, 3),
    adjusted_rating  NUMERIC(5, 3),
    games            INTEGER       NOT NULL,
    qualifying_games INTEGER       NOT NULL,
    minutes          INTEGER       NOT NULL,
    eligible         BOOLEAN       NOT NULL,
    CONSTRAINT pk_player_form PRIMARY KEY (team_core_id, player_core_id, league_core_id)
);

-- 한 행 = 위 평가에 쓴 최근 경기 하나. 대회마다 최근 5경기까지 있어, 대회를 가리지 않은 최근 5경기도 이 안에 있다.
-- 통계의 NULL 은 원본이 NULL 을 준 것으로, 0 으로 바꾸지 않고 둔다.
CREATE TABLE player_recent_match_stats
(
    team_core_id     BIGINT   NOT NULL,
    player_core_id   BIGINT   NOT NULL,
    fixture_core_id  BIGINT   NOT NULL,
    league_core_id   BIGINT   NOT NULL,
    recent_order     INTEGER  NOT NULL, -- 그 대회 안에서 1 이 가장 최근
    minutes          INTEGER  NOT NULL,
    rating           NUMERIC(5, 3),
    goals            INTEGER,
    assists          INTEGER,
    shots            INTEGER,
    shots_on_target  INTEGER,
    key_passes       INTEGER,
    tackles          INTEGER,
    interceptions    INTEGER,
    dribbles         INTEGER,
    saves            INTEGER,
    fouls            INTEGER,
    passes_completed INTEGER,
    passes_attempted INTEGER,
    duels_won        INTEGER,
    duels_total      INTEGER,
    CONSTRAINT pk_player_recent_match_stats PRIMARY KEY (team_core_id, player_core_id, fixture_core_id)
);
