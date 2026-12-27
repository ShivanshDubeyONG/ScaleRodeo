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

-- One Casual match. The server keeps the time and the tests. A player's hidden skill is where everyone starts plus all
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
