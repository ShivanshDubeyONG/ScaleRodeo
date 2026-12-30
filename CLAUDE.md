# CLAUDE.md

Scale Rodeo is a 1v1 system design game. Two players get the same real-world problem, each builds a system, and a simulation picks the winner.

Read before working, all in `docs/`: `MVP.md` (what to build), `HANDOFF.md` (how to build it), `PLAN.md` (current phase). The app must look exactly like the samples in `design/` (`visual-samples.html` and `visual-samples.pdf`), built in Step 7. `MVP.md` wins on product, `HANDOFF.md` on engineering.

## Current state

Phase 3 is complete since 2026-12-28, built and tested locally: Ranked in Arenas 1 to 3 with a rating, component picking and bots that fit their rating, the Supply Crate and Big Cache, friends, challenge links and leaderboards, and the 55% fairness check, which passed with 51.0% (`PLAN.md` section 27). Phase 4 is complete since 2026-12-30, built and tested locally: live matches in Casual and Ranked with 30 seconds to come back, quick-fire, the attack phase, Arenas 4 to 7 and Solo levels 16 to 25 (`PLAN.md` sections 29 to 36). The owner left its two-device check to be done here, with two browsers as a laptop and a phone, so a real phone is still open. Phase 5 is built and tested locally since 2026-12-30: mistake patterns in a player's own profile, Explain more in the review, and Stories (`PLAN.md` sections 37 to 39). Still pending, and only people can do them: two real devices, the launch, and the 30-student playtest. The steps are in `README.md`. Phase 2 was approved on 2026-12-27. Checkpoints 1 to 6 of `PLAN.md` section 12, accounts with guest progress, then profile, XP and badges, then Solo levels 6 to 10 with login for them and for Simulation, then Solo levels 11 to 15, then Casual against bots, then Daily Bug, are finished and tested locally, and so is the account hardening before checkpoint 7. Checkpoint 7, the phase check and the launch for $0 on Render Free with Neon Free, is ready to deploy, but the owner put off the launch and its online checks on 2026-12-28. Phase 1 is built, but its 30-student playtest is still pending, so Phase 1 is not passed. The owner deferred it as a follow-up on 2026-12-28, and no phase waits for it. The Railway address is the Phase 1 demo. Render is the target for the full launch. Update this line as steps finish.

## Stack: locked

- Java with Spring Boot, built with the Maven wrapper
- PostgreSQL
- React with TypeScript, built with Vite
- SVG for the board and characters, plain CSS
- Spring Security from Phase 2, Spring Session JDBC in the account hardening pass before launch, WebSockets from Phase 4

Do not add or swap a language, framework, database, service or library. If one seems needed, stop and ask, with the reason. No Redis, Kafka, microservices or LLM calls.

## Rules that never change

1. The simulation picks the winner. Same design and same problem always give the same score.
2. There is one engine, in `game/engine`, used by every mode. Never write a second version of its logic.
3. `engine/` and `search/` are plain Java: no Spring, database or web code.
4. The server calculates every result. The browser sends a design and plays back the timeline.
5. Hidden traffic, failures and reference designs are never sent before the final test.
6. Problems are data. A new level is a new JSON file, with no code change.
7. Every problem comes from a real source that was actually read. Never invent a source, number or company story. Use a made-up company and our own words.
8. Balance numbers live in `components.json` and `balance.json`, display names in `names.ts`. Never hardcode them. The app name is Scale Rodeo.
9. Everything works on a phone: tap to place, tap to connect, no dragging. Check small screens first.
10. Look: bright, blue-led, no purple. Real component names always visible. Original art only.

## How to work

- Follow the build steps in `PLAN.md` in order. Each must run and pass its tests before the next.
- Build only what the current phase lists. Do not start later-phase features early.
- Simple, direct code. No layers "for later". Reuse before writing something new. Comment only what code cannot explain.
- Docs are `README.md` at the top, and `PLAN.md` and `DECISIONS.md` (one or two lines per important choice) in `docs/`. Do not create others.

## Always test

- Same design and problem give the same score.
- Overload, failures and knock-on effects behave as expected.
- Every problem has at least 2 different designs that score well, apart from exceptions approved in `PLAN.md`.
- Fake results, over-budget designs and components the player does not have are rejected.
- Rating changes are correct, from Phase 3.

## Stop and ask when

- a change affects the core idea or a rule in section 2 of `MVP.md`
- something needs money, a paid service, an LLM or a new dependency
- a feature is not in `MVP.md`
- a phase is finished, or its "Done when" check fails

## Git and GitHub

- The user is the only author and contributor.
- Never add Claude, Anthropic or any AI as author, committer or co-author. No `Co-Authored-By` lines, "Generated with" lines or session links in commits, pull requests, code or docs.
- Never change the git name or email. Use the user's existing git identity.
- Before every push, check that `git log --format="%an <%ae> | %cn <%ce>%n%B"` shows no AI attribution.
- Commit or push only when the user asks. Never commit secrets or `.env` files.
