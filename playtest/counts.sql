-- Counts for the Phase 1 playtest. It only reads. How to run it: README.md, "Playtest".
--   start, finish   the playtest window, with a time zone. Without a finish it runs up to now.
--   excluded        optional guest ids to leave out, separated by commas.
-- A browser that was a guest before the start is left out too. That covers the owner and the release checks.
\set ON_ERROR_STOP on
\if :{?finish}
\else
  \set finish now
\endif
\if :{?excluded}
\else
  \set excluded ''
\endif
\pset footer off
begin transaction isolation level repeatable read read only;

\echo
\echo Players
with player as (
    select id
    from guest
    where created_at >= :'start'::timestamptz and created_at < :'finish'::timestamptz
      and id::text <> all (string_to_array(replace(lower(:'excluded'), ' ', ''), ','))
), play as (
    -- Every final submission, next to what this guest had already done on the same level.
    select guest_id, level_id, score, stars,
           count(*) over earlier as tries_before,
           max(score) over earlier as best_before,
           max(stars) over earlier as stars_before
    from attempt
    where guest_id in (select id from player)
      and created_at >= :'start'::timestamptz and created_at < :'finish'::timestamptz
    window earlier as (partition by guest_id, level_id order by created_at, id rows between unbounded preceding and 1 preceding)
), finisher as (
    select guest_id
    from play
    where stars >= 1 and level_id in ('solo-1', 'solo-2', 'solo-3', 'solo-4', 'solo-5')
    group by guest_id
    having count(distinct level_id) = 5
), summary (line, what, guests) as (
    select 1, 'Pressed Test or Submit with a working design', count(*) from player
    union all
    select 2, 'Made at least one final submission', count(distinct guest_id) from play
    union all
    select 3, 'Finished all 5 levels (1 star or more on each)', count(*) from finisher
    union all
    select 4, '  of those, submitted a level more than once', count(distinct guest_id)
    from play join finisher using (guest_id) where tries_before > 0
    union all
    select 5, '  of those, beat their own best on a level', count(distinct guest_id)
    from play join finisher using (guest_id) where score > best_before
    union all
    select 6, '  of those, replayed a level they had finished', count(distinct guest_id)
    from play join finisher using (guest_id) where stars_before >= 1
    union all
    select 7, '  of those, replayed a finished level and beat it', count(distinct guest_id)
    from play join finisher using (guest_id) where stars_before >= 1 and score > best_before
)
select what, guests from summary order by line;

\echo Levels
with player as (
    select id
    from guest
    where created_at >= :'start'::timestamptz and created_at < :'finish'::timestamptz
      and id::text <> all (string_to_array(replace(lower(:'excluded'), ' ', ''), ','))
), best as (
    select guest_id, level_id, count(*) as submissions, max(score) as score, max(stars) as stars
    from attempt
    where guest_id in (select id from player)
      and created_at >= :'start'::timestamptz and created_at < :'finish'::timestamptz
    group by guest_id, level_id
)
select level.id as level,
       count(best.guest_id) as submitted,
       count(*) filter (where best.stars >= 1) as finished,
       count(*) filter (where best.stars = 3) as three_stars,
       coalesce(sum(best.submissions), 0) as submissions,
       round(avg(best.score)) as average_best
from (values ('solo-1'), ('solo-2'), ('solo-3'), ('solo-4'), ('solo-5')) as level (id)
left join best on best.level_id = level.id
group by level.id
order by level.id;

commit;
