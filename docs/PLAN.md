# Scale Rodeo PLAN: Phase 1, "is it fun?"

Status: **approved on 2026-12-27, including the defaults in section 10.** Build steps finished: 1 to 7. Phase 1 stays open until the 30-student playtest has happened and passed.

Product rules come from `MVP.md`, engineering rules from `HANDOFF.md`. This plan covers Phase 1 only. Later phases are planned when they arrive.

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
  search/     change one thing, rerun, compare. Used by review now, bots in Phase 2. Plain Java
  problem/    loads and checks problem files
  play/       web endpoints, design validation, saving attempts
backend/src/main/resources/
  components.json    capacity, delay, cost, failure and allowed connections per component
  balance.json       score weights, star limits, review limits
  problems/solo/     01.json to 05.json
  problems/sandbox.json  traffic, caps and events of Simulation mode
frontend/src/
  board/      SVG board and characters, tap to place, tap to connect, automatic layout
  replay/     plays the timeline the server returns
  screens/    level list, level, result and review, Simulation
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
| `POST /api/levels/{id}/submit` | Final test with hidden parts. Saves it, returns score, timeline and review |
| `GET /api/simulate` | What Simulation mode offers: components, traffic caps and events |
| `POST /api/simulate` | Runs a design, traffic and events. Size and traffic are capped, and nothing is saved |

The browser sends only a design. The server checks components, connections and budget, then calculates everything.

## 6. Match review

All of it comes from rerunning the engine:

- **Marks:** remove one component, reconnect its neighbours, rerun. Compared with the original, a drop of 10 or more is great and 0-9 is good. A gain of 1-9 is a mistake and 10 or more is a blunder.
- **Bottleneck:** the component that caused the most failed or late requests.
- **Best single change:** try every allowed add, removal and reconnection within budget, and show the best: "One read replica would have taken you from 71 to 88."
- **A stronger design:** repeat the best single change up to 5 times. Never call it "the ideal".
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

**Hosted on 2026-12-27** at commit `5604e6e`. On the public address, Level 2, its review, progress after a reload and a database restart, and Simulation all work.

**Still open:** run the 30-student test, count it with `playtest/counts.sql`, check "Done when", then stop.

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
5. **Simulation mode login.** `MVP.md` says login is required, but Phase 1 has none. *Default: open to everyone now, login from Phase 2.*
6. **Design samples.** *Resolved: they are in `design/`, as a page and a PDF.*
7. **Hosting.** *Default: choose after step 6. It must be free or very cheap, and must not sleep when idle. Anything paid is asked about first.* Chosen on 2026-12-27: Railway's 30-day trial, online since 2026-12-27. See `DECISIONS.md`.
