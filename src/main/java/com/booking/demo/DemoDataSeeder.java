package com.booking.demo;

import com.booking.booking.BookingDtos.BookingRequest;
import com.booking.booking.BookingService;
import com.booking.common.ConflictException;
import com.booking.movie.Movie;
import com.booking.movie.MovieRepository;
import com.booking.showtime.ShowtimeDtos.SeatRow;
import com.booking.showtime.ShowtimeDtos.ShowtimeRequest;
import com.booking.showtime.ShowtimeDtos.ShowtimeSummary;
import com.booking.showtime.ShowtimeRepository;
import com.booking.showtime.ShowtimeSeatRepository;
import com.booking.showtime.ShowtimeService;
import com.booking.user.Role;
import com.booking.user.User;
import com.booking.user.UserRepository;
import com.booking.venue.Auditorium;
import com.booking.venue.AuditoriumRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.*;

/**
 * Fills a fresh install with movies and keeps the next 7 days scheduled, with some seats already
 * sold so the seat maps look like a real evening. Goes through the same services as the API.
 * Turn off with DEMO_DATA=false.
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "app.demo-data.enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final int DAYS_AHEAD = 7;
    private static final List<LocalTime> SLOTS =
            List.of(LocalTime.of(11, 0), LocalTime.of(14, 15), LocalTime.of(17, 30), LocalTime.of(20, 45));
    private static final String GUESTS_EMAIL = "guests@marquee.local";

    private final MovieRepository movies;
    private final AuditoriumRepository auditoriums;
    private final ShowtimeRepository showtimes;
    private final ShowtimeSeatRepository showtimeSeats;
    private final ShowtimeService showtimeService;
    private final BookingService bookingService;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final ZoneId zone;

    public DemoDataSeeder(MovieRepository movies, AuditoriumRepository auditoriums, ShowtimeRepository showtimes,
                          ShowtimeSeatRepository showtimeSeats, ShowtimeService showtimeService,
                          BookingService bookingService, UserRepository users, PasswordEncoder passwordEncoder,
                          Clock clock, @Value("${app.demo-data.timezone:UTC}") String timezone) {
        this.movies = movies;
        this.auditoriums = auditoriums;
        this.showtimes = showtimes;
        this.showtimeSeats = showtimeSeats;
        this.showtimeService = showtimeService;
        this.bookingService = bookingService;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.zone = ZoneId.of(timezone);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (movies.count() == 0) {
            seedMovies();
        }
        List<Movie> lineup = movies.findAllByOrderByTitleAsc();
        List<Auditorium> halls = auditoriums.findAllByOrderByNameAsc();
        if (lineup.isEmpty() || halls.isEmpty()) {
            return;
        }
        Long guestsId = guestsAccount();

        LocalDate today = LocalDate.now(clock.withZone(zone));
        int created = 0;
        for (int day = 0; day < DAYS_AHEAD; day++) {
            LocalDate date = today.plusDays(day);
            Instant dayStart = date.atStartOfDay(zone).toInstant();
            Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();
            if (!showtimes.findStartingBetween(dayStart, dayEnd).isEmpty()) {
                continue; // this day is already planned
            }
            created += scheduleDay(date, lineup, halls, guestsId);
        }
        if (created > 0) {
            log.info("Demo data: scheduled {} showtimes (times in {})", created, zone);
        }
    }

    private int scheduleDay(LocalDate date, List<Movie> lineup, List<Auditorium> halls, Long guestsId) {
        int created = 0;
        Instant now = clock.instant();
        for (int h = 0; h < halls.size(); h++) {
            Auditorium hall = halls.get(h);
            for (int s = 0; s < SLOTS.size(); s++) {
                Instant start = date.atTime(SLOTS.get(s)).atZone(zone).toInstant();
                if (!start.isAfter(now.plus(Duration.ofMinutes(10)))) {
                    continue;
                }
                Movie movie = lineup.get((date.getDayOfYear() + h * 2 + s) % lineup.size());
                int price = (s >= 2 ? 1450 : 1150) + (hall.capacity() > 120 ? 300 : 0);
                try {
                    ShowtimeSummary showtime = showtimeService.create(
                            new ShowtimeRequest(movie.getId(), hall.getId(), start, price));
                    sellSomeSeats(showtime.id(), guestsId);
                    created++;
                } catch (ConflictException e) {
                    // an admin already put something in this slot
                }
            }
        }
        return created;
    }

    /** Books little groups of neighbouring seats, filling 10-60% of the hall. */
    private void sellSomeSeats(Long showtimeId, Long guestsId) {
        Random random = new Random(showtimeId * 7919);
        List<SeatRow> seats = showtimeSeats.findSeatMap(showtimeId);
        int target = (int) (seats.size() * (0.10 + random.nextDouble() * 0.50));
        Set<Long> sold = new HashSet<>();
        for (int attempt = 0; attempt < 200 && sold.size() < target; attempt++) {
            int first = random.nextInt(seats.size());
            int groupSize = 1 + random.nextInt(4);
            List<Long> group = new ArrayList<>();
            for (int i = first; i < seats.size() && group.size() < groupSize; i++) {
                SeatRow seat = seats.get(i);
                if (!seat.rowLabel().equals(seats.get(first).rowLabel()) || sold.contains(seat.seatId())) {
                    break;
                }
                group.add(seat.seatId());
            }
            if (group.isEmpty()) {
                continue;
            }
            bookingService.book(guestsId, new BookingRequest(showtimeId, group));
            sold.addAll(group);
        }
    }

    /** The account that "owns" the demo audience. Its password is random, so nobody can sign in as it. */
    private Long guestsAccount() {
        return users.findByEmail(GUESTS_EMAIL).orElseGet(() -> users.save(new User(GUESTS_EMAIL,
                passwordEncoder.encode(UUID.randomUUID().toString()), "Other moviegoers", Role.USER))).getId();
    }

    private void seedMovies() {
        movies.saveAll(List.of(
                new Movie("The Last Lighthouse",
                        "A keeper on a storm-cut island finds a logbook written in her own handwriting, dated forty years from now.",
                        "Mystery · Drama", 118, "PG-13", 205),
                new Movie("Neon Orchard",
                        "In a city where fruit is grown in towers of light, a night-shift botanist uncovers what the harvest is really feeding.",
                        "Sci-Fi", 132, "PG-13", 288),
                new Movie("Paper Kites",
                        "Two siblings fold a kite from their grandfather's letters, and it carries them across a summer they'll never forget.",
                        "Animation · Family", 96, "G", 38),
                new Movie("Midnight Ferry",
                        "Seven strangers, one crossing, and a passenger list with eight names on it.",
                        "Thriller", 124, "R", 352),
                new Movie("Salt & Thunder",
                        "A washed-up sailing champion gets one last race, a stolen boat and a crew that has never seen the sea.",
                        "Adventure", 141, "PG-13", 168),
                new Movie("A Quiet Kind of Brave",
                        "A bakery, a broken oven and two rivals forced to share one kitchen for the town's hundredth fair.",
                        "Romance · Comedy", 104, "PG", 322)));
    }
}
