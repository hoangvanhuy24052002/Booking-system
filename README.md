# Marquee: cinema seat booking

A movie-ticket booking system built with **Spring Boot 3, PostgreSQL, JPA and Flyway**. You can browse showtimes, pick seats on a live seat map, reserve them and cancel. Admins manage movies, showtimes and bookings.

The interesting part is the guarantee: **two people can never get the same seat**, even when they click at exactly the same moment. The test suite proves it against a real database.

**Live demo:** [marquee-booking.vercel.app](https://marquee-booking.vercel.app)

![stack](https://img.shields.io/badge/Java-21-orange) ![stack](https://img.shields.io/badge/Spring%20Boot-3.5-6db33f) ![stack](https://img.shields.io/badge/PostgreSQL-16-336791) ![stack](https://img.shields.io/badge/tests-JUnit%205%20·%20Mockito%20·%20Testcontainers-blue)

![Marquee home page: featured movie, a 7-day date strip and showtimes with seats left](docs/ui-home.png)

## Screenshots

| Pick your seats | 20 requests, one seat: exactly one wins |
|---|---|
| ![Seat map with three seats picked and the price summary](docs/ui-seats.png) | ![Admin race test: 1 request booked the seat, 19 got 409 Conflict](docs/ui-race.png) |
| **Your tickets** | **Admin: schedule showtimes** |
| ![My tickets page with a confirmed booking](docs/ui-tickets.png) | ![Admin schedule with the new-showtime form and next 14 days, with seats sold per showtime](docs/ui-admin.png) |

<p align="center"><img src="docs/ui-mobile.png" alt="Seat map on a phone" width="300"></p>

## Run it

**Windows:** double-click `run.cmd`, or run `.\run.ps1` in PowerShell. You need [Docker Desktop](https://www.docker.com/products/docker-desktop/).

The script starts Docker, builds the app and opens **http://localhost:8081**. It also prints the admin email and password, which it generates once and keeps in `.env`.

```powershell
.\run.ps1 -Stop     # stop (data is kept)
.\run.ps1 -Logs     # follow the app log
.\run.ps1 -Reset    # stop and wipe the database
```

**Other systems:**

```bash
JWT_SECRET=$(openssl rand -base64 32) ADMIN_EMAIL=admin@marquee.local ADMIN_PASSWORD=change-me \
  docker compose --profile app up --build
```

To put it online (Vercel + Neon, Render or any container host), see [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

On first start, the app seeds six movies and fills the next 7 days with showtimes in three halls. Some seats are already sold, so the maps look realistic. Set `DEMO_DATA=false` to start empty.

## Features

| Who | Can |
|---|---|
| Anyone | Browse the week by day, see seats left per showtime, open a live seat map (it refreshes every 4 s) |
| Signed-in user | Reserve 1–10 seats at once (all or nothing), see upcoming and past tickets, cancel before the show starts |
| Admin | Add, edit and delete movies; schedule showtimes (overlaps refused); see and cancel any booking; run the **race test** |

The **race test** (Admin → Race test) fires 2–40 simultaneous `POST /api/bookings` requests for one seat from your browser. You watch one come back `201` and the rest `409`:

![Race test result: request #4 got 201 Booked, the other 19 got 409 Taken](docs/ui-race.png)

## How double booking is prevented

### Data model

```
auditoriums 1─* seats                  (physical seats: Hall 1, row C, seat 7)
movies      1─* showtimes *─1 auditoriums
showtimes   1─* showtime_seats *─1 seats      ← one row per seat per showtime: the thing that gets sold
showtime_seats *─0..1 bookings                (booking_id is NULL while the seat is free)
bookings    *─* seats  via booking_seats       (history: what a booking was for, kept after cancelling)
```

`showtime_seats` is the inventory. Creating a showtime inserts one row per seat in its hall (`INSERT … SELECT`). Reserving means setting `booking_id` on those rows.

### Reserving (`BookingService.book`)

All of this runs in one transaction:

1. **Share-lock the showtime** (`SELECT … FOR SHARE`). Other bookings aren't blocked, but the showtime can't be deleted mid-booking.
2. **Lock the requested seat rows**: `SELECT … FROM showtime_seats WHERE showtime_id = ? AND seat_id IN (…) ORDER BY seat_id FOR UPDATE`.
3. **Check they're free after getting the lock**, then create the booking and set `booking_id`. Commit.

When a second request asks for the same seat, it waits at step 2. Once the first one commits, PostgreSQL hands it the *updated* row (under READ COMMITTED a locking read re-checks the latest version). It sees the seat is taken and returns **409** with the seat named.

Design choices worth talking about:

- **Lock only what you need.** Only the requested seat rows are locked, not the showtime. People picking different seats in the same showing don't wait for each other (tested: 12 parallel bookings for 12 different seats all succeed).
- **Lock in a fixed order.** Seats are always locked in ascending id order, so A1+A2 and A2+A3 requested at the same time can't deadlock. The test sends overlapping sets in mixed order and asserts every loser gets a clean "seat taken", never a deadlock error.
- **Check after locking, not before.** A "check, then write" without the lock is exactly the race we're preventing.

#### Alternatives I considered

| Approach | Why not (here) |
|---|---|
| Optimistic locking (`@Version`) | Works, but under a rush for one popular seat most requests fail late and must retry. Pessimistic locking makes them queue for milliseconds and answer correctly the first time. |
| Conditional update `UPDATE … SET booking_id = ? WHERE id IN (…) AND booking_id IS NULL` and check the row count | Also correct and lock-free in application code. I chose explicit locking because it lets the API report *which* seats were lost. |
| Unique constraint on (showtime, seat) in a bookings table | Good safety net, but cancelling then needs soft-delete plus a partial unique index. The per-seat inventory row is simpler. |
| `SERIALIZABLE` isolation | Correct, but every conflict becomes a serialization failure to retry, and the reason is lost. |

### Scheduling showtimes (`ShowtimeService.create`)

A hall can't host two showings at once. Each showtime blocks its hall for the running time plus a 15-minute clean-up.

- The service **locks the hall row** (`FOR UPDATE`) before checking for overlap, so two admins scheduling the same hall at once are handled one after the other.
- The database backs this up with an **exclusion constraint**. Even a raw SQL insert can't create an overlap:
  ```sql
  EXCLUDE USING gist (auditorium_id WITH =, tstzrange(starts_at, ends_at) WITH &&)
  ```

### Cancelling

Cancelling locks the booking row, so a double click, two tabs, or a user and an admin at once can only cancel it once (tested with 8 parallel cancels). It then frees the seats with a single `UPDATE`. Deleting a showtime takes an exclusive lock that waits for in-flight bookings, so a ticket can't be sold on a showtime that is being deleted.

## Tests

```bash
mvn verify      # needs Docker running (Testcontainers starts PostgreSQL 16)
```

| Suite | What it covers |
|---|---|
| `ConcurrentBookingTest` | 20 threads, one seat: exactly 1 winner · overlapping seat sets in mixed order: 1 winner, no deadlocks · 12 different seats: all succeed · 8 parallel cancels: 1 succeeds · 6 admins, same hall and time: 1 showtime · the DB constraint rejects overlaps on its own |
| `BookingApiIntegrationTest` | Public browsing, 401/403 rules, full reserve → seat map (MINE / TAKEN) → 409 → cancel → rebook flow, validation, admin scheduling and delete rules |
| `BookingServiceTest`, `ShowtimeServiceTest` | Mockito unit tests: lock order, pricing, refusal paths, "check after lock", hall locked before the overlap check |
| `JwtServiceTest`, `AuthServiceTest` | Tokens carry the role, expiry and tampering are rejected, sign-up can't grant admin |

The concurrency tests release every thread through a single `CountDownLatch`, so they really start together. Each thread uses its own transaction and DB connection.

**Sanity check:** with the `@Lock` annotation removed from `ShowtimeSeatRepository.lockSeats`, the "20 people, one seat" test fails. All 20 get the seat.

## API

Swagger UI: **http://localhost:8081/swagger-ui.html**. Errors use RFC 9457 problem details.

| Method | Path | Who |
|---|---|---|
| POST | `/api/auth/register`, `/api/auth/login` | anyone |
| GET | `/api/movies`, `/api/showtimes?from&to`, `/api/showtimes/{id}` (seat map), `/api/auditoriums` | anyone |
| POST | `/api/bookings` `{showtimeId, seatIds}` → 201, or 409 `{seats: ["C7"]}` | user |
| GET | `/api/bookings/mine` | user |
| POST | `/api/bookings/{id}/cancel` | owner |
| POST / PUT / DELETE | `/api/admin/movies[/{id}]` | admin |
| POST / DELETE | `/api/admin/showtimes[/{id}]` | admin |
| GET | `/api/admin/bookings?status=` · POST `/api/admin/bookings/{id}/cancel` | admin |

Admins come only from configuration (`ADMIN_EMAIL` / `ADMIN_PASSWORD`). Sign-up always creates a regular user, and the JWT carries the role.

## Project layout

```
src/main/java/com/booking/
  booking/    reserve, cancel, list (the locking lives here)
  showtime/   scheduling, seat map, seat inventory queries
  movie/  venue/  user/  auth/  security/   (JWT, roles)
  demo/       startup demo data
src/main/resources/
  db/migration/V1__init.sql   schema, constraints, halls and seats
  static/                     the web app (plain HTML/CSS/JS, no build step)
```

## Web Test Admin

ADMIN_LOGIN:    admin@marquee.local
ADMIN_PASSWORD:  123456789

## Author

**Hoang Van Huy (Harry)**, Java developer

- Portfolio: [huyhoang-port.vercel.app](https://huyhoang-port.vercel.app)
- GitHub: [hoangvanhuy24052002](https://github.com/hoangvanhuy24052002)
- LinkedIn: [vhuyh2405](https://www.linkedin.com/in/vhuyh2405)
