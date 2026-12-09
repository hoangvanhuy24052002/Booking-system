package com.booking.booking;

import com.booking.booking.BookingDtos.BookingRequest;
import com.booking.booking.BookingDtos.BookingResponse;
import com.booking.common.BadRequestException;
import com.booking.common.ConflictException;
import com.booking.common.NotFoundException;
import com.booking.movie.Movie;
import com.booking.showtime.Showtime;
import com.booking.showtime.ShowtimeRepository;
import com.booking.showtime.ShowtimeSeat;
import com.booking.showtime.ShowtimeSeatRepository;
import com.booking.user.Role;
import com.booking.user.User;
import com.booking.user.UserRepository;
import com.booking.venue.Auditorium;
import com.booking.venue.Seat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00Z");
    private static final Instant SHOW_START = Instant.parse("2030-01-02T19:00:00Z");

    @Mock private BookingRepository bookings;
    @Mock private ShowtimeRepository showtimes;
    @Mock private ShowtimeSeatRepository showtimeSeats;
    @Mock private UserRepository users;

    private BookingService service;
    private Showtime showtime;
    private User alice;
    private Seat a1, a2;

    @BeforeEach
    void setUp() {
        service = new BookingService(bookings, showtimes, showtimeSeats, users, Clock.fixed(NOW, ZoneOffset.UTC));
        Auditorium hall = withId(new Auditorium("Hall 1", 8, 12), 1L);
        Movie movie = withId(new Movie("Paper Kites", null, null, 96, "G", 38), 2L);
        showtime = withId(new Showtime(movie, hall, SHOW_START, SHOW_START.plusSeconds(3600 * 2), 1250), 3L);
        alice = withId(new User("alice@test.local", "hash", "Alice", Role.USER), 5L);
        a1 = withId(new Seat(hall, "A", 1), 11L);
        a2 = withId(new Seat(hall, "A", 2), 12L);
    }

    // ---------- book ----------

    @Test
    void book_assignsTheSeats_andChargesPerSeat() {
        ShowtimeSeat s1 = new ShowtimeSeat(showtime, a1);
        ShowtimeSeat s2 = new ShowtimeSeat(showtime, a2);
        when(showtimes.findForBooking(3L)).thenReturn(Optional.of(showtime));
        when(showtimeSeats.lockSeats(eq(3L), anyCollection())).thenReturn(List.of(s1, s2));
        when(users.getReferenceById(5L)).thenReturn(alice);
        when(bookings.save(any(Booking.class))).thenAnswer(inv -> withId(inv.getArgument(0), 100L));

        BookingResponse result = service.book(5L, new BookingRequest(3L, List.of(12L, 11L, 12L)));

        assertThat(result.totalCents()).isEqualTo(2 * 1250);
        assertThat(result.seats()).containsExactly("A1", "A2");
        assertThat(s1.getBooking()).isNotNull();
        assertThat(s2.getBooking()).isSameAs(s1.getBooking());
    }

    @Test
    void book_locksSeatsOnce_inAscendingIdOrder() {
        when(showtimes.findForBooking(3L)).thenReturn(Optional.of(showtime));
        when(showtimeSeats.lockSeats(eq(3L), anyCollection()))
                .thenReturn(List.of(new ShowtimeSeat(showtime, a1), new ShowtimeSeat(showtime, a2)));
        when(users.getReferenceById(5L)).thenReturn(alice);
        when(bookings.save(any(Booking.class))).thenAnswer(inv -> withId(inv.getArgument(0), 100L));

        service.book(5L, new BookingRequest(3L, List.of(12L, 11L, 12L)));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(showtimeSeats).lockSeats(eq(3L), ids.capture());
        assertThat(ids.getValue()).containsExactly(11L, 12L);
    }

    @Test
    void book_whenASeatIsAlreadyTaken_refusesAndNamesIt() {
        ShowtimeSeat free = new ShowtimeSeat(showtime, a1);
        ShowtimeSeat taken = new ShowtimeSeat(showtime, a2);
        taken.assignTo(withId(new Booking(alice, showtime, List.of(a2)), 99L));
        when(showtimes.findForBooking(3L)).thenReturn(Optional.of(showtime));
        when(showtimeSeats.lockSeats(eq(3L), anyCollection())).thenReturn(List.of(free, taken));

        assertThatThrownBy(() -> service.book(5L, new BookingRequest(3L, List.of(11L, 12L))))
                .isInstanceOfSatisfying(SeatsUnavailableException.class, e -> {
                    assertThat(e.getSeatLabels()).containsExactly("A2");
                    assertThat(e.getSeatIds()).containsExactly(12L);
                });
        verify(bookings, never()).save(any());
        assertThat(free.getBooking()).isNull();
    }

    @Test
    void book_afterTheShowtimeStarted_isRefusedBeforeLockingSeats() {
        Showtime started = withId(new Showtime(showtime.getMovie(), showtime.getAuditorium(),
                NOW.minusSeconds(60), NOW.plusSeconds(3600), 1000), 4L);
        when(showtimes.findForBooking(4L)).thenReturn(Optional.of(started));

        assertThatThrownBy(() -> service.book(5L, new BookingRequest(4L, List.of(11L))))
                .isInstanceOf(ConflictException.class).hasMessageContaining("started");
        verifyNoInteractions(showtimeSeats);
    }

    @Test
    void book_seatsFromAnotherHall_badRequest() {
        when(showtimes.findForBooking(3L)).thenReturn(Optional.of(showtime));
        when(showtimeSeats.lockSeats(eq(3L), anyCollection())).thenReturn(List.of(new ShowtimeSeat(showtime, a1)));

        assertThatThrownBy(() -> service.book(5L, new BookingRequest(3L, List.of(11L, 777L))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void book_tooManySeats_badRequest() {
        List<Long> eleven = List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L);
        assertThatThrownBy(() -> service.book(5L, new BookingRequest(3L, eleven)))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(showtimes, showtimeSeats);
    }

    @Test
    void book_unknownShowtime_notFound() {
        when(showtimes.findForBooking(42L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.book(5L, new BookingRequest(42L, List.of(11L))))
                .isInstanceOf(NotFoundException.class);
    }

    // ---------- cancel ----------

    @Test
    void cancel_ownBooking_marksItCancelled_andFreesTheSeats() {
        Booking booking = withId(new Booking(alice, showtime, List.of(a1, a2)), 100L);
        when(bookings.lockById(100L)).thenReturn(Optional.of(booking));

        BookingResponse result = service.cancel(100L, 5L, false);

        assertThat(result.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(booking.getCancelledAt()).isEqualTo(NOW);
        verify(showtimeSeats).release(100L);
    }

    @Test
    void cancel_someoneElsesBooking_looksLikeItDoesNotExist() {
        when(bookings.lockById(100L)).thenReturn(Optional.of(withId(new Booking(alice, showtime, List.of(a1)), 100L)));

        assertThatThrownBy(() -> service.cancel(100L, 6L, false)).isInstanceOf(NotFoundException.class);
        verify(showtimeSeats, never()).release(anyLong());
    }

    @Test
    void cancel_twice_conflict() {
        Booking booking = withId(new Booking(alice, showtime, List.of(a1)), 100L);
        booking.cancel(NOW);
        when(bookings.lockById(100L)).thenReturn(Optional.of(booking));

        assertThatThrownBy(() -> service.cancel(100L, 5L, false)).isInstanceOf(ConflictException.class);
    }

    @Test
    void cancel_afterStart_refusedForUser_butAllowedForAdmin() {
        Showtime started = withId(new Showtime(showtime.getMovie(), showtime.getAuditorium(),
                NOW.minusSeconds(60), NOW.plusSeconds(3600), 1000), 4L);
        when(bookings.lockById(100L)).thenAnswer(inv -> Optional.of(withId(new Booking(alice, started, List.of(a1)), 100L)));

        assertThatThrownBy(() -> service.cancel(100L, 5L, false)).isInstanceOf(ConflictException.class);
        assertThat(service.cancel(100L, 1L, true).status()).isEqualTo(BookingStatus.CANCELLED);
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}
