create table if not exists guest (
    id uuid primary key,
    created_at timestamptz not null default now()
);

create table if not exists attempt (
    id bigint generated always as identity primary key,
    guest_id uuid not null references guest (id),
    level_id text not null,
    design jsonb not null,
    score int not null,
    stars int not null,
    created_at timestamptz not null default now()
);

create index if not exists attempt_guest_level on attempt (guest_id, level_id);

-- An account owns one guest, so signing up moves no attempts. The primary key lets only one account claim a guest.
create table if not exists account (
    guest_id uuid primary key references guest (id),
    name text not null,
    password text not null,
    created_at timestamptz not null default now()
);

create unique index if not exists account_name on account (lower(name));

-- One match. The server keeps the time and the tests. A player's hidden skill is where everyone starts plus all
-- of their skill changes, so it cannot count a match twice. bot_tries is null when the opponent is not a bot.
create table if not exists casual_match (
    id uuid primary key,
    guest_id uuid not null references guest (id),
    case_id text not null,
    seed bigint not null,
    build_at timestamptz not null,
    ends_at timestamptz not null,
    tests_left int not null check (tests_left >= 0),
    opponent text not null,
    opponent_design jsonb not null,
    opponent_score int not null,
    opponent_cost int not null,
    bot_tries int,
    design jsonb,
    score int,
    cost int,
    outcome text,
    skill_change int not null default 0,
    finished_at timestamptz
);

create index if not exists casual_match_guest on casual_match (guest_id);

-- One match at a time, also from two tabs at once.
create unique index if not exists casual_match_open on casual_match (guest_id) where outcome is null;

-- Ranked matches live in the same table, whose name is older than they are. A rating is where everyone starts plus all of
-- the player's rating changes. rating and opponent_rating are from when the match began, and empty for Casual.
-- saved_from is the match a saved opponent's design was played in.
alter table casual_match add column if not exists mode text not null default 'CASUAL';
alter table casual_match add column if not exists rating int;
alter table casual_match add column if not exists opponent_rating int;
alter table casual_match add column if not exists rating_change int not null default 0;
alter table casual_match add column if not exists saved_from uuid references casual_match (id);

-- Arena 1 was the only one before this column, so a Ranked match without a number was played there. In arenas where players
-- pick components, picking starts at pick_at and ends at build_at. picks is what this player has picked so far.
alter table casual_match add column if not exists arena int;
alter table casual_match add column if not exists pick_at timestamptz;
alter table casual_match add column if not exists picks jsonb;

-- Who the opponent is: LIVE, SAVED, BOT or CHALLENGE. Older matches get theirs from what was known about them.
alter table casual_match add column if not exists kind text;
update casual_match set kind = case when bot_tries is not null or saved_from is null then 'BOT' when mode = 'RANKED' then 'SAVED' else 'CHALLENGE' end
where kind is null;
alter table casual_match alter column kind set default 'BOT';
alter table casual_match alter column kind set not null;

-- A live match is two rows, one for each player, that point at each other in rival_match. Both have the same case, seed and
-- times. The opponent's design and score stay empty until this player may see them. gone_at is since when this player has no
-- connection. home_arena is the player's own, where the match was played in a lower one. reason is what decided the match.
alter table casual_match alter column opponent_design drop not null;
alter table casual_match alter column opponent_score drop not null;
alter table casual_match alter column opponent_cost drop not null;
alter table casual_match add column if not exists rival_match uuid references casual_match (id);
alter table casual_match add column if not exists gone_at timestamptz;
alter table casual_match add column if not exists tested_at timestamptz;
alter table casual_match add column if not exists home_arena int;
alter table casual_match add column if not exists reason text;

-- Quick-fire, only after a close match. It runs from quick_at. questions are ids from quick-fire.json. answers are this
-- player's, by question, with how long each took. opponent_answers are a bot's from the start, and a live opponent's only at the end.
alter table casual_match add column if not exists quick_at timestamptz;
alter table casual_match add column if not exists questions jsonb;
alter table casual_match add column if not exists answers jsonb;
alter table casual_match add column if not exists opponent_answers jsonb;

-- The attack phase, from the first arena that has one. It runs from attack_at. attacks are what this player does to the other
-- design, and attacks_ready is whether that is final. opponent_attacks are a bot's from the start, and a live opponent's only
-- once attacked says that they ran. From then on both scores are for the whole match, before that only for the design.
alter table casual_match add column if not exists attack_at timestamptz;
alter table casual_match add column if not exists attacks jsonb;
alter table casual_match add column if not exists attacks_ready boolean not null default false;
alter table casual_match add column if not exists opponent_attacks jsonb;
alter table casual_match add column if not exists attacked boolean not null default false;

-- What cost a submitted design the most requests in its final test, saved together with it: a reason from Review, or NONE if
-- nothing was lost, and the type of component to blame, empty if none was. Matches from before these columns have neither.
alter table casual_match add column if not exists bottleneck text;
alter table casual_match add column if not exists bottleneck_type text;

-- The one Supply Crate a player can earn, and the match that earned it. The key refuses a second one. Only the statement that
-- ends a match writes here, so matches won before this table was there never count. Whoever opened it has what is in it.
create table if not exists supply_crate (
    guest_id uuid primary key references guest (id),
    match_id uuid not null references casual_match (id),
    earned_at timestamptz not null default now(),
    opened_at timestamptz
);

-- What a player chose in their profile. hidden keeps it from everyone but friends. college is an id from colleges.json.
alter table account add column if not exists hidden boolean not null default false;
alter table account add column if not exists college text;

-- Two friends, or a request that to_id has not answered yet. Each pair has one row, whoever asked first.
create table if not exists friend (
    from_id uuid not null references account (guest_id),
    to_id uuid not null references account (guest_id),
    accepted boolean not null default false,
    created_at timestamptz not null default now(),
    primary key (from_id, to_id),
    check (from_id <> to_id)
);

create unique index if not exists friend_pair on friend (least(from_id, to_id), greatest(from_id, to_id));

-- A finished Casual match that its player sent to a friend. A link to it works without a row here. Whoever takes it up plays
-- a Casual match with that one as saved_from.
create table if not exists challenge (
    match_id uuid not null references casual_match (id),
    to_id uuid not null references account (guest_id),
    created_at timestamptz not null default now(),
    primary key (match_id, to_id)
);

-- The Daily Bug of each day. The first request of the day writes it, so a new version with more puzzles does not change it.
create table if not exists daily_puzzle (
    day date primary key,
    puzzle_id text not null
);

-- One answer to Daily Bug for each account and day. The key refuses a second one, also from two tabs at once.
create table if not exists daily_answer (
    guest_id uuid not null references account (guest_id),
    day date not null,
    puzzle_id text not null,
    choice int not null,
    solved boolean not null,
    created_at timestamptz not null default now(),
    primary key (guest_id, day)
);

-- Sign-ins. The two tables of Spring Session's own script for PostgreSQL, made so that it can run on every start.
create table if not exists spring_session (
    primary_id char(36) not null,
    session_id char(36) not null,
    creation_time bigint not null,
    last_access_time bigint not null,
    max_inactive_interval int not null,
    expiry_time bigint not null,
    principal_name varchar(100),
    constraint spring_session_pk primary key (primary_id)
);

create unique index if not exists spring_session_ix1 on spring_session (session_id);
create index if not exists spring_session_ix2 on spring_session (expiry_time);
create index if not exists spring_session_ix3 on spring_session (principal_name);

create table if not exists spring_session_attributes (
    session_primary_id char(36) not null,
    attribute_name varchar(200) not null,
    attribute_bytes bytea not null,
    constraint spring_session_attributes_pk primary key (session_primary_id, attribute_name),
    constraint spring_session_attributes_fk foreign key (session_primary_id) references spring_session (primary_id) on delete cascade
);

-- Tries to sign in since the last right password, by name in small letters. Forgotten at ends_at, and after too many tries
-- nobody can try that name until then.
create table if not exists sign_in_try (
    name text primary key,
    tries int not null,
    ends_at timestamptz not null
);
