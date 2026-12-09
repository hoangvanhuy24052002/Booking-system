-- Lets a GiST index compare plain columns (auditorium_id) next to ranges, for the exclusion constraint below
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    full_name     VARCHAR(100),
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE movies (
    id               BIGSERIAL PRIMARY KEY,
    title            VARCHAR(150) NOT NULL,
    description      VARCHAR(2000),
    genre            VARCHAR(60),
    duration_minutes INT          NOT NULL CHECK (duration_minutes BETWEEN 1 AND 600),
    rating           VARCHAR(10),
    poster_hue       INT          NOT NULL DEFAULT 220 CHECK (poster_hue BETWEEN 0 AND 359),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE auditoriums (
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(60) NOT NULL UNIQUE,
    seat_rows     INT         NOT NULL CHECK (seat_rows BETWEEN 1 AND 26),
    seats_per_row INT         NOT NULL CHECK (seats_per_row BETWEEN 1 AND 40)
);

-- The physical seats of a hall. They never change, whatever is showing.
CREATE TABLE seats (
    id            BIGSERIAL PRIMARY KEY,
    auditorium_id BIGINT     NOT NULL REFERENCES auditoriums (id) ON DELETE CASCADE,
    row_label     VARCHAR(2) NOT NULL,
    seat_number   INT        NOT NULL,
    UNIQUE (auditorium_id, row_label, seat_number)
);

CREATE TABLE showtimes (
    id            BIGSERIAL PRIMARY KEY,
    movie_id      BIGINT      NOT NULL REFERENCES movies (id),
    auditorium_id BIGINT      NOT NULL REFERENCES auditoriums (id),
    starts_at     TIMESTAMPTZ NOT NULL,
    ends_at       TIMESTAMPTZ NOT NULL,   -- start + running time + cleaning break
    price_cents   INT         NOT NULL CHECK (price_cents >= 0),
    CHECK (ends_at > starts_at),
    -- Safety net: the database itself refuses two showtimes in one hall at overlapping times
    CONSTRAINT showtimes_no_overlap
        EXCLUDE USING gist (auditorium_id WITH =, tstzrange(starts_at, ends_at) WITH &&)
);
CREATE INDEX idx_showtimes_starts_at ON showtimes (starts_at);

CREATE TABLE bookings (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    showtime_id  BIGINT      NOT NULL REFERENCES showtimes (id) ON DELETE CASCADE,
    status       VARCHAR(20) NOT NULL CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    total_cents  INT         NOT NULL CHECK (total_cents >= 0),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    cancelled_at TIMESTAMPTZ
);
CREATE INDEX idx_bookings_user ON bookings (user_id);
CREATE INDEX idx_bookings_showtime ON bookings (showtime_id);

-- Which seats a booking was for. Kept after cancelling, so the history stays readable.
CREATE TABLE booking_seats (
    booking_id BIGINT NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    seat_id    BIGINT NOT NULL REFERENCES seats (id),
    PRIMARY KEY (booking_id, seat_id)
);

-- Seat inventory: one row per seat per showtime. booking_id is NULL while the seat is free.
-- A booking locks these rows (SELECT ... FOR UPDATE), so two people can never get the same seat.
CREATE TABLE showtime_seats (
    id          BIGSERIAL PRIMARY KEY,
    showtime_id BIGINT NOT NULL REFERENCES showtimes (id) ON DELETE CASCADE,
    seat_id     BIGINT NOT NULL REFERENCES seats (id),
    booking_id  BIGINT REFERENCES bookings (id) ON DELETE SET NULL,
    UNIQUE (showtime_id, seat_id)
);
CREATE INDEX idx_showtime_seats_booking ON showtime_seats (booking_id);

-- Three halls with their seats (rows A, B, C, ...)
INSERT INTO auditoriums (name, seat_rows, seats_per_row)
VALUES ('Hall 1', 8, 12),
       ('Hall 2', 6, 10),
       ('Grand Hall', 10, 16);

INSERT INTO seats (auditorium_id, row_label, seat_number)
SELECT a.id, chr(64 + r), n
FROM auditoriums a,
     generate_series(1, a.seat_rows) AS r,
     generate_series(1, a.seats_per_row) AS n;
