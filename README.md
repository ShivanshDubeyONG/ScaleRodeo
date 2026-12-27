# Scale Rodeo

A 1v1 system design game. Right now: Solo Levels 1 to 15, where you build, test and submit your own designs, then get a review of what to change. In Casual you get 5 minutes to build a better system than a bot. Daily Bug is one broken system a day, with one try to pick the best fix. Play Casual and Levels 1 to 5 as a guest, or sign up for the rest and to keep your progress, XP and badges. In Simulation, which also needs an account, you set the traffic, build your own system and break it while it runs. See [the plan](docs/PLAN.md) for what comes next.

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

**Phase 1 demo:** https://scale-rodeo-production.up.railway.app. It has no accounts yet. The full launch is planned on Render.

The `Dockerfile` builds the frontend and the app, for any host that builds from Git. These steps are for [Railway](https://railway.com), which needs no card for its 30-day trial.

1. Sign in with GitHub. In the account settings, set the region to Southeast Asia (Singapore).
2. Make a new project and add a PostgreSQL database. Keep its name, `Postgres`.
3. Add this GitHub repo to the project as a service, and give it these variables exactly as written. Railway fills in the values, so no password is ever copied.

   ```
   DATABASE_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}
   DATABASE_USER=${{Postgres.PGUSER}}
   DATABASE_PASSWORD=${{Postgres.PGPASSWORD}}
   ```

4. Leave Serverless off, so it never sleeps. Under Networking, generate a domain. That is the public link.

A push to `main` deploys again, and keeps the data, only if Railway's GitHub app has access to this repo. It does not yet, so new versions are deployed by hand. The Deployments page shows which commit is live, and can redeploy an older one. Do not push during the playtest unless something is broken.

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
