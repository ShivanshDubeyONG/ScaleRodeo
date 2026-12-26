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
