# Decisions

## Engine

- **Delay curve:** delay is the base delay divided by (1 - load), and stops climbing at 95% load. Past 100%, waiting in line adds to it.
- **Waiting:** a request waits up to 2 seconds, then fails. Half of failed requests come back the next second.
- **Blocked servers:** an app server has a fixed number of slots, and holds one until the database answers. Slow answers in one second cut its capacity in the next.
- **Good share counts every attempt**, so a retry is a request like any other.
- **p99** covers answered requests only, over the whole run. Failures already count against the goal and uptime.
- **Uptime** is the share of seconds in which at least 95% of requests were answered, even if late.
- **No failure in a run:** the 20 failure points follow the overall share of good requests, so they are never free.
- **Build order:** components are sorted by their place in the design, not by id, so the same system built differently scores the same.
- **Component limits belong to a problem** (`limits`), never to the engine. Level 2 allows one database, because two would hold different data and the engine does not model that. A level that allows more must wait until it does.
- **Roles:** each component has a `role` in `components.json`, and the engine sends traffic by role. A new component with an old role needs no code.
- **Work, not only requests:** a read can take several database queries (`queriesPerRead`), and files and slow tasks cost an app server more (`work`). Handing them to object storage or a queue costs it one request's worth.
- **Popular items:** a level says what share of its reads or files ask for a popular item, and how many such items there are. A cache or CDN starts empty and keeps the popular items it had to fetch, up to what it `holds`. The rest is always a miss.
- **A cache never fails a read.** When it is down or full of work, reads go on to the replicas or the database. Old cache entries are not modelled.
- **Distance slows files only**, not pages, because big files need many trips. Files from a CDN skip it.
- **Replicas** take all reads once connected, need a connection from the database, and spend capacity copying its writes. When they are further behind than the level allows, their answers count as out of date, not good. If one is down, reads go to the others, then to the database.
- **Queues:** a slow task counts as answered once the queue has it. Workers fetch at their own pace, and a full queue drops tasks.
- **A design needs somewhere to send every kind of traffic the level mentions.** Hidden traffic can only be of a kind the player knows about.
- **Load bar limits** (70% and 95%) come from the design samples. Capacities do not: the samples show an app server handling more than a database, which would hide the Level 2 lesson.

## Level 2

- **The hidden surge lasts 6 seconds, not 8.** At 8, the cheaper reference design scored 80, under the 85 a reference design needs. At 6 it scores 87 and still misses the 98% goal, so spare capacity is still worth paying for.
- **Goal met and stars are separate.** Stars follow the total score, so a cheap design can earn 3 stars and miss the goal. The result shows both, as "Score rating" and "Level objective".

## Levels 1, 3, 4 and 5

- **Level 1** starts empty, which cannot be tested or submitted, so the under-50 check does not apply. Its one design earns full marks.
- **Level 3:** one cache is cheapest but suffers when it restarts. Two cost more and carry on.
- **Level 4:** a CDN alone is cheapest. Object storage or a spare server each protect against a slow app server, at different prices. The target is 80%, because rarely watched films always come the long way.
- **Level 5:** two replicas with a cache, or three replicas. Two replicas alone score 83, because one cannot carry all the reads when the other dies.

## Match review

- **One change** is adding a component with its connections, removing one with its neighbours reconnected, swapping one for another that does the same job, or adding, removing or moving one connection. All must pass the same checks as a submitted design.
- **A new component is connected** like one of its own type, between two types already connected, or behind everything that can use it. Trying every mix of connections would be slow and suggest odd boards.
- **Ties** go to the cheaper design, then the simpler change, then by name, so the same design always gets the same advice.
- **The review comes after the score,** in a request of its own. It takes many runs, and nobody should wait for their score because of that.
- **Designs that differ only in names are run once** (`Engine.shape`). Databases behind sharding keep their names, because those decide which records they have.
- **Some weak designs have no single better change.** Level 2's start needs a load balancer and a second server together, and Level 6's a queue and a worker. The review says so and does not suggest two changes as one.
- **The bottleneck is the cause, not where requests fail.** A server held up by a slow database is not blamed for it. When files only came a long way, no component is blamed.
- **Not graded** means the design cannot run without that component, so there is nothing to compare.

## Simulation

- **An event is part of the run.** The browser sends the design, the traffic and every event so far, and the server runs all of it again with the same seed. Nothing is kept between requests.
- **Going back and doing something else** drops the events that came later, because they have not happened yet.
- **A killed component stays down.** A spike (3 times the traffic) and a slow database (5 times slower) last 15 seconds, so the recovery can be seen too.
- **The same thing cannot be done twice at once**, such as slowing a database that is already slow. This also limits how many events fit in a run.
- **Limits per type cap the size**, 17 components in all, so the board still works on a phone. There is one database, as in Solo, and no budget.
- **The goal is 90%**, because about 15% of files are rarely asked for and always come the long way.

## Backend

- **Test runs return no score**, because one without the hidden parts would mislead.
- **Extra fields are rejected**, so a submission carrying a score gets a 400.
- **A guest is created on the first test or submit**, not on opening the page.
- **Lesson and source are sent only after a submission**, since the lesson gives the answer away.

## Accounts

- **An account is a name and a password on top of a guest.** The guest id is its primary key, so signing up moves no attempts and two accounts can never claim the same progress.
- **A claimed guest id stops working as a cookie.** It is also removed from the browser, but the server does not depend on that.
- **Signing in does not merge** what was played as a guest in that browser. It may be someone else's.
- **No email address,** so there is less personal data to look after, and no password reset yet.
- **No CSRF tokens.** Both cookies are `SameSite=Lax` and every POST must be JSON, which a form on another site cannot send. If either ever changes, tokens are needed.
- **Sessions last 30 days, in PostgreSQL,** with Spring Session JDBC. Guests get none.
- **A session holds two plain texts, not Spring Security's own objects.** Those are saved in a form that a newer version may not be able to read, and a session lasts longer than a version. It also means that no password or hash can end up in it.
- **5 wrong passwords, then 1 minute.** That is at most 7,200 guesses a day for a name, and a player who forgot theirs is not kept out for long.
- **A try is counted before the password is checked,** in one statement in PostgreSQL. Otherwise many guesses at once would all be checked before the first was counted.
- **Tries are counted by name, not by address,** because a whole class can share one address.
- **Guests are asked to play first.** The homepage never asks for an account. That happens only where one is needed.

## Progress

- **XP, player level and badges are never stored.** They follow from the best stars of each level, so they cannot be earned twice or get out of step. If a rule in `balance.json` changes, every profile changes with it.
- **Score alone earns nothing.** A better score with the same stars is still the best score, but gives no XP.
- **Badges show a character each**, grey until earned, in the layout of the variant cards in the samples.

## Traffic spikes

- **Lottery queue and Ordered queue are two ways to run a checkout queue**, not general components, so only Levels 9 and 10 offer them. In the code they are still `waiting-room` and `fair-queue`, because saved designs use those ids.
- **Rate limiter and event stream** are in `MVP.md` and are lent by Levels 7 and 8. Simulation still offers the first nine.
- **What a rate limiter turns away is not in the score**, only shown. The limit is per caller, so it can never be used to refuse ordinary customers.
- **With a time limit, a task counts when a worker starts it**, not when it is queued. Otherwise a queue without enough workers would win. Whatever still waits when the test ends is lost, so nobody wins by letting almost no one in.
- **Out of turn** means let in more than 5 seconds ahead of someone still in the same line. A lottery serves as many people as an ordered queue, so without this the two would score the same.

## Growing data

- **Records are not simulated one by one.** Sharding splits the flows by record number, so a popular record is all on one database and the rest is even.
- **Several databases without sharding may run, but lose reads,** as nobody knows which has the record. Refusing them would hide the lesson. It only counts in levels that offer Sharding.
- **Lease cache, Data service, Early switch and Checked switch are not general components.** Each is a variation on Cache or Sharding, for one level.
- **Numbers are counted, not stored.** All databases start at 1, so the numbers in use end at the highest counter. What a second adds to it is accepted, the rest is refused.
- **An ID generator never repeats a number in the game.** It has a number of its own and a plain count. Real ones often use the time, and are only very likely to be unique.
- **Level 14 uses Cockroach Labs' documentation, not Instagram's article,** which could not be opened. Approved by the owner on 2026-12-27.
- **Records an early switch left behind are gone for the whole test.** They count as "old" answers, like those of a replica that is behind.
- **A replay of a board with sharding opens at its databases,** because on a phone they start out of sight.

## Casual

- **Out of time is a loss,** also when the opponent did badly. The plan did not say, and a player who never submitted has no design to compare.
- **The clock runs on while a player is away.** Coming back goes on with the match. We read the 30 seconds to reconnect in `MVP.md` as meant for live matches, in Phase 4, where someone is waiting.
- **Nothing runs in the background.** A match that ran out of time is ended the next time its player opens Casual or the match.
- **The result comes right after submitting,** even if the opponent still seemed to be building. Its design is ready from the start, so waiting would be for show. When it looks busy or done comes from the seed.
- **A bot searches only with what players know.** Otherwise it would be ready for failures that nobody could see coming.
- **A bot first looks for one idea that clearly helps.** With only a few tries it often paid for changes that did nothing, and then lost to an untouched board on cost. If it finds nothing, it hands in the cheapest board that is just as good.
- **Hidden skill is the sum of what each match did to it,** never a number of its own, so it cannot count a match twice.
- **A test run is only used up by a board that can run.**
- **Cases take turns,** so nobody gets the same one twice in a row.
- **The board being built is kept in the browser,** under the id of its match, until that match is over. The match, the clock and the tests left are kept by the server.
- **Once a match is over on the screen, it stays over.** A status answer that comes late is ignored.
- **A match lost while away is shown in Casual** until the next match starts, instead of a list of old matches.
- **Saved designs of other players as opponents wait for Phase 3,** as in `MVP.md`.

## Daily Bug

- **The engine decides which fix is best,** the one with the highest score. A file never says so, and two equally good fixes stop the server from starting.
- **One day for everyone:** the date in UTC on the server, wherever the player is.
- **The first request of a day writes down its puzzle,** so adding puzzles changes the turns from the next day on, never today. The file of a puzzle that was used has to stay.
- **The day and the puzzle are sent with the answer,** so an old tab cannot use up today's try.
- **An answered puzzle is found by its id,** so nobody who has played sees another puzzle that day.
- **It gives a streak only.** No XP and no badge, because `MVP.md` lists nothing else for it.
- **No clock on the screen.** The 60 seconds are how big a puzzle should be, not a limit.
- **The broken board is shown breaking before the answer,** with its failures. They are the puzzle, not hidden traffic.

## Board

- **The board lays itself out**, one step for each move that traffic can make: down on a phone, to the right on a wide screen. Connecting never moves anything, and there is nothing to drag.
- **Users has one connection.** Connecting it somewhere else replaces the old one.
- **Unfinished boards are allowed.** The browser helps while editing, but only the server decides whether a design can run.
- **A replay keeps the design it was run with**, so later edits never change an old result.
- **The board is drawn at real size** and scrolls in its frame when it does not fit. It never shrinks below 12 px names and 72 px characters. Before this, a full board at 320 px had names about 7 px high.
- **Two ways to pick a connection:** tap its line, or tap both ends. Lines can be close together on a full board, but the ends never are.
- **Remove and Cancel take the place of Test and Submit**, so the board does not move between two taps.
- **A replay scrolls to trouble** when it starts out of sight.

## Look

- **Colours, sizes, scenery and five of the characters** come straight from the samples in `design/`. CDN, worker, read replica and object storage are new drawings in the same style.
- **Not taken from the samples:** arena, ranks and cache variants. They belong to later phases. The match timer, rival and limited tests came with Casual. The rate limiter came with Level 7. The clock in the bar shows the second of the replay instead.
- **The pages around the game stand in the landscape of the home page,** with its wooden signs, navy bars and gold buttons. The owner asked for it on 2026-12-30, because a small box in the middle of a blue page looked unfinished. The bars in the game use the same materials. The board and its parts stay as in the samples.
- **On a phone the white bar opens the story, traffic or results** over the board. On a wide screen they are always beside it.
- **Simulation has nine parts**, too many for one row on a phone, so there the tray folds away.
- **Fonts** are Bungee and Rubik, as in the samples, served by the app itself. Their licence is next to them.
- **With reduced motion on**, nothing moves by itself. Colours, faces and load bars still show the state.

## Ranked

- **2026-12-28: Phase 3 starts before the launch.** The owner put off the launch and its online checks.
- **Ranked is Casual with other rules,** in the same controller, screens and table. The table is still called `casual_match`, because renaming it would touch saved matches for no gain.
- **The rating is a sum,** 800 plus the change saved with each match, and not a number of its own. The change is written by the statement that ends the match, so a repeated request cannot count twice.
- **One match at a time over both modes,** so nobody can leave a losing Ranked match open and play on.
- **A saved opponent is within 100 points, and never met twice,** because after one match the player has seen that design.
- **A loss costs three quarters of what Elo says.** `MVP.md` only says that it costs less than a win gives. The other numbers are first values too, until the fairness check.
- **Ranked bots have their own table.** With the Casual one, the bot at 800 points stopped after its first find and met the goal of "More players than planned" in 12 of 60 matches.
- **From 900 points, a bot with two equal scores keeps the faster design and not the cheaper one.** Saving money had made it sell the servers a hidden rush needs. Below 900 it still saves, or a new player's bot would be as good as the next one.
- **The case from longest ago comes next,** and not the number of matches played, because that gave the same case again whenever cases were added.
- **The two new cases have a tighter budget, $340,** so a player has to find the weak spot and cannot pay for every fix at once.
- **"Adding it all up again" has enough visible traffic for two servers.** With less, the strongest bot saved money on a server, failed the hidden rush and was worse than the weakest. It also starts with one server too many, so a stronger bot has something to improve.
- **An arena is left at exactly 50 points below its line,** so 850 drops and 851 stays. Every match keeps its arena, because the rating alone cannot say whether someone with 870 is on the way up or down.
- **Missing picks are drawn when the time is up,** as in Clash Royale, so nobody builds with two parts because of a slow connection.
- **NoSQL database and API gateway came with Arena 3,** because `MVP.md` unlocks them there and the pool needs about ten parts. A NoSQL read counts as two, or it would be better than the database at everything.
- **Bots belong to an arena.** The new ones can add a queue with its worker as one idea and see progress below a score of 1. Arena 1 keeps its search, because its calibration was finished.
- **A bot picks before it builds,** with less thinking than it builds with, and does not change its picks afterwards. A player cannot either.

## Friends and leaderboards

- **2026-12-28: checkpoint 6 before checkpoint 5.** The owner keeps the crate and Big Cache behind the student playtest, and this does not depend on it.
- **A challenge is a Casual match with `saved_from` set,** so it needs no new mode, screen or final test. The id of the match is the link. Other players never get to see such an id in a profile.
- **A challenge earns nothing,** or two friends, or one player with two browsers, could hand each other badges or the Supply Crate.
- **Friends have to say yes,** because friends see a private profile.
- **Profiles are public at first,** as `MVP.md` offers both and a leaderboard without names helps nobody. The sign-up page says so.
- **A leaderboard first ends Ranked matches that ran out of time,** or a player could keep a place by not coming back to a lost match.
- **The college list is an official one,** and not one we made up. It leaves out private and state colleges.

## Supply Crate and Big Cache

- **2026-12-28: the 30-student playtest no longer comes first.** The owner deferred it as a follow-up and took it off the list for checkpoint 5 and for closing Phase 3. It is still pending.
- **The crate is earned by the statement that ends the match,** with one row for each player. So a repeated request cannot earn two, and older wins never count, without a date anywhere.
- **It belongs to the guest id,** like all progress. Signing up claims that id, so the crate comes along and there is no second one.
- **The lobby links to a crate that is still closed,** because the result screen is the only place to open it.
- **Big Cache is a part of its own in `components.json`,** picked in place of Cache. The engine did not change, and saved designs with a Cache stay what they were.
- **Big Cache costs $140,** so on the case it is made for, the best design with it costs as much as the best one without. Items add options, not power.
- **In the fairness check both bots plan twice.** The Ranked bot looks at each case only briefly before it picks, too briefly to choose between two caches. Giving one of the plans Big Cache lets it choose without thinking longer than the other bot. The bots in real matches did not change and use Basic Cache.
- **Cards of a cache also say how much it has room for,** or nobody could tell the two apart, or see that 25,000 blocks do not fit.

## Live matches

- **The connection only says that something changed.** The page then asks for the match the usual way, so there is one place that decides what a player may see, and a lost message costs nothing.
- **One server keeps the queue and the connections in memory.** The match itself is in the database. After a restart everyone in a live match gets 30 new seconds. A second server would need a shared queue, and the free plan has one.
- **No new library.** The server that Spring Boot already brings speaks WebSocket.
- **The clock decides, not the timer.** Every request first brings a match up to date by the server's clock. A timer only makes sure that it also happens when nobody asks.
- **Quick-fire replaced "the cheaper one wins" for bots too,** because `MVP.md` leaves it out only for saved matches.
- **Winning because the other one left moves the rating but gives no badge and no crate** without a submitted design. Otherwise waiting would be a way to earn them.
- **An attack is a failure like any other for the engine.** So there is no second simulation for attacks, and practice and Solo give what they always gave.
- **Each of the two attacks is worth 10 points,** however much traffic there is meanwhile. Until 2026-12-29 both were counted together, so the one in busier seconds counted more. Matches that were over by then keep their score and result.
- **The engine gets one list of everything that anyone could have (`pool`),** apart from what this player may use. Before, the same design could behave differently for two players with different picks.
- **Rules that few cases need are in `extras`, and settings that few parts have in `special`.** Both can be missing, so older cases and saved designs did not change.
- **Parts named after a lesson are only offered in that lesson,** like in chapter 3. `MVP.md` names the parts of each arena, and those are all there.
- **From Arena 4 a bot thinks of two or three systems before it picks,** and builds on the best. More ideas alone did not help: it kept picking parts that do not work together.
- **Bots have built their boards already,** 12 for each case and strength, in `resources/bots`. On a tenth of a processor, the bot of Arena 7 took over 100 seconds to build one, and slowed down everyone else. Less thinking would have made it weaker. The price is that the same opponent can come twice, and that the files have to be written again after a change to the engine or the numbers. `BotBoardsTest` says when.
- **Those 12 are spread evenly from the worst to the best of 300,** or of 120 for bots that plan first. Twelve at random were up to 15 points stronger or weaker than the bot.

## Mistakes, explanations and stories

- **What went wrong is saved with the design, not worked out later.** Working it out for a profile would run ten final tests again, and a change to the numbers would rewrite the past. So matches from before 2026-12-30 have none.
- **Only matches in which two designs were compared count.** Running out of time says nothing about a design.
- **The pattern is always private,** also in a public profile. There is no setting for it.
- **Explain more is fixed text filled in with numbers from the review.** `MVP.md` allows an LLM here, but does not ask for one. It would cost money, and the review already has every fact.
- **A Solo review is asked for by the attempt's number.** Otherwise a second try could get the review of the first, and the server would review designs nobody submitted.
- **Stories live in the frontend.** Six links do not need a table, and a new one comes with the next version.

## Release

- **Host: Railway's trial**, from its own docs on 2026-12-27. It needs no card, does not sleep, keeps PostgreSQL on a volume, and gives 30 days or $5 of use, whichever ends first. App and database used about 230 MB here, which is about $2.30 a month. Once online they used about 370 MB, so expect $4 to $5 a month: the credit may only just last the 30 days.
- **After the trial** its Free plan may sleep, and Hobby is $5 a month. Nothing is upgraded without asking.
- **Not chosen:** Render sleeps and deletes a free database after 30 days. Northflank, Koyeb, Oracle and Google Cloud ask for a card. Azure for Students needs no card and lasts 12 months, but only for verified students, and we would run the server ourselves. It is the second choice.
- **The page is never kept by a browser**, while files with a hash in their name are kept for a year. Every file in the jar has the same date, so before this a returning player would never have seen an update.

- **2026-12-27: Railway is the Phase 1 demo, Render is the target for the full launch.** The owner decided this. Its plan and cost are checked and approved before launching.
- **2026-12-28: the full launch costs $0,** decided by the owner. Render Free for the app and Neon Free for the database, without a payment method. The price is a slow first visit after 15 idle minutes, and that the game stops for the rest of the month if a limit is reached.
- **Neon and not Render's own database,** because Render deletes a free one after 30 days.
- **The connection to Neon checks its certificate** with the list that comes with Java, so no certificate file has to be kept. `verify-full` alone looks for such a file and fails.
- **The `Dockerfile` starts the app once while building** and saves what Java worked out, and Java compiles in its quick way only. On a tenth of a processor this starts in 30 seconds instead of 108, and submitting is faster too. Both are part of Java.
- **2026-12-30: one person holds the accounts.** A free Render workspace cannot have a second member. So the owner deploys, or a friend does with a Render and a Neon account of their own. No password is shared.
- **No password reaches the image.** Render also offers the variables to the build, but the `Dockerfile` does not read them.

## Playtest

- **Put off on 2026-12-27.** The owner approved building Phase 2 first. The success criteria are the same and still open.
- **Deferred as a follow-up on 2026-12-28.** No phase waits for it any more. It is still pending.

- **A player is a guest id**, so one browser. The numbers come from the two tables already there, with nothing added to track people.
- **Whoever was a guest before the start is not counted.** That leaves out the owner and the release checks without deleting anything.
- **Replayed** means submitting a level again after finishing it. Trying again after a failed attempt is shown on its own line, because it says less about fun.
- **30 students cannot be proven by the data.** Students reply to the invitation, and the replies are counted by hand.
