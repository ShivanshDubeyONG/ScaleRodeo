# Scale Rodeo Handoff

For Claude, or any coding agent, building this project. Read `MVP.md` fully before doing anything.

## 1. How to use the two files

- **`MVP.md` is what to build.** Its core idea and the rules in section 2 must not change.
- **This file is how to build it.**
- If they disagree, `MVP.md` wins on product and this file wins on engineering.

**Fixed:** the name Scale Rodeo, real-world system design, 1v1 competition, a simulation that decides the winner, ratings and arenas, match review, and phone plus desktop.

**Open:** arena, chapter and chest names, all balance numbers, exact screens, and any tech not fixed below. Keep names and numbers in one config place so changing them is easy.

## 2. Start here

1. Read `MVP.md` and look at the design samples.
2. List anything unclear or contradictory and ask. Do not guess on product decisions.
3. Write a short `PLAN.md` for **Phase 1 only**: modules, data model, build steps, and how each step is tested. Include your choice for each open tech item, with one line on why.
4. **Wait for approval before writing code.**
5. Build in small steps that each run and can be tried.
6. At the end of a phase, check it against its "Done when" line in `MVP.md`, then stop. Plan the next phase only after it is approved.

Plan later phases when they arrive, but do not make Phase 1 choices that block them.

## 3. Tech stack

**Fixed:** Spring Boot for the backend.

**Suggested, open to a better choice:**

| Part | Suggestion | Why |
|---|---|---|
| Database | PostgreSQL | Fits users, matches and ratings |
| Structure | One app, split into clear modules | Simple to build, run and pay for |
| Frontend | React with TypeScript | Good fit for an interactive board on phone and desktop |
| Board and characters | SVG | Sharp at any zoom, easy to add gear for variants |
| Login | Spring Security | Already part of the Spring world |
| Live matches | WebSockets, Phase 4 only | Not needed earlier |

Do not add Redis, Kafka, microservices or similar until a real, measured problem needs them.

## 4. Architecture

**The simulation engine is the heart of the project.** Build it first, as plain Java with no Spring, database or web code inside it.

- Input: a design, a problem and a seed. Output: a score and a timeline.
- The same input always gives the same output.
- Solo, matches, bots, match review, Daily Bug and the sandbox all use this one engine. Never write a second version of the logic.
- The browser plays back the timeline. It does not calculate results.
- **Bots and match review share the same search:** change one thing, rerun, compare scores.

**Problems are data, not code.** Adding a level or match problem should mean adding a file, with no code change. Each includes the source link and lesson required by `MVP.md`.

## 5. First steps for Phase 1

1. Engine with app server, database and load balancer, plus tests.
2. One level, playable from the browser with plain shapes.
3. Tap to place, tap to connect, automatic layout. Try it on a real phone now, not at the end.
4. Remaining Phase 1 components and levels.
5. Match review.
6. Basic Simulation mode.
7. Characters and visual polish.

Get the game working with plain shapes before spending time on art.

## 6. Coding principles

- Simple, direct code. No bloat and no layers added "for later".
- Reuse before writing something new.
- Comment only where the code cannot explain itself.
- Add a library only when it clearly saves work.
- Keep docs short: `PLAN.md`, a `README.md` for running it, and a `DECISIONS.md` with one or two lines per important choice.

**Always test:**
- The same design and problem give the same score.
- Overload, failures and knock-on effects behave as expected.
- Every problem has at least 2 different designs that score well.
- Rating changes are correct.
- A player cannot submit a fake result, exceed the budget, or use a component they do not have.

## 7. Cost

- The project should run on free or very cheap hosting at first.
- Some free hosts sleep when idle and wake slowly, which ruins a game. Check this before choosing one.
- Avoid LLM calls. If a feature truly needs one, first explain why normal code cannot do it, the cost per user, and the limit. Then ask.

## 8. Design

The design samples in `design/` (`visual-samples.html` and `visual-samples.pdf`) are **the look the app must match exactly**: characters, colours, fonts and layout. They show how things look, not what to build, so features outside the current phase stay out.

- **Keep:** bright and lively, blue-led, no purple, smooth 2D characters with personality, real component names always visible.
- **Make simpler:** the samples are already close to full, and more features are coming. Show only what the player needs at that moment, and move the rest behind a tap.
- Check every screen on a small phone first. If it feels cramped, remove something before shrinking it.
- Take energy from Clash Royale and flow from chess.com, but keep all art, names and characters original.

## 9. Real scenarios

Follow section 12 of `MVP.md`. Read the actual source before building a level. If it cannot be opened, say so and pick another. Never invent a source, a number or a company story.

## 10. Stop and ask when

- a change would affect the core idea or a rule in section 2 of `MVP.md`
- something needs money, a paid service or an LLM
- a feature is not in `MVP.md`
- a phase is finished, or its "Done when" check fails
