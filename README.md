# Scale Rodeo

A 1v1 system design game. Right now: Solo Levels 1 to 5, where you build, test and submit your own designs, then get a review of what to change. In Simulation you set the traffic, build anything and break it while it runs. See [the plan](docs/PLAN.md) for what comes next.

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
