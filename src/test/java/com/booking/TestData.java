package com.booking;

import com.booking.movie.Movie;
import com.booking.movie.MovieRepository;
import com.booking.showtime.ShowtimeDtos.SeatRow;
import com.booking.showtime.ShowtimeDtos.ShowtimeRequest;
import com.booking.showtime.ShowtimeDtos.ShowtimeSummary;
import com.booking.showtime.ShowtimeSeatRepository;
import com.booking.showtime.ShowtimeService;
import com.booking.user.Role;
import com.booking.user.User;
import com.booking.user.UserRepository;
import com.booking.venue.Auditorium;
import com.booking.venue.AuditoriumRepository;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Builds test data through the real repositories and services. */
public class TestData {

    /** Every showtime gets its own 4-hour window, so tests never clash over a hall. */
    private static final AtomicInteger SLOT = new AtomicInteger();

    private final UserRepository users;
    private final MovieRepository movies;
    private final AuditoriumRepository auditoriums;
    private final ShowtimeService showtimeService;
    private final ShowtimeSeatRepository showtimeSeats;

    public TestData(UserRepository users, MovieRepository movies, AuditoriumRepository auditoriums,
                    ShowtimeService showtimeService, ShowtimeSeatRepository showtimeSeats) {
        this.users = users;
        this.movies = movies;
        this.auditoriums = auditoriums;
        this.showtimeService = showtimeService;
        this.showtimeSeats = showtimeSeats;
    }

    public Long user() {
        return users.save(new User("user-" + UUID.randomUUID() + "@test.local", "not-used", null, Role.USER)).getId();
    }

    public Movie movie(int minutes) {
        return movies.save(new Movie("Test movie " + UUID.randomUUID().toString().substring(0, 8),
                "", "Drama", minutes, "PG", 200));
    }

    public Auditorium hall() {
        return auditoriums.findAllByOrderByNameAsc().getFirst();
    }

    public Instant nextFreeSlot() {
        return Instant.now().truncatedTo(ChronoUnit.HOURS).plus(Duration.ofDays(2)).plus(Duration.ofHours(4L * SLOT.getAndIncrement()));
    }

    public ShowtimeSummary showtime() {
        return showtimeService.create(new ShowtimeRequest(movie(90).getId(), hall().getId(), nextFreeSlot(), 1200));
    }

    /** The first {@code count} seat ids of a showtime, in map order (A1, A2, ...). */
    public List<Long> seatIds(Long showtimeId, int count) {
        return showtimeSeats.findSeatMap(showtimeId).stream().limit(count).map(SeatRow::seatId).toList();
    }
}
