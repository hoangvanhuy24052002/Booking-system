package com.booking.booking;

import com.booking.booking.BookingDtos.BookingRequest;
import com.booking.booking.BookingDtos.BookingResponse;
import com.booking.common.BadRequestException;
import com.booking.common.ConflictException;
import com.booking.common.NotFoundException;
import com.booking.showtime.Showtime;
import com.booking.showtime.ShowtimeRepository;
import com.booking.showtime.ShowtimeSeat;
import com.booking.showtime.ShowtimeSeatRepository;
import com.booking.user.UserRepository;
import com.booking.venue.Seat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.TreeSet;

@Service
public class BookingService {

    public static final int MAX_SEATS_PER_BOOKING = 10;

    private final BookingRepository bookings;
    private final ShowtimeRepository showtimes;
    private final ShowtimeSeatRepository showtimeSeats;
    private final UserRepository users;
    private final Clock clock;

    public BookingService(BookingRepository bookings, ShowtimeRepository showtimes,
                          ShowtimeSeatRepository showtimeSeats, UserRepository users, Clock clock) {
        this.bookings = bookings;
        this.showtimes = showtimes;
        this.showtimeSeats = showtimeSeats;
        this.users = users;
        this.clock = clock;
    }

    /**
     * Reserves seats, all or nothing.
     * <ol>
     *   <li>Share-lock the showtime (it can't be deleted under us; other bookings aren't blocked).</li>
     *   <li>Lock the requested seat rows FOR UPDATE, in seat id order. Whoever comes second waits here.</li>
     *   <li>Check they are still free <em>after</em> getting the lock. Then assign them and commit.</li>
     * </ol>
     * The check and the write happen while holding the lock, so "two users click at once" ends with
     * exactly one booking and a 409 for everyone else.
     */
    @Transactional
    public BookingResponse book(Long userId, BookingRequest request) {
        // TreeSet: drops duplicates and sorts, matching the lock order
        TreeSet<Long> seatIds = new TreeSet<>(request.seatIds());
        if (seatIds.isEmpty() || seatIds.size() > MAX_SEATS_PER_BOOKING) {
            throw new BadRequestException("Choose between 1 and " + MAX_SEATS_PER_BOOKING + " seats");
        }

        Showtime showtime = showtimes.findForBooking(request.showtimeId())
                .orElseThrow(() -> new NotFoundException("Showtime " + request.showtimeId() + " not found"));
        if (showtime.hasStarted(clock.instant())) {
            throw new ConflictException("This showtime has already started");
        }

        List<ShowtimeSeat> locked = showtimeSeats.lockSeats(showtime.getId(), seatIds);
        if (locked.size() != seatIds.size()) {
            throw new BadRequestException("Some of those seats aren't in " + showtime.getAuditorium().getName());
        }

        List<ShowtimeSeat> taken = locked.stream().filter(ShowtimeSeat::isTaken).toList();
        if (!taken.isEmpty()) {
            throw new SeatsUnavailableException(
                    taken.stream().map(ss -> ss.getSeat().getId()).toList(),
                    taken.stream().map(ShowtimeSeat::getSeat).sorted(Booking.SEAT_ORDER).map(Seat::label).toList());
        }

        List<Seat> seats = locked.stream().map(ShowtimeSeat::getSeat).toList();
        Booking booking = bookings.save(new Booking(users.getReferenceById(userId), showtime, seats));
        locked.forEach(ss -> ss.assignTo(booking));
        return BookingResponse.from(booking);
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> mine(Long userId) {
        return bookings.findAllForUser(userId).stream().map(BookingResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> all(BookingStatus status) {
        return bookings.findAllWithDetails(status).stream().map(BookingResponse::from).toList();
    }

    /**
     * Cancels a booking and frees its seats. Users can cancel their own bookings until the showtime
     * starts; admins can cancel any booking at any time.
     */
    @Transactional
    public BookingResponse cancel(Long bookingId, Long actorId, boolean asAdmin) {
        Booking booking = bookings.lockById(bookingId)
                .orElseThrow(() -> new NotFoundException("Booking " + bookingId + " not found"));
        if (!asAdmin && !booking.getUser().getId().equals(actorId)) {
            // Don't reveal that other people's bookings exist
            throw new NotFoundException("Booking " + bookingId + " not found");
        }
        if (booking.isCancelled()) {
            throw new ConflictException("This booking is already cancelled");
        }
        Instant now = clock.instant();
        if (!asAdmin && booking.getShowtime().hasStarted(now)) {
            throw new ConflictException("This showtime has already started and can't be cancelled");
        }
        booking.cancel(now);
        showtimeSeats.release(booking.getId());
        return BookingResponse.from(booking);
    }
}
