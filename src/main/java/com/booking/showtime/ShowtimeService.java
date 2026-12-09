package com.booking.showtime;

import com.booking.booking.BookingRepository;
import com.booking.booking.BookingStatus;
import com.booking.common.BadRequestException;
import com.booking.common.ConflictException;
import com.booking.common.NotFoundException;
import com.booking.movie.Movie;
import com.booking.movie.MovieDtos.MovieResponse;
import com.booking.movie.MovieRepository;
import com.booking.showtime.ShowtimeDtos.*;
import com.booking.venue.Auditorium;
import com.booking.venue.AuditoriumRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ShowtimeService {

    /** Time to clean the hall between two showings. */
    public static final Duration CLEANING_BREAK = Duration.ofMinutes(15);
    private static final Duration MAX_RANGE = Duration.ofDays(31);

    private final ShowtimeRepository showtimes;
    private final ShowtimeSeatRepository showtimeSeats;
    private final MovieRepository movies;
    private final AuditoriumRepository auditoriums;
    private final BookingRepository bookings;
    private final Clock clock;

    public ShowtimeService(ShowtimeRepository showtimes, ShowtimeSeatRepository showtimeSeats, MovieRepository movies,
                           AuditoriumRepository auditoriums, BookingRepository bookings, Clock clock) {
        this.showtimes = showtimes;
        this.showtimeSeats = showtimeSeats;
        this.movies = movies;
        this.auditoriums = auditoriums;
        this.bookings = bookings;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ShowtimeSummary> list(Instant from, Instant to) {
        if (!to.isAfter(from)) {
            throw new BadRequestException("'to' must be after 'from'");
        }
        if (Duration.between(from, to).compareTo(MAX_RANGE) > 0) {
            throw new BadRequestException("Ask for at most 31 days at a time");
        }
        List<Showtime> found = showtimes.findStartingBetween(from, to);
        if (found.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> free = showtimeSeats.countFreeSeats(found.stream().map(Showtime::getId).toList()).stream()
                .collect(Collectors.toMap(FreeSeatCount::showtimeId, FreeSeatCount::free));
        return found.stream().map(s -> ShowtimeSummary.from(s, free.getOrDefault(s.getId(), 0L))).toList();
    }

    /** The seat map. {@code viewerId} (may be null) lets the viewer's own seats show as MINE. */
    @Transactional(readOnly = true)
    public ShowtimeDetail detail(Long id, Long viewerId) {
        Showtime showtime = showtimes.findDetailed(id)
                .orElseThrow(() -> new NotFoundException("Showtime " + id + " not found"));
        List<SeatView> seats = showtimeSeats.findSeatMap(id).stream().map(row -> new SeatView(
                row.seatId(), row.rowLabel(), row.seatNumber(), statusFor(row, viewerId))).toList();
        long free = seats.stream().filter(s -> s.status() == SeatStatus.AVAILABLE).count();
        Auditorium hall = showtime.getAuditorium();
        return new ShowtimeDetail(ShowtimeSummary.from(showtime, free), MovieResponse.from(showtime.getMovie()),
                hall.getSeatRows(), hall.getSeatsPerRow(), !showtime.hasStarted(clock.instant()), seats);
    }

    /**
     * Schedules a showing. The hall row is locked first, so two admins adding overlapping showtimes to
     * the same hall at the same moment are handled in turn and the second one sees the first.
     * The showtimes_no_overlap exclusion constraint in the database backs this up.
     */
    @Transactional
    public ShowtimeSummary create(ShowtimeRequest request) {
        if (!request.startsAt().isAfter(clock.instant())) {
            throw new BadRequestException("A showtime must start in the future");
        }
        Movie movie = movies.findById(request.movieId())
                .orElseThrow(() -> new NotFoundException("Movie " + request.movieId() + " not found"));
        Auditorium hall = auditoriums.lockById(request.auditoriumId())
                .orElseThrow(() -> new NotFoundException("Hall " + request.auditoriumId() + " not found"));

        Instant start = request.startsAt();
        Instant end = start.plus(Duration.ofMinutes(movie.getDurationMinutes())).plus(CLEANING_BREAK);
        if (showtimes.existsOverlapping(hall.getId(), start, end)) {
            throw new ConflictException(hall.getName() + " is already booked for part of that time");
        }

        Showtime showtime = showtimes.saveAndFlush(new Showtime(movie, hall, start, end, request.priceCents()));
        showtimeSeats.createInventory(showtime.getId(), hall.getId());
        return ShowtimeSummary.from(showtime, hall.capacity());
    }

    /**
     * Removes a showtime nobody holds tickets for. The exclusive lock waits for bookings in progress
     * (they hold a share lock on this row), so the check below sees them and none can slip in after it.
     */
    @Transactional
    public void delete(Long id) {
        Showtime showtime = showtimes.lockById(id)
                .orElseThrow(() -> new NotFoundException("Showtime " + id + " not found"));
        if (bookings.existsByShowtimeIdAndStatus(id, BookingStatus.CONFIRMED)) {
            throw new ConflictException("People hold tickets for this showtime. Cancel their bookings first.");
        }
        showtimes.delete(showtime);
    }

    private static SeatStatus statusFor(SeatRow row, Long viewerId) {
        if (row.bookingId() == null) {
            return SeatStatus.AVAILABLE;
        }
        return viewerId != null && viewerId.equals(row.bookingUserId()) ? SeatStatus.MINE : SeatStatus.TAKEN;
    }
}
