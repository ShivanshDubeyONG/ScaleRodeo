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
- **One database per design** for now (`maxPerDesign`). Two separate databases would hold different data, and the parts that make that safe come later.
- **Traffic kinds:** only `READ` and `WRITE` exist until step 4 needs `static` and `slow task`.
- **Load bar limits** (70% and 95%) come from the design samples. Capacities do not: the samples show an app server handling more than a database, which would hide the Level 2 lesson.

## Backend

- **Test runs return no score**, because one without the hidden parts would mislead.
- **Extra fields are rejected**, so a submission carrying a score gets a 400.
- **A guest is created on the first test or submit**, not on opening the page.
- **Lesson and source are sent only after a submission**, since the lesson gives the answer away.
