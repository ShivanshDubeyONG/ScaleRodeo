# Scale Rodeo

A 1v1 system design game. Right now: Solo Levels 1 to 25, where you build, test and submit your own designs, then get a review of what to change. In Casual you get 5 minutes to build a better system than another player, live. In Ranked you get 3 to 20 minutes, and the result moves your rating through seven arenas. From the third you pick your own parts, and from the fourth you attack each other's finished design. If nobody is there to play, a saved design or a bot stands in. Close matches go to three quick questions. Your first win in either earns a Supply Crate with Big Cache, a bigger and dearer cache you can pick there. It needs an account and a star at Level 5. Add friends, send them a finished Casual match as a challenge, and compare ratings on the leaderboards. Daily Bug is one broken system a day, with one try to pick the best fix. Play Casual and Levels 1 to 5 as a guest, or sign up for the rest and to keep your progress, XP and badges. In Simulation, which also needs an account, you set the traffic, build your own system and break it while it runs. See [the plan](docs/PLAN.md) for what comes next.

Needs Java 25, Node 22 and PostgreSQL 18. Commands are for PowerShell, from the project folder.

## First time only

Creates a database just for this project, on port 5433, open only to this computer. It lives in `.local/`, which Git ignores.

```powershell
$pg = "C:\Program Files\PostgreSQL\18\bin"
& "$pg\initdb.exe" -D .local\postgres -U scalerodeo -A trust -E UTF8
& "$pg\pg_ctl.exe" -D .local\postgres -o "-p 5433 -c listen_addresses=localhost" -l .local\postgres.log start
& "$pg\createdb.exe" -h localhost -p 5433 -U scalerodeo scalerodeo
& "$pg\createdb.exe" -h localhost -p 5433 -U scalerodeo scalerodeo_test
```

To use another PostgreSQL instead, set `DATABASE_URL`, `DATABASE_USER` and `DATABASE_PASSWORD`, and the same three names starting with `TEST_` for the tests.

## Run

Start the database if it is not running, for example after a restart:

```powershell
& "C:\Program Files\PostgreSQL\18\bin\pg_ctl.exe" -D .local\postgres -o "-p 5433 -c listen_addresses=localhost" -l .local\postgres.log start
```

Build the frontend, then start the app:

```powershell
cd frontend
npm install
npm run build
cd ..\backend
$env:DATABASE_URL = "jdbc:postgresql://localhost:5433/scalerodeo"
.\mvnw.cmd spring-boot:run
```

Open http://localhost:8080. The tables are created on first start. To play on a phone on the same Wi-Fi, open `http://<this computer's IP address>:8080`, and let Java through Windows Firewall if it asks.

While working on the frontend, keep the app running and use `npm run dev` in `frontend`, then open http://localhost:5173.

## Test

With the database running:

```powershell
cd backend
.\mvnw.cmd test
```

## Put it online

**Phase 1 demo:** https://scale-rodeo-production.up.railway.app. It has no accounts yet, stays as it is, and does not change when this repo does.

**The full game** runs for $0 on [Render](https://render.com) Free, with its database on [Neon](https://neon.com) Free, both in Singapore. Do not add a payment method to either. Then going over a limit can stop the game until the next month, but never costs money.

**1. The database.** In Neon, make a new project named `scale-rodeo`, in AWS Asia Pacific (Singapore). The region cannot be changed later. Press Connect, turn connection pooling off, because the app has its own, and keep the page open for the host, database, user and password.

**2. The app.** In Render, choose New, Web Service, and this GitHub repo. Give Render access to this repo only.

| Setting | Value |
|---|---|
| Name | `scale-rodeo` |
| Language | Docker |
| Branch | `main` |
| Region | Singapore |
| Instance type | Free |
| Auto-Deploy | Off |

Add three environment variables. Type them in Render only, never in a file here.

| Variable | Value |
|---|---|
| `DATABASE_URL` | `jdbc:postgresql://<host>/<database>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` |
| `DATABASE_USER` | the user from Neon |
| `DATABASE_PASSWORD` | the password from Neon |

Both options after the `?` are needed: they make the app check that it really talks to Neon. The address Neon shows starts with `postgresql://` and has the password in it. Do not paste that one.

**A new version:** push to `main`, then Manual Deploy, Deploy latest commit. Accounts, progress and sign-ins stay, because they are in Neon.

**The first visit is slow.** Render stops the app after 15 minutes without visitors. The next visitor sees Render's loading page, for about a minute by its own account. Open the link yourself a few minutes before showing it to people.

**Limits, read on 2026-12-28:**
- Render: 0.1 processor and 512 MB of memory, 750 hours, 5 GB of traffic and 500 minutes of building a month.
- Neon: 1 GB of data, 5 GB of traffic, and enough hours for the smallest size to be awake 400 hours a month. It is awake whenever the app is, so do not use a service that visits the page to keep it awake.
- Neon can go back 6 hours at most. There is no other backup.

## Playtest

**Before:** open the public link on every browser of your own and press Test once. Wait a minute, note the time, then send the invitation. Any browser that played before the start is never counted.

**Count,** as often as you like. It only reads. Sign in once with `railway login`. The first line reads the address of the read-only database user, without showing it:

```powershell
$env:PLAYTEST_DB = (railway variable list -p 2cea7818-ae97-4208-9f29-9bd6a676945d -e production -s Postgres --json | ConvertFrom-Json).READONLY_DATABASE_PUBLIC_URL
& "C:\Program Files\PostgreSQL\18\bin\psql.exe" -X -q $env:PLAYTEST_DB -v start="2027-01-10 18:00+05:30" -f playtest\counts.sql
```

Use your own start time. Add `-v finish="2027-01-20 18:00+05:30"` to end the window, and `-v excluded="<guest id>,<guest id>"` to leave out a browser you used later. Its id is the `guest` cookie, in the browser's developer tools.

**Read it:**

- A guest is one browser, not one person. A second device, a private window or an app's built-in browser makes one student count twice, and a shared laptop counts once.
- Opening the link without pressing Test or Submit leaves no trace. In a version with accounts, signing up before playing counts on the first line only.
- In a version with accounts, a player who signs in on a second device still counts once, and a browser that signs out and plays on counts as a new guest.
- So count the 30 students from their replies, and the 10 finishers from the last line under Players: finished all 5 levels, then replayed a finished level and beat it.
