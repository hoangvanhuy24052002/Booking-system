package com.booking;

import com.booking.booking.BookingDtos.BookingRequest;
import com.booking.booking.BookingDtos.BookingResponse;
import com.booking.booking.BookingRepository;
import com.booking.booking.BookingService;
import com.booking.booking.BookingStatus;
import com.booking.booking.SeatsUnavailableException;
import com.booking.common.ConflictException;
import com.booking.showtime.ShowtimeDtos.SeatRow;
import com.booking.showtime.ShowtimeDtos.ShowtimeRequest;
import com.booking.showtime.ShowtimeDtos.ShowtimeSummary;
import com.booking.showtime.ShowtimeSeatRepository;
import com.booking.showtime.ShowtimeService;
import com.booking.venue.Auditorium;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * "Two users click at once": many threads, released at the same instant, each with its own transaction,
 * against a real PostgreSQL. These tests fail if the row locking is removed.
 */
class ConcurrentBookingTest extends IntegrationTestBase {

    @Autowired private BookingService bookingService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private BookingRepository bookings;
    @Autowired private ShowtimeSeatRepository showtimeSeats;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TestData data;

    @Test
    void twentyPeopleClickTheSameSeat_exactlyOneGetsIt() throws Exception {
        ShowtimeSummary showtime = data.showtime();
        Long seat = data.seatIds(showtime.id(), 1).getFirst();
        List<Long> people = new ArrayList<>();
        for (int i = 0; i < 20; i++) people.add(data.user());

        List<Outcome<BookingResponse>> outcomes = runAllAtOnce(20,
                i -> bookingService.book(people.get(i), new BookingRequest(showtime.id(), List.of(seat))));

        List<BookingResponse> winners = successes(outcomes);
        assertThat(winners).hasSize(1);
        assertThat(failures(outcomes)).hasSize(19).allSatisfy(e -> assertThat(e).isInstanceOf(SeatsUnavailableException.class));

        // And the database agrees: one confirmed booking, and the seat belongs to it
        assertThat(bookings.countByShowtimeIdAndStatus(showtime.id(), BookingStatus.CONFIRMED)).isEqualTo(1);
        SeatRow row = seatRow(showtime.id(), seat);
        assertThat(row.bookingId()).isEqualTo(winners.getFirst().id());
    }

    @Test
    void overlappingSeatSetsInAnyOrder_oneWinner_andNoDeadlock() throws Exception {
        ShowtimeSummary showtime = data.showtime();
        List<Long> s = data.seatIds(showtime.id(), 3); // A1, A2, A3
        // Every request wants A2, plus a neighbour, listed in different orders
        List<List<Long>> requests = List.of(
                List.of(s.get(0), s.get(1)), List.of(s.get(1), s.get(0)),
                List.of(s.get(2), s.get(1)), List.of(s.get(1), s.get(2)));
        List<Long> people = new ArrayList<>();
        for (int i = 0; i < 16; i++) people.add(data.user());

        List<Outcome<BookingResponse>> outcomes = runAllAtOnce(16, i -> bookingService.book(
                people.get(i), new BookingRequest(showtime.id(), requests.get(i % requests.size()))));

        assertThat(successes(outcomes)).hasSize(1);
        // Every loser got a clean "seat taken", not a deadlock error from PostgreSQL
        assertThat(failures(outcomes)).hasSize(15).allSatisfy(e -> assertThat(e).isInstanceOf(SeatsUnavailableException.class));
    }

    @Test
    void differentSeatsInTheSameShowtime_allSucceedInParallel() throws Exception {
        ShowtimeSummary showtime = data.showtime();
        List<Long> seats = data.seatIds(showtime.id(), 12);
        List<Long> people = new ArrayList<>();
        for (int i = 0; i < 12; i++) people.add(data.user());

        List<Outcome<BookingResponse>> outcomes = runAllAtOnce(12,
                i -> bookingService.book(people.get(i), new BookingRequest(showtime.id(), List.of(seats.get(i)))));

        assertThat(successes(outcomes)).hasSize(12);
        assertThat(showtimeService.detail(showtime.id(), null).showtime().seatsLeft())
                .isEqualTo(showtime.capacity() - 12L);
    }

    @Test
    void cancellingTheSameBookingTwiceAtOnce_onlyOneCancels() throws Exception {
        ShowtimeSummary showtime = data.showtime();
        Long owner = data.user();
        BookingResponse booking = bookingService.book(owner,
                new BookingRequest(showtime.id(), data.seatIds(showtime.id(), 2)));

        List<Outcome<BookingResponse>> outcomes = runAllAtOnce(8,
                i -> bookingService.cancel(booking.id(), owner, false));

        assertThat(successes(outcomes)).hasSize(1);
        assertThat(failures(outcomes)).hasSize(7).allSatisfy(e -> assertThat(e).isInstanceOf(ConflictException.class));
        assertThat(showtimeService.detail(showtime.id(), null).showtime().seatsLeft()).isEqualTo(showtime.capacity());
    }

    @Test
    void twoAdminsScheduleTheSameHallAtOnce_onlyOneShowtimeIsCreated() throws Exception {
        Auditorium hall = data.hall();
        Long movieId = data.movie(100).getId();
        Instant start = data.nextFreeSlot();

        List<Outcome<ShowtimeSummary>> outcomes = runAllAtOnce(6, i -> showtimeService.create(
                new ShowtimeRequest(movieId, hall.getId(), start.plus(Duration.ofMinutes(5L * i)), 1000)));

        assertThat(successes(outcomes)).hasSize(1);
        assertThat(failures(outcomes)).hasSize(5).allSatisfy(e -> assertThat(e).isInstanceOf(ConflictException.class));
    }

    @Test
    void databaseRefusesOverlappingShowtimes_evenWhenTheServiceIsBypassed() {
        ShowtimeSummary existing = data.showtime();

        assertThatThrownBy(() -> jdbc.update("""
                        insert into showtimes (movie_id, auditorium_id, starts_at, ends_at, price_cents)
                        values (?, ?, ?, ?, 1000)""",
                existing.movieId(), existing.auditoriumId(),
                Timestamp.from(existing.startsAt().plus(Duration.ofMinutes(30))),
                Timestamp.from(existing.endsAt().plus(Duration.ofMinutes(30)))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("showtimes_no_overlap");
    }

    // ---------- helpers ----------

    private SeatRow seatRow(Long showtimeId, Long seatId) {
        return showtimeSeats.findSeatMap(showtimeId).stream().filter(r -> r.seatId().equals(seatId)).findFirst().orElseThrow();
    }

    record Outcome<T>(T value, Throwable error) {
    }

    /** Starts n tasks on n threads and releases them through one gate, so they really do run together. */
    static <T> List<Outcome<T>> runAllAtOnce(int n, IntFunction<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.apply(index);
                }));
            }
            ready.await();
            go.countDown();
            List<Outcome<T>> outcomes = new ArrayList<>();
            for (Future<T> f : futures) {
                try {
                    outcomes.add(new Outcome<>(f.get(60, TimeUnit.SECONDS), null));
                } catch (ExecutionException e) {
                    outcomes.add(new Outcome<>(null, e.getCause()));
                }
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    static <T> List<T> successes(List<Outcome<T>> outcomes) {
        return outcomes.stream().filter(o -> o.error() == null).map(Outcome::value).toList();
    }

    static List<Throwable> failures(List<? extends Outcome<?>> outcomes) {
        return outcomes.stream().map(Outcome::error).filter(e -> e != null).map(e -> (Throwable) e).toList();
    }
}
