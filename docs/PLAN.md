# Scale Rodeo PLAN

Product rules come from `MVP.md`, engineering rules from `HANDOFF.md`. Later phases are planned when they arrive.

- **Phase 5, "later":** built and tested locally on 2026-12-30. Three things still need people: two real devices, the launch, and the playtest of Phase 1. See sections 37 to 39, and the steps in `README.md`.
- **Phase 4, "live":** passed on 2026-12-30, built and tested locally. The owner left its check to be done here: two different browsers over the Wi-Fi address, one as a phone and one as a laptop, and not two people with a real phone. See sections 29 to 36.
- **Phase 3, "competition":** complete on 2026-12-28, built and tested locally. See sections 22 to 28.
- **Phase 2, "a reason to return":** built, not launched. **Checkpoints 1 to 6 of 7 are finished.** The account hardening before checkpoint 7 is finished too. Checkpoint 7 was rehearsed again on 2026-12-28 with the finished Phase 3 build, but is not online: the Render and Neon accounts have to be set up by the owner. See section 20.
- **Phase 1, "is it fun?":** built, approved on 2026-12-27 with the defaults in section 10. **Not passed yet:** the 30-student playtest is still pending. The owner put it off on 2026-12-27, and on 2026-12-28 made it a follow-up that no later phase waits for. Its "Done when" in section 1 is unchanged and still open.

# Phase 1

## 1. Scope

**In:** board, simulation engine, the 9 components of Arenas 1-2, Solo levels 1-5, match review, basic Simulation mode.

**Out:** login, XP, badges, bots, Casual, Ranked, Daily Bug, picking, attacks, variants, chests, boosters, live matches.

**Done when:** 30 students try it, and at least 10 finish all 5 levels and replay one to improve their score.

## 2. Stack

Only what `HANDOFF.md` lists. Nothing else gets added without asking.

| Part | Choice | Used in Phase 1 |
|---|---|---|
| Backend | Spring Boot, Java | Yes |
| Database | PostgreSQL | Yes, guests and attempts only |
| Frontend | React with TypeScript | Yes |
| Board and characters | SVG | Yes |
| Login | Spring Security | No, Phase 2 |
| Live matches | WebSockets | No, Phase 4 |

Details `HANDOFF.md` left open:

| Item | Choice | Why |
|---|---|---|
| Java version | 25 | LTS, already installed |
| Java build | Maven, through its wrapper | Spring Boot needs a build tool, and the wrapper needs no install |
| Frontend build | Vite | React with TypeScript needs a build tool, and this one needs little setup |
| Database access | Spring's own `JdbcClient` | Two tables do not need an ORM |
| Problem files | JSON | Spring Boot already reads it |
| Styling | Plain CSS | No library needed |
| Board layout | Our own code | Placing nodes in columns is a small function |
| Tests | JUnit, bundled with Spring Boot | Nothing to add |
| Deployment | Spring Boot serves the built frontend, and a `Dockerfile` builds both | One app to run and pay for, on any host |

## 3. Modules

```
backend/src/main/java/game/
  engine/     simulation and scoring. Plain Java: no Spring, database or web code
  search/     change one thing, rerun, compare. Used by the review and the bots. Plain Java
  problem/    loads and checks problem files
  play/       web endpoints, design validation, saving attempts
backend/src/main/resources/
  components.json    capacity, delay, cost, failure and allowed connections per component
  balance.json       score weights, star limits, review limits
  bots/              boards that the bots have built already, one file per case
  problems/solo/     one file per level, 01.json to 15.json so far
  problems/casual/   the cases of Casual, one file each
  problems/daily/    the puzzles of Daily Bug, one file each
  problems/sandbox.json  traffic, caps and events of Simulation mode
frontend/src/
  board/      SVG board and characters, tap to place, tap to connect, automatic layout
  replay/     plays the timeline the server returns
  screens/    level list, level, result and review, Casual, Simulation
  names.ts    app, chapter and level names shown to players
playtest/
  counts.sql  what the playtest is judged by
```

## 4. Engine

`run(design, problem, seed) -> score + timeline`

**Traffic** is flows per second, never single requests. Each flow has a kind: `read`, `write`, `static` or `slow task`.

**Each simulated second:**
1. Work out incoming traffic, including spikes and retries from the second before.
2. Push flows through the design, from Users to the last component.
3. Each component serves up to its capacity. Delay climbs as load nears capacity. Extra work waits, then times out as an error.
4. A server waiting on a slow component stays occupied, so its own capacity falls.
5. Part of the errors come back as retries in the next second.

Steps 4 and 5 create the knock-on effects `MVP.md` asks for.

**Output per component, per second:** load, delay, errors, waiting work, and state (idle, busy, struggling, down). **Overall:** goal result, p99 delay, uptime, cost.

**Always the same result:**
- The seed is stored in the problem, never made per run.
- Components are sorted into a fixed order first, so build order cannot change a score.
- Use `StrictMath`, no clock, no threads and no unordered collections.
- Scores are rounded to whole numbers, 0 to 100.

### Components

| Component | How it behaves | How it fails |
|---|---|---|
| App server | Handles all dynamic requests. Reads try the cache first, then a replica, then the database | Gets stuck waiting on slow components |
| Database | Takes all writes, and reads nobody else served | Slows sharply near capacity |
| Load balancer | Splits traffic across its healthy servers | Keeps sending to a dead server for a few seconds |
| Cache | Answers repeated reads. Starts empty and warms up | When full or restarted, reads fall back to the database |
| CDN | Serves static files close to users and passes on the rest | A miss still pays the full distance |
| Object storage | Holds static files, cheap and high capacity | Slow to respond without a CDN |
| Read replica | Serves reads, copies writes from the database | Falls behind under heavy writes and shows old data |
| Queue | Accepts slow tasks at once and holds them | Drops work when full |
| Worker | Takes tasks from the queue at its own pace | Too few workers, and the queue keeps growing |

Users connect to one entry point. Loops are not allowed. Allowed connections live in `components.json`.

### Score

A **good request** is answered without error, within the problem's delay limit, and not too out of date.

| Part | Weight | Rule |
|---|---|---|
| Goal | 60 | Share of good requests outside failure periods: 0 points at 50%, full points at the problem's target |
| Cost | 20 | Full points at the problem's `goodCost`, 0 at the budget. Multiplied by the goal share, so a cheap design that does nothing earns nothing |
| Failures | 20 | Share of good requests during the built-in failures |

Stars: 1 at 50, 2 at 70, 3 at 85. A level is finished at 1 star.

## 5. Data

**Problem file:** id, title, story, one-line goal, flows, hidden flows, delay limit, target, budget, `goodCost`, seed, failures, offered components, starting design, source link, lesson, what we simplified, and at least 2 reference designs that score well.

**PostgreSQL:**

| Table | Columns |
|---|---|
| `guest` | `id` (uuid), `created_at` |
| `attempt` | `id`, `guest_id`, `level_id`, `design` (jsonb), `score`, `stars`, `created_at` |

A guest is a random id in an HttpOnly cookie, with no personal data. Phase 2 links guests to accounts, so progress survives sign-up. These two tables also answer the "Done when" check.

**Endpoints:**

| Call | Does |
|---|---|
| `GET /api/levels` | Levels, with this guest's best stars |
| `GET /api/levels/{id}` | The problem, without hidden flows, failures or reference designs |
| `POST /api/levels/{id}/test` | Runs the known traffic only. Not saved |
| `POST /api/levels/{id}/submit` | Final test with hidden parts. Saves it, returns score and timeline |
| `GET /api/levels/{id}/attempts/{attempt}/review` | What could be better about what was submitted. The answer to submitting has the attempt's number, and only its own player can open it. Until Phase 5 the design came with the request |
| `GET /api/simulate` | What Simulation mode offers: components, traffic caps and events |
| `POST /api/simulate` | Runs a design, traffic and events. Size and traffic are capped, and nothing is saved |

The browser sends only a design. The server checks components, connections and budget, then calculates everything.

## 6. Match review

All of it comes from rerunning the engine:

- **Marks:** remove one component, reconnect its neighbours, rerun. Compared with the original, a drop of 10 or more is great and 0-9 is good. A gain of 1-9 is a mistake and 10 or more is a blunder.
- **Bottleneck:** the component that caused the most failed or late requests.
- **Best single change:** try every allowed change of one component (add, remove or swap) or one connection within budget, and show the best: "One read replica would have taken you from 71 to 88."
- **A stronger design:** repeat the best single change up to 5 times. If no single change helps, the review says so. Never call it "the ideal".
- **Read the real story:** the source link.

Opponent comparison waits for Phase 2, when opponents exist.

## 7. Levels

| # | Teaches | Starting point | Source to read first |
|---|---|---|---|
| 1 | App server and database | Empty board | Stack Overflow 2013 |
| 2 | Load balancer | One overloaded server | Stack Overflow 2016 |
| 3 | Cache | Database busy with repeated reads | Facebook, NSDI 2013 |
| 4 | CDN | Distant users, slow videos | Netflix Open Connect |
| 5 | Read replicas | Database drowning in varied reads | Figma (see question 4) |

Read the full source before writing each level. If it cannot be opened, say so and pick another. Use a made-up company and our own words.

## 8. Build steps

Each step runs and can be tried before the next one starts.

| # | Build | Tested by |
|---|---|---|
| 1 | Engine with app server, database and load balancer, plus scoring | JUnit: same input gives same score, build order does not matter, overload slows then fails, a dead server is survived with two, a slow database causes growing retries, no Spring imports in `engine/` or `search/` |
| 2 | Level 2 in the browser with plain shapes: load, test, submit, watch the replay. Guest and attempt tables | Endpoint tests: over-budget, unknown component, bad connection and a client-sent score are all rejected or ignored. Hidden parts never appear in a response |
| 3 | Tap to place, tap to connect, automatic layout | **On a real phone:** build Level 2 one-handed, with no dragging or zooming. Then on desktop |
| 4 | The other 6 components, then levels 1, 3, 4 and 5 | JUnit per component behaviour. For every problem file: required fields exist, reference designs score 85 or more, starting design scores under 50 |
| 5 | Match review | JUnit: the suggested change really gives the promised score, results fit the budget, a known bad component is marked down. A review takes under 1 second |
| 6 | Basic Simulation mode: set traffic, build anything, then kill a node, spike traffic or slow the database | JUnit: a failure added at second N leaves seconds before N unchanged. Try it on a phone |
| 7 | SVG characters in 4 states, colour and motion, matching the samples in `design/` exactly | Every screen checked on a small phone first. Real component names always visible |

Step 3's real-phone check passed on 2026-12-27: Level 2 was built, tested and submitted on an Android phone.

Step 5 was checked on 2026-12-27 in an emulated phone at 320 px and on desktop, not yet on a real phone. The slowest review of 325 designs for Level 5 took 131 ms.

Step 6 was checked on 2026-12-27 in an emulated phone at 320 px and on desktop, not yet on a real phone.

Step 7 follows two visual references: `design/visual-samples.html` and `design/visual-samples.pdf`. The owner wants the app to look exactly like them, with the Scale Rodeo name, the real component names, and Phase 1 controls and data only.

Step 7 was checked on 2026-12-27 in emulated phones at 320, 360 and 390 px, and on desktop: all five levels, their known scores, Simulation with all four states, and a board with all 17 components.

**Real-device smoke check, 2026-12-27:** the owner opened the Step 7 build on their real phone and confirmed it works.

In step 6, triggering a failure during a replay reruns the engine with that failure added at that second. The browser still calculates nothing.

**Release check, 2026-12-27:** the production build was played from a clean clone and from its container image, each with an empty database: Level 2 as a new guest through to the review, a reload, and Simulation. 30 submissions at once all succeeded, and progress survived a new container.

**Hosted on 2026-12-27** at commit `afc6ae9`. On the public address, Level 2, its review, progress after a reload and a database restart, and Simulation all work.

**Still open, put off by the owner on 2026-12-27:** run the 30-student test, count it with `playtest/counts.sql`, check "Done when", then stop.

## 9. Kept open for later phases

- `search/` becomes the bots in Phase 2.
- Attempts store the full design, so saved-design matches can use the same format in Phase 3.
- The engine takes any design and problem, so matches need no new simulation code.

## 10. Questions to approve

Each has a default that applies if you approve the plan as it is.

1. **Level 1 has only one sensible design.** With just an app server and a database, the "at least 2 good designs" rule cannot be met. *Default: Level 1 is the one exception.*
2. **Score details.** `MVP.md` gives the 60/20/20 weights but not how points are earned. *Default: the rules in section 4.*
3. **Solo limits.** `MVP.md` sets timers and test runs only for matches. *Default: no timer and unlimited test runs in Solo.*
4. **Level 5 source.** The current link is a third-party summary mostly about splitting databases. *Default: use [Figma's own post](https://www.figma.com/blog/how-figma-scaled-to-multiple-databases/), which covers adding read replicas and their limits.*
5. **Simulation mode login.** `MVP.md` says login is required, but Phase 1 has none. *Default: open to everyone now, login from Phase 2.* See question 1 in section 21.
6. **Design samples.** *Resolved: they are in `design/`, as a page and a PDF.*
7. **Hosting.** *Default: choose after step 6. It must be free or very cheap, and must not sleep when idle. Anything paid is asked about first.* Chosen on 2026-12-27: Railway's 30-day trial, online since 2026-12-27. That address is the Phase 1 demo. The full launch is planned on Render, see checkpoint 7.

# Phase 2

## 11. Scope

**In:** accounts and saved progress, profile, XP, badges, Solo levels 6-15, Casual against bots, Daily Bug.

**Out:** Ranked, rating, arenas, component picking, saved-design matches, chests, variants, boosters, friends, leaderboards, live matches.

**Done when:** a guest can play, sign up without losing progress, and get a bot at their level.

The engine, board, replay and review stay the only ones. No new library beyond Spring Security, and Spring Session JDBC in the account hardening pass.

## 12. Build order

Each checkpoint runs, passes its tests and is reported before the next one starts. Every screen is checked on a small phone first.

| # | Build | Accepted when |
|---|---|---|
| 1 | **Accounts and guest progress.** Sign up, in and out | A guest's stars, best scores and attempts are the same after signing up, reloading, and signing out and in. No attempt is moved, copied or claimed twice. Nobody sees another account's progress on the same browser. Playing without an account still works |
| 2 | **Profile, XP and badges.** Name, XP, player level, Solo completion and three Solo badges. Private to its owner. Public profiles and recent plays wait until there are other players to show them to | XP comes from saved attempts, so guest progress counts right after signing up and nothing can be earned twice. The same or fewer stars add nothing, one more star adds exactly its XP. Each badge appears once. Practice and Simulation earn nothing. Nobody can see another profile, checked on the server. Amounts and rules live in `balance.json`, names in `names.ts` |
| 3 | **Solo levels 6-10**, "Traffic spikes": queue and workers, rate limiter, durable buffering, controlling writes, fair queueing. Login from level 6 and for Simulation | The Phase 1 rules for every level: source read in full, at least 2 different designs at 85 or more, starting design under 50, nothing hidden is sent. New component behaviour has its own engine tests. The scores of levels 1-5 do not change |
| 4 | **Solo levels 11-15**, "Growing data": cache stampede, hot partitions, sharding, ID generation, live resharding | As checkpoint 3, and levels 1-10 do not change |
| 5 | **Casual against bots.** Own problems, never Solo levels. Read, build for 5 minutes with 2 test runs, final test, result and review with the opponent compared. Hidden skill score | A bot is `search/` with a limited number of tries, so there is no second engine. The same seed gives the same bot. Stronger bots score higher on average, and a player who wins gets stronger ones. The server keeps the time and the test runs. A score within 2 points goes to the cheaper design, and the same cost is a draw. The share of bot matches is recorded |
| 6 | **Daily Bug.** One broken design a day, about 60 seconds, one attempt, streak, shareable result. Needs login | Everyone gets the same puzzle on the same date. A second attempt is refused, also from two tabs at once. The streak is right across a missed day and midnight. The answer is never sent before the attempt. Each puzzle has a real source |
| Before 7 | **Account hardening.** Sign-ins kept in PostgreSQL with Spring Session JDBC, approved by the owner on 2026-12-27, and a limit on password guessing | A signed-in player stays signed in when the app restarts, and signing out still ends the session at once. Repeated wrong passwords are slowed down or refused, without locking the real owner out for long |
| 7 | **Phase check and launch on Render,** with the database on Neon, for $0 | "Done when" is played from start to end on the public address. Accounts and progress survive a new version and a database restart |

**The cost of checkpoint 7** was decided by the owner: $0, with no payment method anywhere. Render's own free database ends after 30 days, so the database is on Neon Free, which does not. See section 20.

## 13. Checkpoint 1: accounts

**Data:** one new table. The two old ones do not change.

| Table | Columns |
|---|---|
| `account` | `guest_id` (primary key, points to `guest`), `name` (unique, ignoring capitals), `password` (BCrypt hash), `created_at` |

An account owns one guest, and that guest's attempts are its progress. Signing up adds this one row, so attempts are never touched. The primary key lets one account claim a guest, even with many requests at once.

**Whose progress a request sees** is decided in one place, `play/Guests`: the account in the session, or else the guest in the cookie. A cookie for a guest that an account owns is ignored.

| Call | Does |
|---|---|
| `GET /api/account` | The name of whoever is signed in, or nothing |
| `POST /api/account/sign-up` | Makes an account and claims this browser's guest, or a new one, all or nothing |
| `POST /api/account/sign-in` | Starts a new session |
| `POST /api/account/sign-out` | Ends the session. The browser is a new guest again |

**Verified on 2026-12-27:** 107 backend tests against PostgreSQL, 12 of them for accounts through a real server. In emulated phones at 320, 360 and 390 px and on desktop: Level 2 as a guest, sign up, reload, sign out, sign in, then a second person on the same browser. Also with a copy of the local database from before accounts: a guest with 6 attempts at Level 2 signed up and kept best 91 and 3 stars, and all 159 old attempts were unchanged. Not yet tried on a real phone, and not online.

**Still open:**
- **A restart signs everyone out,** because sessions are kept in memory. Progress is safe, but whoever plays on without noticing plays as a new guest. *Fixed on 2026-12-27, see section 19.*
- **A forgotten password cannot be reset,** because no email address is asked for. The sign-up page says so.
- **Password guessing is not limited** beyond BCrypt being slow. *Fixed on 2026-12-27, see section 19.*

## 14. Checkpoint 2: profile, XP and badges

**Rules, set by the owner on 2026-12-27** and kept in `balance.json`:

- 10 XP for each star of a level's best result. A replay adds XP only when it adds a star.
- Player level 1 at the start, and one more every 50 XP.

| Badge | Earned by |
|---|---|
| First clear | 1 star or more on any Solo level |
| Three stars | 3 stars on any Solo level |
| Chapter 1 clear | 1 star or more on each of levels 1 to 5 |

**Data:** nothing new. XP, player level and badges are worked out from the saved attempts each time the profile is opened.

`GET /api/profile` gives the profile of whoever is signed in, and refuses guests. It takes no name or id, so there is no way to ask for someone else's.

**Verified on 2026-12-27:** 112 backend tests, the 5 new ones through a real server and PostgreSQL. In emulated phones at 320 and 390 px and on desktop: Level 5 as a guest for 82 points and 2 stars, sign up, and the profile shows 20 XP and First clear. After a better design for 91 points and 3 stars it shows 30 XP and Three stars as well, also after a reload. The same result again changes nothing, and a second person on the same browser starts at 0. Not yet tried on a real phone, and not online.

## 15. Checkpoint 3: Solo levels 6 to 10

**Chapter 2, "Traffic spikes".** Every level needs an account. All scores are from the final test, costs in brackets.

| Level | Teaches | Source, read in full | Start | References |
|---|---|---|---|---|
| 6. Slow tasks, slow clicks | Slow work goes to a queue, and the workers decide how fast it gets done | [Slack](https://slack.engineering/scaling-slacks-job-queue/) | 0 ($130) | 95 ($280), 93 ($320) |
| 7. One very loud customer | A limit per caller protects everyone else | [Stripe](https://stripe.com/blog/rate-limiters) | 1 ($200) | 90 ($215), 89 ($185) |
| 8. The queue is full | A buffer on disk survives a burst, but workers still have to empty it in time | [Slack](https://slack.engineering/scaling-slacks-job-queue/) | 46 ($280) | 100 ($320), 94 ($360) |
| 9. Famous shoes | Writes are let in at a pace the database can keep, and waiting is not losing | [Shopify, part 1](https://shopify.engineering/surviving-flashes-of-high-write-traffic-using-scriptable-load-balancers-part-i) | 26 ($200) | 98 ($190), 94 ($255) |
| 10. I was here first | Letting people in by arrival changes who gets served, not how many | [Shopify, part 2](https://shopify.engineering/surviving-flashes-of-high-write-traffic-using-scriptable-load-balancers-part-ii) | 33 ($190) | 100 ($210), 91 ($285) |

What each level leaves out of its source is in its JSON file, under `simplified`.

**New in the engine, for every mode:** a limit per caller, lines with a time limit, checkout queues that let in a fixed number each second, and a count of people let in out of turn. A level switches them on with `callers`, `maxWaitSeconds` and `fairWithinSeconds`. Levels 1 to 5 and Simulation give exactly the results they gave before.

**Access:** a level says `needsAccount`. The server refuses guests on every call for it, and on every call for Simulation, also when a replay is run again. The browser then shows a page with Sign in and Sign up, which lead back to the same level.

**Verified on 2026-12-27:** 142 backend tests against PostgreSQL. In emulated phones at 320 and 390 px and on desktop at 1280 px: all five levels from the start design to both references with an account, Levels 1 to 5 as a guest with the same scores as before, the locks, signing out in the middle of a level and of a Simulation, guest progress after signing up, XP and badges. Not yet tried on a real phone, and not online.

**Corrected on 2026-12-27, after comparing the app with `MVP.md`:**

| Was | Now |
|---|---|
| The homepage put a yellow Sign up button above the levels | A guest's yellow button is Play, straight into the next open level. Sign in is a plain link beside it. Sign up is offered on locked levels and on the sign-in page |
| The review could add a queue and a worker as one change | Every step changes one component or one connection. Level 6's start has no single better change, and the review says so |
| Waiting room and Fair queue looked like general components | They are two ways to run a checkout queue, Lottery queue and Ordered queue, only in Levels 9 and 10. Their ids are the same, so saved designs still work |
| No screen showed the delay of a component | Tapping one in a replay does |
| The goal on screen left out the time limit in Levels 6 and 8 to 10 | It is there, with "in turn" in Level 10 |
| Simulation said "Build anything" | "Build your own system", because it offers nine parts |

Checked with 144 backend tests and, in a browser at 320, 390 and 1280 px, from the homepage as a new guest to the review of Level 1, all ten levels with the same scores as before, the locks, accounts, profile and Simulation. The 159 saved attempts did not change.

**Still open:** a design being built is lost when the session ends, because it is only kept in the page. Submitted results are safe.

## 16. Checkpoint 4: Solo levels 11 to 15

**Chapter 3, "Growing data".** All five levels are finished. Every level needs an account. All scores are from the final test, costs in brackets.

| Level | Teaches | Source, read in full | Start | References | Best found without the lesson |
|---|---|---|---|---|---|
| 11. Everyone at once | When a popular item leaves the cache, one request should fetch it, not a thousand | [Facebook](https://www.usenix.org/conference/nsdi13/technical-sessions/presentation/nishtala) | 15 ($290) | 89 ($300), 96 ($370) | 76, without the lease cache |
| 12. The busiest channel | More databases do not help when one has most of the work | [Discord](https://discord.com/blog/how-discord-stores-trillions-of-messages) | 0 ($440) | 100 ($470), 89 ($580) | 0, with a fourth database |
| 13. Too much for one database | To share writes, each database has to own a part of the records | [Notion, 2021](https://www.notion.com/blog/sharding-postgres-at-notion) | 0 ($240) | 94 ($440), 97 ($400) | 75, without Sharding |
| 14. Two parcels, one number | Two databases that count for themselves hand out the same number | [Cockroach Labs, SERIAL](https://docs.cockroachlabs.com/docs/stable/serial) | 18 ($240) | 91 ($300), 92 ($360) | 32, without the ID generator |
| 15. Moving without closing | Copy, catch up, and only then switch | [Notion, 2023](https://www.notion.com/blog/the-great-re-shard) | 45 ($530) | 93 ($540), 93 ($500) | 75, without the checked switch |

What each level leaves out of its source is in its JSON file, under `simplified`.

**Level 14 has another source than `MVP.md` names.** Instagram's article answered every request with "403 Forbidden", so it was not read and not used. On 2026-12-27 the owner approved Cockroach Labs' documentation of `SERIAL` in its place, and that page was read in full.

**How Level 14 works.** In a level with `uniqueIds`, every database numbers its own writes 1, 2, 3 and so on. A write whose number is already on another record is refused and fails, so two databases that count for themselves save about as much as one. An ID generator puts its own number in front of its count, so 1-500 and 2-500 differ and nobody has to ask. This is a model for the game. CockroachDB makes its ids from the time and the number of the machine, and calls them very likely unique, not certain. The accounts and tables of the app itself have nothing to do with this.

**New in the engine, for every mode:** popular items that leave the cache on a fixed beat (`leavesEvery`), one query that answers everyone who asks for the same thing (`combines`), Sharding, which sends record number r to the database at r modulo their number, and records that move while the test runs (`move`). Where a level offers Sharding, several databases without it lose track of who has what. For Level 14, numbers that have to be unique (`uniqueIds`) and a part that hands them out. Levels 1 to 10 and Simulation give exactly the results they gave before.

**New parts:** Sharding and ID generator are in `MVP.md`. The ID generator is lent by Level 14 only. Lease cache, Data service, Early switch and Checked switch are not. They are a cache and three kinds of sharding with one difference each, offered only in the level that teaches them. Simulation still has nine parts.

**Verified on 2026-12-27:** 173 backend tests against PostgreSQL and the production build. Every second and every review of 36 runs on Levels 1 to 10 and Simulation, the same as before this checkpoint. In a browser, all four levels from the start design through both references to the review at 390 and 1280 px, the two fullest boards also at 320 px, all ten old levels with the same scores, the guest homepage, the lock on Level 12 and the way back to it after signing up, guest progress, profile and Simulation. Phones were emulated. Not yet tried on a real phone, and not online.

**Level 14, verified on 2026-12-27:** 188 backend tests against PostgreSQL and the production build. Every second and every review of 48 runs, all starts and references of the other fourteen levels and seven of Simulation, the same as before. In a browser at 320, 390 and 1280 px, from the start design through both references to the review. The list goes from 13 to 14 to 15, a guest cannot read, test or submit Level 14, and its three stars gave 30 XP once.

## 17. Checkpoint 5: Casual against bots

One player against one opponent, on the same case with the same budget, parts and seed. Guests can play, and nothing has to be cleared first.

**A match.** 30 seconds to read, 5 minutes to build with 2 test runs, then the final test. While building, the player sees the opponent's name and whether it is reading, building, testing or done, nothing more. After submitting come both scores, what decided it, the opponent's design to watch, and the usual review.

**Who wins.** The higher score. When the scores are 2 points apart or less, the cheaper design. For the same cost, a draw.

**Two cases so far,** in turns. They are not Solo levels. Costs in brackets.

| Case | Asks for | Source, read in full | Start | References |
|---|---|---|---|---|
| Everyone is back | 95% within 200 ms, for $540 | [Slack, Flannel](https://slack.engineering/flannel-an-application-level-edge-cache-to-make-slack-scale/) | 0 ($160) | 90 ($290) with a cache, 87 ($450) with three replicas |
| The pile from last night | 98% within 1 second, tasks within 25, for $560 | [GitHub, October 21 analysis](https://github.blog/2018-10-30-oct21-post-incident-analysis/) | 7 ($200) | 96 ($370) with an event stream, 93 ($410) with a queue |

What each case leaves out of its source is in its JSON file, under `simplified`.

**The bot** is the search and the engine that are already there. It starts from the same board, tries one or two changes at a time and keeps what scores better. It only searches with what a player may know, so the hidden part of the final test surprises both. The same seed gives the same design.

First it looks for one idea that clearly helps, by 10 points or more in its own test. How long it looks is its patience. After that it gets a few more tries for smaller gains. If it finds nothing, it hands in the cheapest board that is just as good. Average score in the final test over 60 fixed seeds:

| Hidden skill from | 0 | 200 | 400 | 600 | 800 |
|---|---|---|---|---|---|
| Patience, then more tries | 8, 0 | 20, 1 | 30, 3 | 40, 8 | 120, 40 |
| Everyone is back | 22 | 29 | 42 | 51 | 63 |
| The pile from last night | 52 | 65 | 75 | 85 | 94 |

**The first bot was too weak.** It is the one from skill 200, because everyone starts at 300. On the same 60 seeds, before and after the change on 2026-12-27:

| Against the first bot, of 60 matches | Everyone is back | The pile from last night |
|---|---|---|
| Untouched starting board wins | 23 → 1 | 2 → 0 |
| Untouched starting board draws | 12 → 15 | 0 → 2 |
| Small improvement wins | 50 → 36 | 46 → 43 |
| Average score of the bot | 11 → 29 | 57 → 65 |

The small improvement is a cache and one more server in the first case, and one more worker in the second. `BeginnerBotTest` checks that the untouched board wins at most 1 of 60 and the small improvement more than half.

**Hidden skill** starts at 300 and moves by 50 with a win or a loss, between 0 and 1000. It decides how many tries the next bot gets, and never leaves the server. All these numbers are in `balance.json`.

**The server keeps the match,** in one table, `casual_match`: case, seed, both designs and scores, when building starts and ends, tests left, outcome, and what it did to the skill. Each change is one statement that checks and writes together, so two tabs cannot get a third test or end a match twice. A player has one match at a time, Casual or Ranked, and starting again goes back to it. A match belongs to the guest id, so signing up keeps it.

**Coming back.** The browser keeps the board being built, for that match only, so closing the tab does not lose it. The clock runs on. If the time ran out while the player was away, Casual says so, with a link to the result, until the next match.

| Call | Does |
|---|---|
| `GET /api/casual` | The rules, the match this player is in, and the last one if its time ran out |
| `POST /api/casual` | Starts a match, or goes on with the open one |
| `GET /api/casual/{id}` | The match. The result only once it is over |
| `POST /api/casual/{id}/test` | One of the two practice runs |
| `POST /api/casual/{id}/submit` | The final test |
| `GET /api/casual/{id}/review` | What could be better about the design. Only once the match is over |

A match of someone else is "not found". Out of time is a loss, see `DECISIONS.md`.

**Rewards:** one badge, First Casual win. No XP and no chests.

**Share of matches against bots,** for the operator:

```sql
select mode, count(bot_tries)::float / count(*) from casual_match group by mode;
```

In Casual it is 1 until there are other opponents.

**Verified on 2026-12-27,** before the changes above: 219 backend tests against PostgreSQL and the production build. They cover a win, a loss and a draw, gaps of exactly 2 and 3 points, a deadline that passes, a third test, eight tests and eight submits at once, someone else's match, and the skill and badge counted once. Every second and every review of 48 runs on the Solo levels and Simulation, the same as before. In a browser, whole matches as a new guest at 320, 390 and 1280 px, with a reload while building, both cases, all three endings, the time running out, the opponent's design, and the badge in the profile after signing up. The guest homepage, Levels 1 and 14, accounts, profile and Simulation still work. Phones were emulated. Not yet tried on a real phone, and not online.

**Still open:**
- With two cases, a player who comes back knows the hidden part. More cases are only new JSON files.
- In "Everyone is back" the untouched board still draws 15 of 60 matches, when the first bot finds nothing either.

## 18. Checkpoint 6: Daily Bug

One broken board a day, the same for everyone. A signed-in player watches it break, picks one of three fixes, and submits once. Then come the score of every fix, a short explanation with the source, the streak, and a Copy result button. It is meant to take about 60 seconds, with no clock.

**The day** is the date in UTC on the server. The puzzles take turns by date, so December 27, 2026 has the first one, December 28 the second, and so on. The first request of a day writes its puzzle in the table `daily_puzzle`, so a new version with more puzzles does not change it. The screen says when the next one comes in the player's own time.

**The best fix** is the one with the highest score in the engine. It is not written in the file, and a puzzle with two equally good fixes is refused when the server starts.

**Three puzzles so far,** each a file in `problems/daily/`. All three sources were read in full. Scores in brackets, the best fix in bold.

| Puzzle | What is wrong | Fixes | Source |
|---|---|---|---|
| Two servers, then one | One of two servers stops, and the other cannot carry everything | cache (33), read replica (32), **third app server (99)** | [Google SRE book, Addressing Cascading Failures](https://sre.google/sre-book/addressing-cascading-failures/) |
| The day the cache was gone | The only cache stops, and the database gets all the reads | **second cache (99)**, read replica (49), third app server (40) | [Amazon, Caching challenges and strategies](https://aws.amazon.com/builders-library/caching-challenges-and-strategies/) |
| The line that only grows | More tasks come in than one worker can finish | event stream (48), **second worker (100)**, second app server (47) | [Amazon, Avoiding insurmountable queue backlogs](https://aws.amazon.com/builders-library/avoiding-insurmountable-queue-backlogs/) |

What each puzzle leaves out of its source is in its file, under `simplified`. Companies and numbers are made up.

**One try.** The table `daily_answer` has the account and the day as its key, so PostgreSQL refuses a second answer, also when two tabs send one at the same time. A wrong answer uses the try.

**Streak:** days solved in a row. A wrong answer or a missed day ends it. It still shows until the end of the day after the last one solved.

**Midnight:** the browser sends the day it was showing. If that day is over, nothing is saved and the player gets today's puzzle, with today's try still there. It sends the puzzle too, and one that is not today's is refused the same way.

| Call | Does |
|---|---|
| `GET /api/daily` | Today's puzzle, how it breaks, the fixes and the streak. The scores, the best fix, the explanation and the source only after answering |
| `POST /api/daily` | The one answer, with `day`, `puzzle` and `option` |

**Copied text** has the date, fixed or not, the streak and the address of the game. It names neither the puzzle nor the fix.

**Verified on 2026-12-27,** together with the Casual fixes in section 17: 240 backend tests against PostgreSQL and the production build. For Daily Bug they cover the same puzzle for everyone on a date, a wrong answer, a repeat, eight answers at once, a missed day, midnight, and nothing given away before the answer. The 48 runs on the Solo levels and Simulation are the same as before. In a browser at 320, 390 and 1280 px, from signing in to the copied text, with a wrong answer, a second try, two tabs, a missed day, and a tab left open past midnight UTC. For the last two, the clock of a test server was moved. Also when the browser refuses to copy. Level 1, accounts, profile, Simulation and a whole Casual match still work. Phones were emulated. Not yet tried on a real phone, and not online.

**Still open:**
- With three puzzles, each comes back every third day, and a player who remembers it knows the answer. More puzzles are only new JSON files.
- A new puzzle file changes whose turn it is from the next day on, so that day can get the same puzzle as the day before.
- Nobody has timed the 60 seconds with real players yet.

**Four fixes after an audit,** verified on 2026-12-28 with 248 backend tests against PostgreSQL and the production build in a browser: the puzzle of a day stays the same when puzzles are added, tested with a fourth one that exists only in the tests. On a phone on its side, the goal no longer covers the title and the stars, at 568×320 on all 15 levels. In Casual, the way out is "‹ Home" during a match and "‹ Casual", to the lobby, after it. Replays wait for Play on a device that asks for less motion. Phones were emulated.

## 19. Account hardening

**Sign-ins are kept in PostgreSQL,** with Spring Session JDBC, for 30 days. A restart or a new version signs nobody out. Signing out deletes the session, so its cookie stops working at once. Guests still get no session.

A session holds two plain texts, the guest id and the name. No password and no hash.

**Password guessing is slowed down.** After 5 wrong passwords for one name, that name has to wait 1 minute, also with the right password. Then there are 5 new tries.

- Capitals do not matter: `Asha` and `ASHA` share their tries, as they share their account.
- Trying again while waiting does not make the wait longer. The page says how many seconds are left, and the answer is `429` with `Retry-After`.
- A name without an account gets the same answers, so guessing does not show which names exist.
- The right password clears the count, and so do 15 minutes without a wrong one.
- Whoever is signed in already stays signed in.

**Data:** three new tables, added on the next start to a new or an existing database. The old ones do not change.

| Table | Holds |
|---|---|
| `spring_session`, `spring_session_attributes` | Sign-ins. The same as in Spring Session's own script. It removes expired ones itself |
| `sign_in_try` | `name` in small letters, `tries`, `ends_at` |

**Verified on 2026-12-27:** 246 backend tests against PostgreSQL and the production build. Then with the built app and a real browser, on throwaway databases:
- **Restart:** a guest with 3 stars at Level 2 signed up, the server was killed and started again, and the same cookie opened the same account, stars and Daily Bug. The same again after signing in.
- **Signing out:** the session was gone from the database, and the old cookie opened nothing.
- **Guessing:** 5 wrong passwords in different capitals, then the wait on screen. 56 more tries did not make it longer, and after 60 seconds the right password worked. Of 30 tries at once, 5 were checked and 25 refused.
- **Cookies:** both are `HttpOnly` and `SameSite=Lax`, and `Secure` behind HTTPS but not on plain local HTTP. HTTPS was a small proxy on this computer.
- **Existing data:** a copy of the local database started with the new tables and kept its 159 attempts, 70 guests and 1 match.

**Still open:**
- **HTTPS on Render.** The app only believes a proxy with a private address about HTTPS. Checkpoint 7 has to look for `Secure` on both cookies there.
- **Somebody can keep a name waiting** by guessing wrong every minute. The owner stays signed in where they already are, but cannot sign in on a new device meanwhile.
- **Only tries for one name are counted.** One common password on many names is not slowed down, and neither is signing up.
- Phones were emulated. Not yet tried on a real phone, and not online.

## 20. Checkpoint 7: launch

**Not deployed yet.** The owner put the launch off on 2026-12-28, built Phase 3 first, and asked for the launch later that day. It stopped at access: there is no Render service at `scale-rodeo.onrender.com`, and no sign-in to Render or Neon on this computer. The online checks at the end of this section wait for that.

| | Address | Commit it serves |
|---|---|---|
| **Phase 1 demo,** Railway | https://scale-rodeo-production.up.railway.app | `afc6ae9`, by Railway's own record of its only deployment, on 2026-12-27. Railway shows it as `5604e6e`, its id before some commit messages were reworded on 2026-12-29. It has no accounts, Casual, Daily Bug or Ranked. Left as it is, with its data |
| **Full game,** Render | none yet | none yet. To deploy: the commit the owner hands over. Rehearsed with `68fb90f`, and on 2026-12-30 with the work of sections 36 and 38 |

Render Free runs the `Dockerfile`, and Neon Free has the database, both in Singapore. The steps, limits and settings are in `README.md`.

**Verified here on 2026-12-28,** with the image from the `Dockerfile`, held to the 0.1 processor and 512 MB of Render Free:
- **Starting** takes about 30 seconds, and took 108 before the `Dockerfile` was changed for it. It uses about 125 MB.
- **Playing:** most answers take under 2 seconds. The slowest, submitting Level 12, takes 3 to 4.
- **The connection to Neon:** the image accepts the certificate of Neon in Singapore, and refuses one that nobody signed and a database without TLS. No account was needed for that, so signing in to a real Neon database has not been tried.
- **A new version:** behind HTTPS on this computer, a guest got 3 stars at Level 2, signed up and solved Daily Bug. In a new container, the same cookie opened the same account, stars and streak. Both cookies were `Secure`.
- 246 backend tests against PostgreSQL.

**Rehearsed again here on 2026-12-28,** with `68fb90f`, the finished Phase 3 build. Same limits, behind HTTPS on this computer, with a throwaway PostgreSQL 18 in place of Neon. None of this counts as an online check:
- **Old data:** a database filled by the demo's version, `afc6ae9`, was opened by the new one. Its guest and attempts stayed identical, and the guest had the same stars.
- **"Done when" of section 11:** a guest got stars at Levels 1 to 5, won Casual against a bot and signed up with nothing lost. Then Level 6, Daily Bug, signing out and in, and a wrong password.
- **Ranked and the Supply Crate:** one Arena 1 match with the real clock, 800 to 830 against a bot rated 775. The first win gave the crate, it opened to Big Cache, and it came along when the guest signed up.
- **Cookies:** both `Secure` and `HttpOnly`.
- **A new version, then a database restart:** the same cookie opened the same account, stars, streak, rating, matches and open crate.
- **Starting** took 43 to 46 seconds, up from 30. This is a new container, not a visit after 15 idle minutes on Render.
- **Mobile:** the guest, sign-up, Casual and Daily Bug screens in Chrome at 390x844 with emulated touch, without page errors. Not a real phone.
- **Slow, but not in the way of the launch:** finding a bot takes about 1 second in Arena 1, 3 to 17 in Arenas 2 and 3 at ratings from 950 to 1100, and 16 to 46 at 1400. The page says "Finding an opponent" and the match clock starts after it. Ratings of 1300 and 1600 were not reached before the timing run was stopped.

**Rehearsed a third time on 2026-12-30,** with the finished Phase 4 build. A bot is found in under a second now. See section 36. **And a fourth time that day,** with the Phase 5 build, see section 38.

**Still to do online,** once the game is on Render:
- [ ] The first visit after 15 idle minutes, with the time it takes
- [ ] `Secure` on both cookies
- [ ] The same sign-in, stars and Daily Bug streak after a new deploy
- [ ] "Done when" in section 11, from start to end
- [ ] One Ranked match and the Supply Crate
- [ ] A real phone, by the owner

The 30-student playtest of Phase 1 is separate, and still pending.

## 21. Phase 2 questions

Each has a default that applies unless the owner says otherwise.

1. **Simulation login.** `MVP.md` asks for it. *Resolved in checkpoint 3: it needs an account, like level 6 and up.*
2. **Signing in to an existing account with guest progress in the browser.** *Default: the two stay apart, because on a shared computer the guest may be someone else. The guest progress is there again after signing out.*
3. **Casual gives chests** in `MVP.md`, but chests are Phase 3. *Default: Casual gives nothing but badges until then.* Resolved in Phase 3: the first win also earns the Supply Crate, section 27.
4. **Which badges, and how much XP.** *Resolved on 2026-12-27: the rules in section 14.* Badges from other modes come with those modes.

# Phase 3

Started on 2026-12-28, before the Phase 2 launch and the Phase 1 playtest, which the owner put off.

## 22. Scope and build order

Everything `MVP.md` lists for Phase 3, one checkpoint at a time. Each runs and passes its tests before the next.

1. [x] **One Ranked match in Arena 1,** from start to end, with a rating. Section 23.
2. [x] **Two more Ranked cases for Arena 1,** taking turns with the first. Section 24.
3. [x] **Ranked bots that fit their rating.** Section 25.
4. [x] **Arenas 2 and 3,** with their own cases, component picking from Arena 3, and leaving an arena only 50 points below its line. Section 26.
5. [x] **Supply Crate and Big Cache.** Section 27.
6. [x] **Friends, challenge links and leaderboards,** and the rating in the profile. Built before checkpoint 5. Section 28.
7. [x] **The 55% fairness check and the phase check.** 51.0%, section 27.

*Done when:* ranked works with few players online, and the 55% fairness check passes.

**Phase 3 is complete, 2026-12-28.** With nobody else online a Ranked match gets a bot of the player's rating, and otherwise a design another player submitted, in all three arenas. The fairness check passed with 51.0%. **Not part of this, and still pending:** the 30-student playtest of Phase 1, which the owner deferred as a follow-up, and the launch of Phase 2. Phase 4 has not been started and waits for the owner.

## 23. Checkpoint 1: one Ranked match in Arena 1

It is the Casual match, with the same screens, clock, table and final test. Only this is different:

- **Who can play:** an account with a star at Solo Level 5.
- **Time:** 30 seconds to read, 3 minutes to build, 2 test runs.
- **Opponent:** a design another player submitted in Ranked for the same case, from someone within 100 points, closest first, and never the same one twice. If there is none, a bot within 25 points of the player. Live opponents come in Phase 4.
- **Rating:** starts at 800. The result shows it before and after.

**The rating change** is Elo. Against an equal opponent:

| | First 5 matches | After that |
|---|---|---|
| Win | +32 | +16 |
| Loss | −24 | −12 |

A loss costs three quarters of what Elo says, because `MVP.md` makes it cost less than a win in Arenas 1 to 3. Beating a stronger opponent gives more. The rating never goes below 0. Against a saved design, only the player's own rating moves. The numbers are in `balance.json`, under `ranked`.

**Counted once.** The rating is 800 plus the changes saved with the player's matches. The change is written in the same statement that ends the match, and that statement only works while the match is open. A second submit is refused and the page then loads the result that is there.

**The case.** It asks for 95% within 250 ms, for $420.

| Case | Source, read in full | Start | References |
|---|---|---|---|
| Everyone looks it up | [Wikimedia's CDN up to 2018](https://diff.wikimedia.org/2020/10/14/wikimedias-cdn/) | 3 ($200) | 99 ($260) with a CDN, 97 ($260) with object storage and a third server |

The first bot scores 72.5 on average over 60 fixed seeds. The untouched board wins none of the 60 matches, and adding a CDN wins 47.

**Calls** are the ones in section 17, with `/api/ranked` for `/api/casual`. Without an account the answer is 401, and without the star at Level 5 starting a match is 409.

**Verified on 2026-12-28:** 269 backend tests against PostgreSQL and the production build. In a browser at 390x844, 480x320 and 1280x800:
- Phase 2: a guest got 3 stars at Level 2, signed up, still had them after a reload, and finished a Casual match against the first bot.
- Ranked is closed to a guest, and to an account without the star at Level 5.
- A match against a bot, left and resumed, with a test run and the rating change on the result.
- The answer to the submit was cut off, the design was sent three more times and the page was reloaded. The rating changed once.
- A second account met the first one's saved design and lost points. The first one's rating stayed the same.
- At 390x844 and 1280x800, a match whose time ran out counted as one loss.

Phones were emulated. A copy of the saved local data kept every attempt, guest and match after the new columns were added.

**Still open:**
- From 900 points a player still played Arena 1. Section 26 changed that.
- Stronger bots were barely better on this case. Section 25 changed that.
- The 55% fairness check came with checkpoint 5, section 27.

## 24. Checkpoint 2: three cases in Arena 1

Each case has one weak spot, and each a different one. All offer the same six parts and one database. Costs in brackets.

| Case | Weak spot | Asks for | Source, read in full | Start | References |
|---|---|---|---|---|---|
| Everyone looks it up | The servers hand out the same files again and again | 95% within 250 ms, for $420 | Section 23 | 3 ($200) | 99 ($260), 97 ($260) |
| Adding it all up again | The database answers the same question again and again | 95% within 250 ms, for $340 | [Stack Overflow, app caching](https://nickcraver.com/blog/2019/08/06/stack-overflow-how-we-do-app-caching/) | 4 ($240) | 95 ($300) with two caches and one server less, 92 ($250) with one cache and one server less |
| More players than planned | Too few servers, and nothing is asked for twice | 95% within 300 ms, for $340 | [Google Cloud, Pokémon GO](https://cloud.google.com/blog/products/containers-kubernetes/bringing-pokemon-go-to-life-on-google-cloud) | 2 ($240) | 94 ($300) with object storage and one more server, 91 ($320) with two more servers |

What each leaves out of its source is in its JSON file, under `simplified`. The references score at least 85 with each of 50 seeds.

**No build wins them all.** `CasesTest` tries 84 builds, every mix of 1 to 7 servers, up to two caches, a CDN and object storage. None fits the budgets and meets the goal of all three cases. In the first draft one did, for $310. The tighter budgets and the heavier traffic of the third case ended that. The answers to the third case still meet the goal of the first, but for more money and a lower score than a CDN.

**Taking turns.** A player gets a case they have not had yet, in the order of the files, and then the one from longest ago. So no case comes twice in a row, also for someone who played when there was only one. Casual uses the same rule. The case is saved with the match, so coming back keeps it. A saved design is only used for the case it was built for, and without one it is a bot.

**Bots at this checkpoint,** before section 25 changed them. Average score in the final test over 60 fixed seeds, with how many met the goal:

| Player's rating, about | Under 700 | 700 to 899 | 900 to 1099 | 1100 to 1299 | From 1300 |
|---|---|---|---|---|---|
| Everyone looks it up | 61 (23) | 73 (30) | 74 (26) | 76 (27) | 76 (34) |
| Adding it all up again | 55 (36) | 89 (59) | 91 (60) | 91 (60) | 91 (60) |
| More players than planned | 36 (10) | 44 (12) | 53 (19) | 60 (26) | 91 (54) |

Against the bot a new player meets, the untouched board wins none of the 60 matches on any case. The first reference wins 47, 46 and 52.

**Labels.** On a narrow phone and on a phone on its side, the drawing on a part button is smaller, so the longest word fits. This also fixed the trays with five parts, in Levels 4 and 9 and in Casual.

**Verified on 2026-12-28:** 274 backend tests against PostgreSQL and the production build. In a browser at 480x320 and 390x844:
- One player got the three cases in turn and then the first again, and met the goal of each with a design built by hand.
- A match left for the homepage, opened again and reloaded kept its case.
- The first match, with nothing saved, was against a bot. A second player met saved designs on the first two cases, each from the same case, and the saved player's rating stayed the same.
- The answer to a submit was cut off, the design was sent three more times and the page was reloaded. The rating changed once.
- Neither the match nor a test run sent anything hidden before the final test.
- All names fit on their buttons, in Ranked, Casual, Simulation and eight Solo levels. Also at 320x568 and 568x320.

Phones were emulated.

**Still open:**
- The bots were too weak on the third case and too alike on the first. Section 25 is about that.
- After three matches a player knows the hidden parts again. More cases are only new JSON files.

## 25. Checkpoint 3: Ranked bots that fit their rating

**How a rating becomes a bot.** The bot's rating is the player's, up to 25 points higher or lower, and it picks one row of a table. A bot looks at ideas until one adds 10 points or more, at most as many as its patience, and then at some more tries.

| Bot's rating | Under 700 | 700 to 899 | 900 to 1099 | 1100 to 1299 | From 1300 |
|---|---|---|---|---|---|
| Patience, tries before | 8, 0 | 20, 1 | 30, 3 | 40, 8 | 120, 40 |
| Patience, tries now | 8, 0 | 20, 8 | 30, 15 | 40, 25 | 120, 40 |
| With the same score it keeps | the cheaper design | the cheaper design | the faster design | the faster design | the faster design |

At exactly 800 the bot has 775 to 825 points, so it is always the second row. **That row gave the 12 of 60 on "More players than planned".**

**Before and after.** Matches of 60 in which the bot met the goal in the final test, then its median score. Same 60 seeds, player's rating in the top row.

| Case | | 600 | **800** | 1000 | 1200 | 1400 |
|---|---|---|---|---|---|---|
| Everyone looks it up | Before | 23, 69 | **30, 87** | 26, 86 | 27, 87 | 34, 89 |
| | After | 23, 69 | **27, 87** | 52, 90 | 54, 90 | 59, 90 |
| Adding it all up again | Before | 36, 86 | **59, 90** | 60, 90 | 60, 91 | 60, 91.5 |
| | After | 36, 86 | **59, 91** | 60, 92 | 60, 92 | 60, 92 |
| More players than planned | Before | 10, 29 | **12, 35** | 19, 44 | 26, 57 | 54, 95 |
| | After | 10, 29 | **26, 57** | 35, 84 | 38, 94 | 53, 94.5 |

The same with 60 other seeds, which were not used to find the cause:

| Case | | 600 | **800** | 1000 | 1200 | 1400 |
|---|---|---|---|---|---|---|
| Everyone looks it up | Before | 17, 50 | **25, 86.5** | 24, 86 | 23, 86 | 28, 86.5 |
| | After | 17, 50 | **23, 86** | 46, 90 | 50, 90 | 56, 90 |
| Adding it all up again | Before | 49, 88 | **58, 88** | 59, 88 | 59, 88 | 59, 91 |
| | After | 49, 88 | **58, 88** | 60, 89 | 60, 90.5 | 60, 91 |
| More players than planned | Before | 14, 32.5 | **17, 38.5** | 20, 42 | 34, 85.5 | 53, 94.5 |
| | After | 14, 32.5 | **34, 85.5** | 43, 93 | 50, 94 | 54, 95 |

**What was wrong:**
- **More players than planned: it stopped too early.** The first idea that added 10 points counted as the find, and then it had one try left. In 45 of 60 matches at 800 it stopped while its own visible test still missed the goal. More tries fix that.
- **Everyone looks it up: it wasted its tries, and they did harm.** The visible test reaches 99 or more after 3 to 7 ideas on average. After that a bot could only save money, so it sold the servers that the hidden rush needs. Two servers with object storage score 100 in the visible test and 48 in the final one. From 900 points a bot now keeps the faster design instead, and speed is something the visible test shows.
- **Adding it all up again: it is at the ceiling.** From 700 points nearly every bot finds the cache, after about 8 ideas, and the visible test then has nothing left to improve. At 1400, 69% of the ideas come after the best one, and it was 74%. They cost nothing and change nothing. What is missing is a second cache against the hidden restart, and a bot cannot know about that.

**Fairness of the search.** A bot still builds with the visible traffic only. The final test only grades what it built. Casual has its own table and rule, and its bots are unchanged.

**Against the bot a new player meets,** the first reference now wins 55, 47 and 41 of 60, in the order of the table. The untouched board wins none.

**Verified on 2026-12-28:** 275 backend tests against PostgreSQL. A test checks that a higher rating gives a higher average score on every case, and never a smaller search. No screen changed, so there was no browser check.

**Still open:**
- On "Everyone looks it up" the bot at 800 is not better than before, 27 instead of 30, and the step to 900 is steep, 27 to 52. Keeping the faster design at 800 too gave 50, but then the bot at 1000 scored lower on average than the one at 800.
- On "Adding it all up again" bots from 700 points are nearly alike.
- At 1200 a bot still misses the goal of "More players than planned" in 22 of 60 matches.
- The 55% check, equal bots with and without a full collection, came with checkpoint 5, section 27.

## 26. Checkpoint 4: Arenas 2 and 3

| Arena | Opens at | Left at | Build | Parts |
|---|---|---|---|---|
| 1 | 0 | never | 3 minutes | 6, all given |
| 2 | 900 | 850 | 5 minutes | 9, all given |
| 3 | 1050 | 1000 | 7 minutes | 12: app server, database and 4 picks out of 10 |

**Up and down.** Reaching a line opens the arena for the next match. Someone in Arena 2 stays there with 851 and drops with 850, and then needs 900 again. The match keeps the arena it was played in, and the result says when the next one is somewhere else. Matches from before this checkpoint count as Arena 1.

**The cases.** Both ask for 95% within 300 ms, for at most $500. The sources were read in full.

| Arena | Case | Source | Start | References, over 50 seeds |
|---|---|---|---|---|
| 2 | Seen by everyone, later | [Flickr, 2008](https://code.flickr.net/2008/09/26/flickr-engineers-do-it-offline/) | The front of a photo site, nothing for slow tasks. 0 | Queue, 3 workers and a cache, $420: 95 to 99. With a read replica instead, $440: 97 |
| 3 | Every word, forever | [Discord, 2017](https://discord.com/blog/how-discord-stores-billions-of-messages) | Empty board | API gateway, 5 servers, 2 NoSQL databases, $410: 98 to 99. Rate limiter, load balancer, 5 servers, cache, 1 database, $385: 99 |

**Two new parts,** which `MVP.md` lists for Arena 3. They are data for the same engine:
- **NoSQL database:** several of them share all the work, writes too. Each read counts as two.
- **API gateway:** a rate limiter that also notices when a server is down.

**Picking** comes after reading and takes 30 seconds. Every tap is saved, so a reload keeps the picks and the clock. When the time is up, missing picks are drawn at random, the same after every reload. From then on only the picks and the two free parts can be built, tested or submitted. The opponent's picks are not in any answer before the result.

**The call:** `POST /api/ranked/{id}/pick` with `{"picks": [...]}`. Too many, twice the same or not on offer is 422. Before or after picking it is 409.

**Bots** get the same 4 picks, budget and visible traffic, and choose their picks before they build. The two new arenas have bots of their own, because the search from Arena 1 found almost nothing here: a queue and its worker cannot be added one at a time, and a half-built system scores 0 however much it helps. These bots may add such a pair as one idea, and with equal scores they prefer the design that answers more requests. Arena 1 and Casual bots score exactly as before.

Median score of the bot, then its matches with the goal met, out of 60:

| Rating | Arena 2 | | Rating | Arena 3 |
|---|---|---|---|---|
| 860 | 48.5, 3 | | 1010 | 60.5, 11 |
| 900 | 63.5, 3 | | 1050 | 70, 12 |
| 1100 | 85.5, 9 | | 1200 | 73, 19 |
| 1300 | 90, 13 | | 1400 | 75, 23 |

**Verified on 2026-12-28:** 301 backend tests against PostgreSQL in one clean run, and the production build. In a browser:
- **At 390x844, 320x568, 480x320 and 1280x800:** the lines 899, 900, 1049 and 1050 in the lobby, both cases built by hand to 95 or more, a reload while picking and while building, the result that opens Arena 2 and the one that drops to Arena 1, and a saved opponent in both arenas. A bot came where nobody had played yet.
- **At 390x844** reading, picking and building also followed each other on the real clock.
- **The pick screen** also at 360x740 and 844x390.

Phones were emulated. A copy of the saved local data kept every account, attempt, guest and match after the new columns were added.

**Still open:**
- Arena 2 has one case, so it comes every time. A second one makes them take turns without a code change. Arena 3 got its second one in checkpoint 5.
- For a player who hands in the untouched Arena 2 board, the review cannot suggest a queue, because it tries one part at a time.
- The 55% fairness check came with checkpoint 5, section 27.

## 27. Checkpoint 5: Supply Crate and Big Cache

The owner approved the scope on 2026-12-28. Later that day the owner also changed the build order: **the 30-student playtest is deferred as a follow-up. It is no longer needed before this checkpoint or before closing Phase 3. It is still pending,** with the same "Done when" as in section 1. The Phase 1 demo had 3 guests by then, and none had finished all five levels.

**Scope:**
- **Supply Crate** is the only chest. A player's first completed win in Casual or Ranked earns one, once per player, opened from the result screen. It unlocks Big Cache. A Casual guest can earn it and keeps it after signing up. Losses and draws earn nothing.
- **Only wins completed after the reward goes live count.** Existing players earn the crate with their next such win. Earlier wins earn nothing.
- **Big Cache** is the only variant. It holds more and costs more. In Arena 3, a player who owns it can choose it when picking Cache, in the pick screen that is already there. Basic Cache stays available to everyone.
- **One new Arena 3 case,** from a real source, with more for the active cache to hold than Basic Cache has room for.
- **The match review** keeps its links to the real sources.

**Approved change from `MVP.md`,** which lists more for Phase 3:

| `MVP.md` | Here |
|---|---|
| Chests come from wins in Casual and Ranked | One crate, for the first win only. Repeat drops are deferred |
| Five kinds of chest, 4 slots and opening times | One kind, opened at once. Rarity tiers, slots and timers are deferred |
| Chests contain variants, boosters and story cards | Big Cache only. Boosters and story cards are deferred |
| Cache variants: Big, Local, Write-back | Big only. Local Cache and Write-back Cache are deferred |

**How it works:**
- **Earning** happens in the statement that ends the match, and the table `supply_crate` has one row for each player. A repeated submit, a refresh or a second tab cannot earn another. Nothing looks at older matches, so a win from before the table was there never counts.
- **Opening** is `POST /api/{casual or ranked}/{id}/crate`. A second time shows the same again. Whoever leaves without opening it finds a link to it in the lobby.
- **A won challenge earns no crate,** like it earns no badge, or two friends could hand it to each other.
- **Picking:** `"big-cache"` in place of `"cache"` in the picks. Without an opened crate that is 422 `not_owned`, and both kinds at once are 422 `bad_picks`. Only the kind that was picked can be built.
- **Bots** in matches use Basic Cache. A saved design with Big Cache can be anyone's opponent. The picks stay secret until the end.

| | Room for | Requests a second | Cost |
|---|---|---|---|
| Cache | 10,000 items | 10,000 | $50 |
| Big Cache | 40,000 items | 10,000 | $140 |

**The new case, "Five days of logs"** (`ranked-6`), is based on [How we scaled Grafana Cloud Logs' memcached cluster to 50TB and improved reliability](https://grafana.com/blog/how-we-scaled-grafana-cloud-logs-memcached-cluster-to-50tb-and-improved-reliability), read in full. Grafana's caches were too small for the chunks people asked for. 4 of 5 reads are for one of 25,000 blocks. It takes turns with "Every word, forever", where 4,000 popular items fit in either cache. What we simplified is in the case file.

Scores over 50 seeds, with the hidden parts:

| Case | Design | Cost | Score |
|---|---|---|---|
| Five days of logs | Load balancer, 3 servers, **Big Cache**, database | $380 | 96 to 98 |
| | The same with **Basic Cache** | $290 | 14 to 48 |
| | Load balancer, 3 servers, Basic Cache, database, 2 replicas | $430 | 86 to 88 |
| | Load balancer, 3 servers, database, 2 replicas, no cache | $380 | 96 to 98 |
| Every word, forever | Rate limiter, load balancer, 5 servers, **Basic Cache**, database | $385 | 99 |
| | The same with **Big Cache** | $475 | 84 |

So Big Cache is a second way to the best score there, and not the only one.

**Fairness check on 2026-12-28,** `FairnessTest` with 200 seeds. It ran on all four bot strengths of Arena 3. Both bots plan two whole matches and hand in the plan that does better in practice. Without Big Cache both plans have Basic Cache on offer. With it, the second plan has Big Cache instead. They have the same strength, thinking time, budget and traffic. Each match is played again with the sides swapped. The rate is that of the bot that owns Big Cache, (wins + 0.5 × draws) / total.

| Workload | Matches | Wins | Losses | Draws | Rate |
|---|---|---|---|---|---|
| Every word, forever | 1,600 | 725 | 816 | 59 | 47.2% |
| Five days of logs | 1,600 | 841 | 687 | 72 | 54.8% |
| **Overall** | **3,200** | **1,566** | **1,503** | **131** | **51.0%** |

- **It passes,** with at most 55%. Only then did Big Cache go into Ranked.
- **Rebalanced before that.** At $110 a first check with 50 seeds gave 51.7% overall, but 56.0% on the new case, and the best design with Big Cache was always $30 cheaper than the best one without. At $140 both cost the same.
- **The advantage is all on the new case,** where it is just inside the line. For the bots from 1050 it was 55.9% there: 217 wins, 170 losses, 13 draws. Matches alternate between the two cases.
- **The bot does use it:** in 344 of 1,600 designs on the new case and 27 of 1,600 on the other. The 47.2% there is what planning with the wrong cache costs. A player who knows better loses nothing.
- **A stricter bot,** with the Big Cache plan on top of the two others, thinks longer and still stays below: 1,615 wins, 1,465 losses, 120 draws, 52.3% overall, 49.0% and 55.7% by case.
- **Bots are not players.** Real matches may look different, so look at this again once people have played it.

To run it again: `.\mvnw.cmd test "-Dtest=FairnessTest" "-Dfairness.seeds=200"` in `backend`. The normal tests run it with 25 seeds.

**Bots on the new case,** without a change to them. Median score, then matches with the goal met, out of 60:

| Rating | Every word, forever | Five days of logs |
|---|---|---|
| 1010 | 60.5, 11 | 4, 10 |
| 1050 | 70, 12 | 28.5, 14 |
| 1200 | 73, 19 | 46, 18 |
| 1400 | 75, 23 | 63.5, 24 |

They meet the goal about as often in both. When they miss it here they score far less, because a small system fails most of the reads.

**Accepted:**
- [x] A win grants the crate exactly once, also after a refresh or a retry. A win from before the reward went live grants none.
- [x] A guest who signs up keeps the reward.
- [x] Both players in Arena 3 see the same component types.
- [x] The server checks that the player owns the variant and that the design fits the budget.
- [x] The choice of variant survives a reload.
- [x] Big Cache measurably improves the score on the new case, and Basic Cache scores better on a workload where its lower cost matters.
- [x] Before Big Cache is enabled in Ranked, equal bots with and without it play both workloads with the same seeds, then swap sides. Wins, losses and draws are reported for each workload and overall.
- [x] The overall rate of the bot that owns Big Cache is at most 55%. The rate is (wins + 0.5 × draws) / total matches, so a draw is half a win. Above 55%, rebalance and run it again.

**Verified on 2026-12-28:** 341 backend tests against PostgreSQL in one run after a clean compile, 19 of them new, without a failure, and the production build. In a browser at 390x844, 320x568, 480x320 and 1280x800:
- A guest won a Casual match, reloaded with the crate still closed, went to the lobby and back, opened it, reloaded again and signed up. The account had the crate.
- In Arena 3 that player chose Big Cache, reloaded, went back to Basic and reloaded, chose Big again, built and tested with it, reloaded while building, and submitted. The review linked to Grafana's article.
- A second player without it saw the same ten parts and no choice, the server refused Big Cache, and the opponent's Big Cache was only shown at the end.

Phones were emulated. The wins were real submits in the page, against an opponent whose score the script had lowered. A copy of the saved local data kept every account, attempt, guest and match, and nobody was given a crate for an old win.

## 28. Checkpoint 6: friends, challenges and leaderboards

The owner asked for it on 2026-12-28, with a small feature set, while checkpoint 5 still waited for the playtest.

- **Friends:** added by name, and the other one has to say yes. Either can end it.
- **Profile:** rating, arena, player level, college, badges and the last 10 matches. Public, unless its owner makes it private. Then only friends can open it.
- **Leaderboards:** everyone, friends, and one college. The best 50, and always the player's own place. Only players with a finished Ranked match are on them, so bots never are. A private player is only on the one of their friends.
- **College:** chosen from a list and not checked. The 68 names are the centrally funded institutes in a [notice of the Indian Institute of Science from 2022](https://iisc.ac.in/wp-content/uploads/2022/02/CFTI-list-Feb2022.pdf). A new one is a new line in `colleges.json`.

**A challenge** is a finished Casual match that someone else plays: the same case, the same seed, and that player's design as the opponent. Both players do not have to be there at the same time, because live matches are Phase 4. It can go out as a link, which guests can use too, or straight to a friend's list. It is unrated: no rating, no hidden skill, no badge. Everyone can take one up once. Whoever sent it sees how it went.

| Call | Does |
|---|---|
| `GET /api/friends` | Friends, requests and challenges |
| `POST /api/friends` | Asks a player, or says yes, with `{"name": ...}` |
| `POST /api/friends/remove` | Ends it, says no, or takes a request back |
| `GET /api/players/{name}` | Someone's profile, as far as they allow it |
| `POST /api/profile` | `hidden` and `college` |
| `GET /api/leaderboard/{global, friends or college}` | One leaderboard |
| `GET` and `POST /api/challenge/{match}` | What the link shows, and taking it up |
| `POST /api/challenge/{match}/send` | Sends it to a friend |

All but the link itself need an account.

**Data:** `hidden` and `college` in `account`, and two new tables, `friend` and `challenge`. Saved matches do not change.

**Verified on 2026-12-28:** 322 backend tests against PostgreSQL in one clean run, 21 of them new, and the production build. In a browser at 390x844, 320x568, 480x320 and 1280x800:
- A guest played Casual, copied the link and signed up. A second player opened it, got the same case and seed, and could take it up only once.
- Asking, saying yes, sending a challenge to a friend's list, and ending the friendship.
- The three leaderboards, the college after a reload, and a profile that is closed to others once it is private.
- Arenas 2 and 3 once more at 390x844 and 1280x800: up and down, picking, reloads, a bot and saved designs.

Phones were emulated. A copy of the saved local data kept every account, attempt, guest and match with the new columns and tables.

**Still open:**
- Colleges that are not centrally funded are missing from the list. Which ones to add is for the owner to say.
- A player cannot block someone who keeps asking.
- A challenge needs a finished Casual match, so there is no invitation from the friends list alone.

# Phase 4

Started on 2026-12-29, asked for by the owner. Commits and pushes wait for a separate request.

## 29. Scope and build order

*Done when:* two people on different devices can finish a match, including one losing connection.

1. [x] **Two real players through one match,** in Casual and Ranked, with the search for an opponent and 30 seconds to come back. Section 30.
2. [x] **Quick-fire** when a live or bot match is within 2 points.
3. [x] **Arena 4 and the attack phase.**
4. [x] **Arenas 5 to 7,** their parts and a case for each.
5. [x] **Solo levels 16 to 25.**
6. [x] **The phase check,** see section 35.
7. [x] **Before Phase 5:** the pages around the game, and a host with a tenth of a processor. Section 36.

**Baseline on 2026-12-29:** branch `main` at `53348ce`, the same as on GitHub, with a clean tree. The frontend fixes are commits `cd869d3` to `4f02033`, and the reworded history ends at `53348ce`. 341 backend tests passed on it before any change, and the fairness check with 25 seeds gave 51.4%. The 51.0% in section 27 is from 200 seeds on 2026-12-28.

**Unchanged from Phase 3:** one Supply Crate and one variant, challenges that count for nothing, and no booster, further variant or chest slot. No live invitation of a friend. Still pending, with the same criteria as before: the 30-student playtest and the launch on Render and Neon.

## 30. Checkpoint 1: two real players

**Already settled** by `MVP.md` or an earlier decision:

| | Rule |
|---|---|
| Order of opponents | A live player, then a saved design for the same case, then a bot. In Casual and Ranked |
| Different arenas | The lower one gives the case, the parts, the time and the tests |
| Leaving | 30 seconds to come back, then it is a loss |
| Clock | It runs on while a player is away |
| Nothing submitted in time | A loss for that player, also if the other one did badly |
| Saved opponent, challenge | Only the active player's rating moves. A challenge moves nothing |

**Decided here,** because nothing said so. Numbers are in `balance.json`, under `live`:

| | Rule |
|---|---|
| Search | Up to 10 seconds for a live player, within 200 rating points or 300 of hidden skill, the closest first. Then the fallback |
| Being there | At least one open tab with this match has a working connection. The server asks every 5 seconds and gives up on a tab after 12 seconds without an answer. An idle player is there. A phone that froze the page is not |
| Which comes first | Whatever happened first by the server's clock counts: the end of a phase or the end of someone's 30 seconds |
| Both away | Whoever's 30 seconds end first loses. In the same moment, both lose |
| Neither submitted | Both lose, because each of them ran out of time |
| Away after submitting | The 30 seconds still count until the match is over, as `MVP.md` makes no exception |
| Restart of the server | Everyone in a live match gets 30 new seconds. Whoever was searching searches again |
| Won because the other one left or never submitted | It moves the rating or the hidden skill like any win. A badge or the Supply Crate needs a submitted design of one's own |

## 31. Checkpoint 2: quick-fire

**Already settled:** scores within 2 points, 3 questions about the case, the faster correct answer gets the point. Equal points after all three questions mean a draw. Against a saved design there is no quick-fire: the cheaper design wins, and the same cost is a draw.

**Decided here.** Numbers are in `balance.json`, under `quick`, and the 36 questions in `quick-fire.json`:

| | Rule |
|---|---|
| Who plays it | A live player or a bot. A saved design and a challenge have nobody there to answer, so cost decides, as before |
| Timing | Fixed from the start: 6 seconds to get ready, then 15 to answer and 5 to see the answer, three times. All three are always played |
| Fast | By the server's clock, from when the question opens. In the same millisecond, nobody gets the point |
| Answers | The first one is final. No answer is no point |
| Being away | The 30 seconds count here too, and the questions do not wait |
| Bots | How often they are right, and how fast, depends on their level. They always answer in time |
| Matches from before | They keep the result they had |

## 32. Checkpoint 3: Arena 4 and attacks

**Already settled:** once both designs are locked, both are shown. Each player has 60 seconds to choose 2 attacks and sees nothing of the other's before they run. The final score is 80% the normal score and 20% what is still answered well under attack.

**Decided here.** Numbers are in `balance.json`, under `attacks`:

| | Rule |
|---|---|
| Kill | One component is gone. Not the one that Users connect to, and not Sharding, a router or backoff, because nobody can have two of those |
| Traffic spike | All traffic times 1.4 |
| Hot key | Half as many reads again, all for one record |
| Slow database | It takes four times as long. Only databases |
| When they run | The same final test once more, without the failures of the case. The first attack starts a quarter into it and the second at 60%, for 12 seconds each, in the order they were chosen |
| Points | 10 for each attack, times the share of good answers while it lasts. Both count the same, however much traffic there is meanwhile |
| Twice the same | Not allowed |
| Missing ones | Drawn from the match's seed when time is up, so a retry gives the same ones |
| Done early | Each tap is saved. The Attack button is final, and once both have pressed it nobody waits for the 60 seconds |
| Close or not | Decided on the whole score, so after the attacks |
| Bots | They look at a few possible attacks, more in higher arenas, and only with what players know. A bot also attacks for a saved opponent, whose rating stays the same |
| Being away | The 30 seconds count here too |

**The case:** `ranked-7`, "One slow list", from Netflix's article on fault tolerance, read in full. References 91 ($365) and 86 ($440). New parts: circuit breaker and health check.

## 33. Checkpoint 4: Arenas 5 to 7

| Arena | From | Build | New parts | Case | Source, read in full | References |
|---|---|---|---|---|---|---|
| 5 | 1350 | 10 min | Event stream, search index, autoscaler | `ranked-8`, "Who said that?" | [Discord](https://discord.com/blog/how-discord-indexes-billions-of-messages) | 94 ($430), 88 ($520) |
| 6 | 1550 | 15 min | Second region, global router, standby database | `ranked-9`, "Pull the plug" | [Dropbox](https://dropbox.tech/infrastructure/disaster-readiness-test-failover-blackhole-sjc) | 92 ($550), 92 ($570) |
| 7 | 1750 | 20 min | ID generator, geo index, stream processor | `ranked-10`, "Closest ride" | [Grab](https://engineering.grab.com/pharos-searching-nearby-drivers-on-road-network-at-scale) | 92 ($580), 94 ($540) |

A player drops out of an arena 50 points below its line, as before. Every case offers ten parts to pick four from, and both players get the same ones. The ids of the older cases did not change.

**What the new parts do.** Each does one job and costs something for it:

| Part | Helps with | The catch |
|---|---|---|
| Search index, geo index | Finds a word or a place at once, where a database needs 20 queries | A copy that is a little behind. Every database behind Sharding has to be connected to it |
| Autoscaler | Up to four servers for each one on the board | New ones take 12 seconds to start |
| Second region | The only thing that survives losing the first region. Answers half of the reads all the time | The dearest part. Needs a global router, and writes still go to the first region |
| Global router | Sends people to a region that is up | Notices after 3 seconds |
| Standby database | Takes over when the database is out of reach | After 4 seconds. If the two only lost sight of each other, both take writes, and answers miss some of them until that is sorted out |
| Stream processor | Eight times the pace of a worker | Only behind an event stream |

**Bots plan first.** From Arena 4 a bot thinks of two or three systems before it picks, picks the parts of the best one and goes on building that. Before, it picked parts and started over, and in Arena 5 most of its designs scored 0. Now the strongest bot of each of these arenas scores 67 to 84 on average. Bots of Arenas 1 to 3 did not change.

## 34. Checkpoint 5: Solo levels 16 to 25

**Chapter 4, "Things break", and chapter 5, "Full systems".** Every level needs an account. There is no timer and no attack. All scores are from the final test, costs in brackets.

| Level | Teaches | Source, read in full | Start | References |
|---|---|---|---|---|
| 16. Try again, all together | Everyone who tries again at once keeps a system down. Jitter spreads them out | [AWS](https://aws.amazon.com/builders-library/timeouts-retries-and-backoff-with-jitter) | 46 ($250) | 91 ($300), 92 ($330) |
| 17. Paid once, or twice? | A key for each payment makes it safe to ask twice | [Stripe](https://stripe.com/blog/idempotency) | 30 ($200) | 99 ($290), 96 ($280) |
| 18. Payments first | Turn away what can wait, so the rest gets through | [Stripe](https://stripe.com/blog/rate-limiters) | 4 ($200) | 91 ($265), 95 ($355) |
| 19. Two in charge | Two databases that both take writes end up with two truths | [GitHub](https://github.blog/2018-10-30-oct21-post-incident-analysis/) | 44 ($270) | 91 ($350), 90 ($290) |
| 20. Why is everything down? | A need that nobody drew on the board | [AWS S3](https://aws.amazon.com/message/41926) | 37 ($220) | 92 ($285), 97 ($290) |
| 21. First day back | A server that waits is full, while its processor has nothing to do | [Slack](https://slack.engineering/slacks-outage-on-january-4th-2021/) | 1 ($240) | 96 ($290), 94 ($320) |
| 22. Three million followers | Build feeds ahead, but not for the biggest accounts | [High Scalability on Twitter](https://highscalability.com/the-architecture-twitter-uses-to-deal-with-150m-active-users/) | 10 ($280) | 97 ($350), 92 ($500) |
| 23. Who is near? | An index sorted by place | [Uber](https://www.uber.com/blog/h3/) | 0 ($200) | 97 ($320), 93 ($430) |
| 24. Two minutes to the toss | A crowd that is known in advance needs servers before it comes | [The New Stack on JioHotstar](https://thenewstack.io/live-streaming-engineering-lessons/) | 47 ($360) | 91 ($390), 96 ($470) |
| 25. A whole region gone | More of the same place does not help when the place is gone | [Netflix](https://netflixtechblog.com/active-active-for-multi-regional-resiliency-c47719f6685b) | 24 ($320) | 98 ($460), 86 ($450) |

What each level leaves out of its source is in its JSON file, under `simplified`.

**Level 25 has another source than `MVP.md` names, approved by the owner on 2026-12-29.** The InfoQ page shows only a summary of the talk. The level now uses Netflix's own article on the same work, read in full in the Internet Archive's copy from 2014, because the blog refuses to be read by a tool. Its section "Real-life failover" tells of a service in one region that stopped answering, and of the users being sent to the healthy region. Marlowbank's complete loss of power and all times are made up, and the level says so. Background for the region that only starts when needed, and for time against cost: [AWS on running two regions](https://aws.amazon.com/blogs/architecture/disaster-recovery-dr-architecture-on-aws-part-iv-multi-site-active-active/), also read in full.

**Parts for one lesson only,** each offered in one level: Backoff, Backoff with jitter, Key cache, Key store, Load shedder, Confirmed standby, Settings copy, Second storage, CPU autoscaler, Feed builder, Mixed feed builder, Scheduled scaler and Cold region. Simulation still has nine parts.

**New in the engine, for every mode:** searches by word and by place, retries that wait, answers that get lost, traffic that may not be turned away, parts that need another part to work, a slow network, servers that are added and removed, posts that go into many feeds, a database that is cut off, and a region that goes dark. A case switches them on in `extras` or by offering the part.

## 35. Checkpoint 6: the phase check

Run on 2026-12-29, on this computer, with throwaway accounts and databases.

- [x] The whole backend suite on empty PostgreSQL databases: 399 tests, 0 failures. The frontend builds for production. Run again after the closeout below: 401 tests, 0 failures.
- [x] The 23 cases and levels from before Phase 4 give exactly the same results with the new engine.
- [x] In two separate browser sessions, with real clocks: a live Casual match with 6 seconds offline and back, a player who stays away longer than 30 seconds, and a real tie that went to quick-fire. Both sides still see the same result after a reload.
- [x] Live Ranked in Arena 4 and in Arena 7, from picking to the attacks and their replay. Forced by SQL: the ratings, the star at Level 5 and shorter waits for reading and picking. The boards were put into the browser's draft.
- [x] Solo levels 16 to 25: both reference designs built by tapping and submitted, one on a phone screen of 360 px and one on a laptop screen.
- [x] Phone screens of 320, 360 and 390 px and a laptop screen of 1366 px: nothing is cut off and every name can be read.
- [x] The live connection works in the built app and through the Vite development server.
- [x] Upgrade: a database filled by the build of Phase 3 opens in the new one. Accounts, stars, ratings, results, friends, the crate, a challenge and a match that was still running are all there, and that match could be finished. A copy of the owner's own database: 70 guests, 160 attempts and 2 matches, unchanged.
- [x] Two players on two devices finish a match, and one of them loses connection on the way. Done here on 2026-12-30, because the owner asked for that. The two devices were two different browsers on this computer, see below.
- [ ] A real phone, by the owner. There is none here. It is the same open point as in section 20, and Phase 4 does not wait for it.

**A rating of 1200 or more** from Phase 3 opens Arena 4 with the update, because that is where its line is. The rating itself does not change.

**Fairness with Big Cache, the baseline check,** equal bots, only one of them owns it, each pair plays from both sides. It compares the designs before any attack, and close scores go to the cheaper one. The rule is at most 55%.

| | Matches | Rate | Matches in which it was picked |
|---|---|---|---|
| Arena 3, 25 seeds, again | 400 | 51.4% | 49 |
| Arena 4, 25 seeds | 150 | 50.0% | 2 |
| Arena 5, 25 seeds | 150 | 48.3% | 3 |
| Arena 6, 25 seeds | 150 | 54.3% | 9 |
| Arena 7, 25 seeds | 150 | 51.0% | 0 |
| **Arenas 4 to 7, before attacks** | **600** | **50.9%** | **14** |

With only 150 matches each, a single arena can be off by about 4 points either way. The bots hardly ever pick Big Cache up there, because other parts help more. So this shows that owning it is no advantage for a bot, and says little about a player who finds a use for it.

The 51.0% in section 27, from 3,200 matches on 2026-12-28, stays the number for Arena 3. The upper arenas are new and counted on their own.

**Fairness in Arena 6 with attacks.** Arena 6 came closest to the limit, so it was checked again as a whole match, with the same bots, seeds and swapped sides. Each bot attacks the other's design like a Ranked bot of its strength, and the score is 80% design and 20% attacks. Scores within 2 points count as a draw here. In the game quick-fire decides those, so this leaves out who is better at quick-fire.

| Bots from | Matches | Wins | Losses | Draws | Rate | Big Cache picked in |
|---|---|---|---|---|---|---|
| 0 | 50 | 19 | 24 | 7 | 45.0% | 4 |
| 1550 | 50 | 17 | 16 | 17 | 51.0% | 3 |
| 1650 | 50 | 21 | 19 | 10 | 52.0% | 2 |
| **Arena 6 with attacks** | **150** | **57** | **59** | **34** | **49.3%** | **9** |

It is below 55%, so no more seeds were needed and no number was changed. The same run gave the 54.3% from before again. It is part of the normal tests, and `"-Dfairness.attacked=100"` runs it with more seeds.

**Closeout, also on 2026-12-29.** Changes after the first check:

- Both attacks count the same, up to 10 points each. Before, the requests of both were counted together, so the attack in busier seconds counted more.
- Level 25 uses Netflix's own article. Its two references still score 98 ($460) and 86 ($450), and its start 24.
- Section 31 now says what `MVP.md` and the game do when quick-fire is level: a draw.
- One test of a server restart failed once in this closeout, because the server that was still running could see the match in the middle of the test's preparation. The test now hides that. Four real restarts during a live match went as section 30 says.

| Command | Result |
|---|---|
| `.\mvnw.cmd test` in `backend`, on empty databases, run in ten parallel parts | 401 tests, 0 failures |
| `npm run build` in `frontend` | Builds |
| `FairnessTest` with 25 seeds for Arena 6 | 49.3%, table above |
| One Ranked match in Arena 4 in two browser sessions, 360 px and 1366 px | 81 to 78. Server, database and both screens show the same after a reload, and the seconds of the replay give the same shares. 100% and 0% survived gave 10 points |

*Forced in that match:* the ratings (1240 and 1250) and the star at Level 5 by SQL, 29 seconds less for each of reading and picking, and the boards of the two reference designs put into the browser's draft. The attacks were chosen by tapping.

*A match from before the change:* one finished by the build of `baf4fcb` and opened with the new one keeps its winner, rating change and totals (79 to 74). Its attack points are worked out again when it is shown, by the new rule, so there the parts can add up to a little more or less than the total. The owner's own database has no such match.

**The check on two devices, on 2026-12-30.** Both opened the app at this computer's Wi-Fi address and used it by tapping and clicking. Only the laptop's design was put into its draft, a reference design, so that there is a winner. The laptop was Edge at 1366 px. The phone was Chrome at 390 px with touch, and its whole connection was cut, not only the page's.

| | Phone gone for a moment | Phone gone for good |
|---|---|---|
| Laptop shows "away" after | 10.6 s | 13.0 s |
| Then | Back after 21 s with the same board and the test it had left. The clock had gone on | Over 30 s later |
| Result | The laptop won 90 to 0, and both show that | The laptop won, and the phone says so once it is back |
| After a reload | The same on both | The same on both |

**How to do the check with two people.** Both devices have to be in the same Wi-Fi.

1. Start the app as in `README.md`, and find this computer's address with `ipconfig`.
2. On both devices, open `http://<address>:8080`. Choose Casual and Play on both within 10 seconds. The match shows the other player.
3. Build on both. On the phone, use one test and turn the connection off. The laptop shows "away" and a countdown, up to 17 seconds later, because the server has to notice first. Turn the connection on again before the countdown ends. The phone gets the same board and the tests that were left, and the clock has gone on.
4. Submit on both. Both show the same scores and the same winner, also after a reload.
5. Play once more and leave the phone offline until the countdown ends. The laptop wins, and the phone says so once it is back.

## 36. Before Phase 5

Done on 2026-12-30, because the owner asked to finish everything up to here before testing and launching.

**The pages around the game.** Friends, leaderboard, profile, levels, lobbies, sign-in, challenges, quick-fire and the search were a small box in the middle of a blue page. Now they stand in the landscape of the home page, with its wooden signs, navy bars and gold buttons, and use the whole width. The board and its parts are as before. Every page was checked at 390 and 1366 px, and the main ones also at 320, 667 (sideways), 820 and 1920 px: nothing is cut off, and no errors.

**A tenth of a processor.** Render Free has that little, and the new arenas had never been tried on it. Measured with the image from the `Dockerfile` at 0.1 processor and 512 MB, behind HTTPS on this computer, with a throwaway PostgreSQL 18:

| | Before | Now |
|---|---|---|
| Finding a bot in Arena 3 | 15 s | 0.2 s |
| Finding a bot in Arena 7 | over 100 s | 0.2 s |
| Score after submitting Level 24 | 7 s | 0.4 s |
| Its review | with the score | 2 s later |

The first page after a start takes 38 to 50 s, about as long as in section 20, and the app uses 107 to 130 MB.

- **The engine is about three times as fast, with the same results.** It looked up the shape of a design again every second, and now does it once. Compared with the old one: 6,426 runs of random boards on all 40 problems, 185 reviews and 100 bot matches, every number the same.
- **The score comes first and the review after it,** in a request of its own. A review tries every single change, which takes many runs. Changes that lead to the same board are now run once.
- **Bots have built their boards already.** Before, a bot built while the player waited, and everyone else's match got slower meanwhile. Now there are 12 boards for each case and strength in `resources/bots`. They are chosen from 300 (120 from Arena 4), evenly from the worst to the best, so together they are as good as the bot. A case without them still gets a bot that builds on the spot. `BotBoardsTest` fails when they are out of date and says how to write them again.

**A slow page is not "away".** With such a small server, a player whose page was still connecting at the start of a live match was shown as "away". Now that reads "reading" for the first 5 seconds. Someone who was there and left is still away at once.

**The launch, rehearsed again** in the same container: a new guest finished Levels 1 to 5, won Casual against a bot, opened the Supply Crate and signed up with nothing lost. Then Level 6, Level 12, Daily Bug, one Ranked match (800 to 834), signing out and in, and a wrong password. A new container and then a database restart: the same cookie opened the same account, stars, streak, rating, matches and crate. The slowest answer was signing in, 3 seconds. A live Casual match and a live match in Arena 7 with attacks and quick-fire ran in that container too. None of this is an online check.

| Command | Result |
|---|---|
| `.\mvnw.cmd test` in `backend`, on empty databases, in parallel parts | 408 tests, 0 failures |
| `npm run build` in `frontend` | Builds |

**Open, and only the owner can do it:** sign in to Render and Neon for the launch (section 20), look at it on a real phone, and the 30-student playtest of Phase 1.

# Phase 5

Started and built on 2026-12-30, asked for by the owner. `MVP.md` lists three things for it and no "Done when" of its own.

## 37. Three features, three decisions

**1. Mistake patterns: the match remembers what went wrong.** The final test already finds what cost a design the most requests, so submitting in Casual or Ranked now keeps that with the match: the reason and the type of component, never a node's id. It is written by the same statement that keeps the design, so asking twice cannot count twice. It costs no extra run.
- A player's own profile looks at the latest 10 matches in which two designs were compared, live, saved or bot. A match without a bottleneck counts too. Left out: challenges, matches someone lost by time or by leaving, and matches from before this.
- From 3 matches on, it names what showed up most, if that was at least twice: "Database overload showed up in 3 of your last 5 matches with review data." If two are level, the more recent one. The three numbers are in `balance.json`.
- Only the player sees it. Friends and visitors get nothing, also when the profile is public.

**2. Explain more: the same review in plain words.** Next to the advice, in Solo, Casual and Ranked. It says what the test showed, what the change does, and what it did to the score. If no single change helps, it says that. The words are put together in the browser from the review that is already there, so opening it asks the server for nothing.
- **The Solo review belongs to its attempt.** Before, the browser sent a design along, and the server reviewed that one as long as the player had submitted anything at that level. Now submitting returns the attempt's number, and the review reads the saved design. Attempts from before this have a number too, and signing up takes them along.

**3. Stories: six links with a summary.** They are in `stories.ts` and part of the page: Stack Overflow 2016, Pokémon GO 2016, Amazon S3 2017, GitHub 2018, Dropbox 2022 and Slack 2022. Each was read in full, and each has its source, its link and three sentences of our own. No server call, no account. None of them names a level or a board.

## 38. The phase check

Run on 2026-12-30 on this computer, Windows 11 with Java 25, PostgreSQL 18 and Docker Desktop, with throwaway accounts and databases. "Phone" means Chrome at 390 px with emulated touch.

| Check | Result |
|---|---|
| `.\mvnw.cmd test` in `backend`, on empty databases, in five parallel parts | 420 tests, 0 failures |
| `npm run build` in `frontend` | Builds |
| `docker build` with the `Dockerfile` | Builds. The first try stopped because a download from Maven Central was cut off. The second went through with the same files |

- [x] **New tests:** the review of exactly one attempt, two reviews in the other order, someone else's attempt or one of another level refused, and a guest's reviews after signing up. The pattern saved once, its limits, matches from before, and privacy towards visitors and friends.
- [x] **Upgrade:** a database filled by the Phase 4 build, with 3 guests, 2 accounts, 12 attempts and 5 matches, opened twice by the new one. Every old row is unchanged, and scores, stars, ratings and results read the same. The review of an old attempt is what Phase 4 said. The Phase 4 build still runs on that database afterwards.
- [x] **From start to end, on phone and laptop size:** a guest submits, sees the score before the review, opens Explain more, tries again and signs up with nothing lost. Three real bot matches count in the pattern, also after a reload, and nobody else sees it. *Fixture:* the matches behind the sentence "3 of your last 5" were written by SQL. In the real matches, the reading time was skipped and the opponent's score was set by SQL.
- [x] **Wording:** 250 real reviews of all levels and cases put through Explain more, without a broken sentence.
- [x] **Every width** of 320, 390, 667 (sideways), 820, 900, 1200, 1366 and 1920 px for the pages that changed: nothing is cut off, and no errors.
- [x] **Two browsers, Casual, real clocks:** Edge at 1366 px and the phone, over this computer's Wi-Fi address. The phone was gone for 20.5 seconds and came back to the same board and one test left, with the clock 21 seconds on. Both show 91 to 0. In a second match it stayed away, and after 30 seconds both show the forfeit. The laptop's design in the first match was put into its draft. This is not a real phone.
- [x] **The launch, rehearsed on Render's limits,** 0.1 processor and 512 MB, behind HTTPS on this computer, with PostgreSQL 18 in place of Neon. The first page came after 29 seconds, and after 44 in a new container. 114 to 130 MB used. The slowest answer was signing in, 2.2 seconds, and a review took 0.8. A guest played, signed up, won a Casual match against a bot and a Ranked one (800 to 834), and solved Daily Bug. A new container and a restart of the throwaway database kept the account, stars, rating, matches and crate. Both cookies are `Secure` and `HttpOnly`. **This is not an online check.**
- [x] **`playtest/counts.sql`** on a database of the full game, and with the command for Neon in `README.md` on a throwaway one with a password and TLS.

Ranked with attacks and quick-fire did not change. Their tests are in the 420.

## 39. Still open

Only people can do these. The steps are in `README.md`, "Full release, step by step". Fill this in when they are done.

| | Status | Date, who and result |
|---|---|---|
| 1. Two people on a real phone and a laptop | Pending | |
| 2. The full game on Render and Neon | Pending | SHA that is Live: |
| 3. The public address tried, before inviting anyone | Pending | Seconds to the first page after 15 idle minutes: |
| 4. The Phase 1 playtest | Pending | Version and window: <br> Students who replied, of 30: <br> Finished Levels 1 to 5, then beat a finished level, of 10: |
