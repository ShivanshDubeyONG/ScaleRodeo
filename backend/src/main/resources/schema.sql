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
