# Scale Rodeo MVP

Arena, chapter and chest names are still open.

## 1. What we are building

A competitive system design game. Two players get the same real-world problem, each builds a system, and a simulation decides who built the better one. Think chess.com ratings and match review, with Clash Royale energy.

- **For:** engineering students. First and second years come for fun, third and fourth years for interview practice.
- **Feels like:** a game you can play for 30 minutes a day, on a laptop or in bed on a phone.
- **Teaches:** real system design. Every component behaves like the real thing and keeps its real name.

**The loop:** learn in Solo → compete → review the match → fix the design in Simulation → play again.

## 2. Rules that never change

1. **The simulation picks the winner.** Never an LLM, never a vote. The same design on the same problem always gets the same score.
2. **Avoid LLMs by default.** Add one only where there is a real need, and work out its cost first. More matches should not mean a bigger LLM bill.
3. **Every problem comes from a real source.** See section 12.
4. **Rating measures design skill.** Chest items add options, not raw power. Chests are never sold.
5. **Bots only fill gaps.** They are used when there are not enough players for a good match, and appear as normal opponents so the game never feels empty. Real players always come first.
6. **It works on phone and desktop.** Tap to place, tap to connect, automatic layout. No precise dragging.

All numbers in this document are starting values. Keep them easy to change.

## 3. Modes

| Mode | What it is | Login | Gives |
|---|---|---|---|
| Solo | 25 levels, 5 chapters | Not for levels 1-5 | XP, badges |
| Casual | 1v1, 5 min build, bots only when no player is available | No | Chests |
| Ranked | 1v1 with rating and arenas | Yes, after Solo level 5 | Rating, chests |
| Simulation | Free building and stress testing | Yes | Nothing, it is a sandbox |
| Daily Bug | One small puzzle a day | Yes | Streak |

- Progress made before login is kept when the player signs up.
- Casual shows no rating, but keeps a hidden skill score for matching.
- In Simulation, players set the traffic, build anything, and trigger failures. It uses the same board as every other mode.

## 4. Match flow

1. **Read (30 sec):** the case in words, with a diagram only if it helps.
2. **Pick (30 sec):** choose components. The one-line goal stays visible.
3. **Build:** time depends on the arena. The full question is available again. Players cannot see each other's design, only a status such as "building".
4. **Test runs while building:** 2 in Casual and Arenas 1-3, 3 from Arena 4.
5. **Final test:** both designs face the same traffic, including parts the players were not told about.
6. **Attack phase:** Arena 4 and above only.
7. **Result, review and chest.**

**Leaving:** 30 seconds to reconnect, then it is a loss.

### Picking components
- Starts at Arena 3. In Arenas 1-2, players mostly fix or complete a given design with components already chosen.
- App server and database are free for both players.
- The match offers about 10 more components that suit the problem, including some tempting wrong ones. **Both players see the same set** and secretly pick 4.
- For each pick, a player can use the basic version or a variant they own.
- A picked component can be placed more than once, within the budget.

### Attack phase
- Both designs are revealed. Each player has 60 seconds to choose 2 attacks on the other's design.
- Starting attacks: kill a node, traffic spike, hot key, slow database.
- Against a saved design, a bot chooses the attacks on the live player.

## 5. Scoring

| Part | Weight |
|---|---|
| Meeting the goal | 60% |
| Cost | 20% |
| Surviving built-in failures | 20% |

From Arena 4, this score counts for 80% and surviving the opponent's attacks for 20%.

Goals change between problems (lowest delay, lowest cost, no lost orders), so no single design always wins.

**Ties** are scores within 2 points:
- **Live match:** 3 quick-fire questions. Both players answer at the same time, unseen. If both are right, the faster one gets the point. If only one is right, they get it. Still level after 3 is a draw. Questions come from a pre-written bank.
- **Bots** play the quick-fire round too, at their level.
- **Against a saved design, and in all matches before Phase 4:** the cheaper design wins. Same cost is a draw.

## 6. Rating and arenas

Elo rating, starting at 800. The first 5 ranked matches move it faster.

| Arena | Rating | Build time | Type of problem |
|---|---|---|---|
| 1 | Under 900 | 3 min | Fix one weak spot |
| 2 | 900-1049 | 5 min | Complete a half-built design |
| 3 | 1050-1199 | 7 min | Build a small system |
| 4 | 1200-1349 | 8 min | Small system, with attacks |
| 5 | 1350-1549 | 10 min | Full system with trade-offs |
| 6 | 1550-1749 | 15 min | Large system with failures |
| 7 | 1750+ | 20 min | Large system, several goals |

- In Arenas 1-3, a loss costs less than an equal win gives, so active players climb.
- A player drops an arena after falling 50 points below its line.
- Players from different arenas use the lower arena's problem, time and components.
- No seasons or rating resets.

**Finding an opponent (Casual and Ranked):** live player → saved design from a real player on the same problem → bot. Until live matches exist (Phase 4), it starts at saved designs.
- Saved design: only the active player's rating changes.
- Bot: rating changes as in any other match, since a different amount would give it away.
- Bots in every mode match the player's level. They work by trying design changes in the simulation and keeping what helps. Stronger bots try more.
- As the player base grows, bot matches should drop towards zero. Track their share.
- Bots have normal names and profiles, take a believable amount of time, and make mistakes that fit their level.
- Bots do not appear on leaderboards.

## 7. Components

Each has a capacity, delay, cost and a way of failing. Arena unlocks carry forward and are the same for everyone.

| Arena | Unlocks |
|---|---|
| 1 | App server, database, load balancer, cache, CDN, object storage |
| 2 | Read replica, queue, worker |
| 3 | Rate limiter, NoSQL database, API gateway |
| 4 | Sharding, circuit breaker, health check |
| 5 | Event stream, search index, autoscaler |
| 6 | Second region, global router, standby database |
| 7 | ID generator, geo index, stream processor |

Solo levels lend whatever component they teach, even if the player's arena has not unlocked it.

**Variants** are real alternatives with a strength and a weakness. Example for cache:

| Variant | Good at | Weak at |
|---|---|---|
| Basic | Everything, moderately | Nothing special |
| Big | Holds more | Costs more |
| Local | Fastest | Can show old data |
| Write-back | Heavy writes | Can lose data in a crash |

**Characters:** each component is a character whose personality shows how it works. Cache is tiny and quick but drops things when full. Database is slow and strong and never forgets. Each has 4 states: idle, busy, struggling, down. Variants are the same character with different gear.

## 8. Simulation

- Models traffic as flows per second, not individual requests, so a run is cheap.
- Shows per component: load, delay and errors. Shows overall: goal result, delay (p99), uptime and cost.
- Must show knock-on effects, such as a slow database causing retries that make it slower.
- Final results are calculated on the server, never trusted from the player's device.

## 9. Match review

- Replay of the final test.
- Each choice marked great, good, mistake or blunder.
- The biggest bottleneck, and the change that would have helped most: "One read replica would have taken you from 71 to 88."
- A stronger design. Do not call it "the ideal", since there is rarely one right answer.
- Comparison with the opponent.
- "Read the real story", linking to the source.
- Later: patterns across matches, such as "you ignored database load in 6 of your last 10 matches".

The review reruns the player's design with one change at a time and compares scores. No LLM. An optional "explain more" button may use one, with saved answers and a daily limit.

## 10. Progress and social

**XP and levels** come only from Solo. **Badges** come from any mode.

**Chests**
- Come from wins in Casual and Ranked. 4 slots, one opens at a time, no chest if slots are full.
- Opening times: Bronze 1h, Silver 3h, Gold 8h, Giant 12h, Magical 24h. Magical is Ranked only. These names are placeholders and need our own versions.
- Contain variants, boosters and story cards (short stories of real systems and outages). Duplicate variants upgrade that character's look.

**Boosters:** one per match. Extra test run, 30 more seconds, or a look at one opponent pick. A player with none is lent a basic one.

**Fairness check:** run equal bots against each other, one with a full collection and one without. If the full collection wins more than 55%, weaken the items.

**Daily Bug:** a broken design, about 60 seconds, one attempt. Find the fault or pick the best fix. Same puzzle for everyone, with a shareable result.

**Friends:** add friends, view profiles, invite to an unrated match or share a link.

**Profile:** rating, arena, level, badges and recent matches. Public or private.

**Leaderboards:** global, friends and college. Players choose their college from a list. No verification.

**Settings:** profile privacy, sound, notifications and account.

When something is unclear, look at how chess.com and Clash Royale solve it, then keep the simpler option.

## 11. Solo levels

Levels get harder within each chapter and across chapters. Level 1 assumes no knowledge. Each level teaches one idea and gives 1 to 3 stars.

| # | Problem | Teaches | Source |
|---|---|---|---|
| **1** | **First users** | | |
| 1 | A new Q&A site needs somewhere to run and store data | App server and database | [Stack Overflow][so13] |
| 2 | One server is not enough | Load balancer | [Stack Overflow][so16] |
| 3 | The same pages are read again and again | Cache | [Facebook][fb] |
| 4 | Videos load slowly for faraway users | CDN | [Netflix][oc] |
| 5 | Reads are drowning the database | Read replicas | [Figma][figma] |
| **2** | **Traffic spikes** | | |
| 6 | Slow tasks make every click slow | Queue and workers | [Slack][slackq] |
| 7 | One user sends far too many requests | Rate limiter | [Stripe][rate] |
| 8 | The queue itself runs out of memory | Durable buffering | [Slack][slackq] |
| 9 | A celebrity product drop hits checkout | Controlling write traffic | [Shopify][shop1] |
| 10 | Buyers complain the waiting line is unfair | Fair queueing | [Shopify][shop2] |
| **3** | **Growing data** | | |
| 11 | A popular item leaves the cache and everyone asks for it | Cache stampede | [Facebook][fb] |
| 12 | One huge chat channel slows everyone down | Hot partitions | [Discord][discord] |
| 13 | One database can no longer hold everything | Sharding | [Notion][notion1] |
| 14 | Many databases must create unique IDs | ID generation | [Instagram][insta] |
| 15 | The shards are full and the site cannot stop | Resharding live | [Notion][notion2] |
| **4** | **Things break** | | |
| 16 | A short failure grows because everyone retries | Timeouts, backoff, jitter | [AWS][retry] |
| 17 | The network drops and a customer may be charged twice | Idempotency | [Stripe][idem] |
| 18 | Not everything can be served, so what comes first? | Load shedding | [Stripe][rate] |
| 19 | Two sites both accept writes after a network cut | Failover and consistency | [GitHub][github] |
| 20 | Storage fails and takes unexpected things with it | Hidden dependencies | [AWS S3][s3] |
| **5** | **Full systems** | | |
| 21 | Everyone returns after a holiday and autoscaling misreads it | Scaling signals | [Slack][slack21] |
| 22 | A user with millions of followers posts | Feed fan-out | [Twitter][twitter] |
| 23 | Match riders with nearby drivers | Location indexing | [Uber][uber] |
| 24 | A cricket final brings millions of viewers in minutes | Live scale and pre-warming | [JioHotstar][hotstar] |
| 25 | A whole region goes down | Multi-region | [Netflix][region] |

## 12. Real scenarios rule

The table above is a starting reference. Read the full source before building a level, then check that the level teaches the same lesson.

- **Use:** engineering blogs, outage reports, papers, official docs and conference talks. Prefer the company's own account.
- **Base it on the source, do not copy it.** Write the problem in our own words, with a made-up company and our own diagram. No copied text, images or logos.
- **Simplify honestly.** Shrink the numbers to fit the arena, but keep the real cause and the real trade-off.
- **Store with every problem:** source link, the lesson, what we simplified, and at least 2 different designs that can score well.
- **An LLM may help draft problems in advance.** A person checks every one before it goes live.
- Ranked and Casual need their own problems. Do not reuse Solo levels as they are, since players will know the answers.

## 13. Build phases

Finish and test each phase before starting the next.

**Phase 1: is it fun?**
Board, simulation, Arena 1-2 components, Solo levels 1-5, match review, basic Simulation mode. No login.
*Done when:* 30 students try it, and at least 10 finish all 5 levels and replay one to improve their score. If not, fix the game first.

**Phase 2: a reason to return**
Login, saved progress, profile, XP, badges, Solo levels 6-15, Casual against bots, Daily Bug.
*Done when:* a guest can play, sign up without losing progress, and get a bot at their level.

**Phase 3: competition**
Ranked, rating, Arenas 1-3, component picking, saved-design matches, chests, variants, boosters, friends, challenge links, leaderboards.
*Done when:* ranked works with few players online, and the 55% fairness check passes.

**Phase 4: live**
Live 1v1 in Casual and Ranked, quick-fire tiebreaker, attack phase, Arenas 4-7, Solo levels 16-25.
*Done when:* two people on different devices can finish a match, including one losing connection.

**Phase 5: later**
Mistake patterns, the "explain more" button, and a feed of system design stories and blogs.

## 14. Not building

Chat, payments or a shop, seasons, native apps, college verification, or an LLM judge.

## 15. Design reference

The visual samples, as [a page](../design/visual-samples.html) and [a PDF](../design/visual-samples.pdf), are the look the app must match exactly: bright, blue-led, smooth 2D characters, no purple. They still carry the old name, Stackfall. They set the look, not extra MVP scope. Keep screens as simple as the samples, so they do not get cramped as features are added.

[so13]: https://nickcraver.com/blog/2013/11/22/what-it-takes-to-run-stack-overflow
[so16]: https://nickcraver.com/blog/2016/02/17/stack-overflow-the-architecture-2016-edition/
[fb]: https://www.usenix.org/conference/nsdi13/technical-sessions/presentation/nishtala
[oc]: https://openconnect.netflix.com/Open-Connect-Overview.pdf
[figma]: https://pganalyze.com/blog/5mins-postgres-partitioning-tables-between-servers-horizontal-sharding
[slackq]: https://slack.engineering/scaling-slacks-job-queue/
[rate]: https://stripe.com/blog/rate-limiters
[shop1]: https://shopify.engineering/surviving-flashes-of-high-write-traffic-using-scriptable-load-balancers-part-i
[shop2]: https://shopify.engineering/surviving-flashes-of-high-write-traffic-using-scriptable-load-balancers-part-ii
[discord]: https://discord.com/blog/how-discord-stores-trillions-of-messages
[notion1]: https://www.notion.com/blog/sharding-postgres-at-notion
[notion2]: https://www.notion.com/blog/the-great-re-shard
[insta]: https://instagram-engineering.com/sharding-ids-at-instagram-1cf5a71e5a5c
[retry]: https://aws.amazon.com/builders-library/timeouts-retries-and-backoff-with-jitter
[idem]: https://stripe.com/blog/idempotency
[github]: https://github.blog/2018-10-30-oct21-post-incident-analysis/
[s3]: https://aws.amazon.com/message/41926
[slack21]: https://slack.engineering/slacks-outage-on-january-4th-2021/
[twitter]: https://highscalability.com/the-architecture-twitter-uses-to-deal-with-150m-active-users/
[uber]: https://www.uber.com/blog/h3/
[hotstar]: https://thenewstack.io/live-streaming-engineering-lessons/
[region]: https://www.infoq.com/presentations/netflix-availability-regions
