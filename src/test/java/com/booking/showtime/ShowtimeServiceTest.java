package com.booking.showtime;

import com.booking.booking.BookingRepository;
import com.booking.booking.BookingStatus;
import com.booking.common.BadRequestException;
import com.booking.common.ConflictException;
import com.booking.movie.Movie;
import com.booking.movie.MovieRepository;
import com.booking.showtime.ShowtimeDtos.ShowtimeRequest;
import com.booking.showtime.ShowtimeDtos.ShowtimeSummary;
import com.booking.venue.Auditorium;
import com.booking.venue.AuditoriumRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShowtimeServiceTest {

    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00Z");
    private static final Instant START = Instant.parse("2030-01-03T18:00:00Z");

    @Mock private ShowtimeRepository showtimes;
    @Mock private ShowtimeSeatRepository showtimeSeats;
    @Mock private MovieRepository movies;
    @Mock private AuditoriumRepository auditoriums;
    @Mock private BookingRepository bookings;

    private ShowtimeService service;
    private Movie movie;
    private Auditorium hall;

    @BeforeEach
    void setUp() {
        service = new ShowtimeService(showtimes, showtimeSeats, movies, auditoriums, bookings, Clock.fixed(NOW, ZoneOffset.UTC));
        movie = withId(new Movie("Neon Orchard", null, null, 100, "PG-13", 288), 2L);
        hall = withId(new Auditorium("Hall 1", 8, 12), 1L);
    }

    @Test
    void create_locksTheHall_blocksRunningTimePlusCleaning_andCreatesSeatInventory() {
        when(movies.findById(2L)).thenReturn(Optional.of(movie));
        when(auditoriums.lockById(1L)).thenReturn(Optional.of(hall));
        when(showtimes.saveAndFlush(any(Showtime.class))).thenAnswer(inv -> withId(inv.getArgument(0), 50L));

        ShowtimeSummary result = service.create(new ShowtimeRequest(2L, 1L, START, 1300));

        Instant expectedEnd = START.plus(Duration.ofMinutes(100)).plus(ShowtimeService.CLEANING_BREAK);
        assertThat(result.endsAt()).isEqualTo(expectedEnd);
        assertThat(result.seatsLeft()).isEqualTo(96);
        InOrder order = inOrder(auditoriums, showtimes, showtimeSeats);
        order.verify(auditoriums).lockById(1L);
        order.verify(showtimes).existsOverlapping(1L, START, expectedEnd);
        order.verify(showtimes).saveAndFlush(any(Showtime.class));
        order.verify(showtimeSeats).createInventory(50L, 1L);
    }

    @Test
    void create_whenTheHallIsBusy_conflict() {
        when(movies.findById(2L)).thenReturn(Optional.of(movie));
        when(auditoriums.lockById(1L)).thenReturn(Optional.of(hall));
        when(showtimes.existsOverlapping(any(), any(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.create(new ShowtimeRequest(2L, 1L, START, 1300)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Hall 1");
        verify(showtimes, never()).saveAndFlush(any());
    }

    @Test
    void create_inThePast_badRequest() {
        assertThatThrownBy(() -> service.create(new ShowtimeRequest(2L, 1L, NOW.minusSeconds(1), 1300)))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(auditoriums, showtimes);
    }

    @Test
    void delete_withTicketsSold_conflict() {
        Showtime showtime = withId(new Showtime(movie, hall, START, START.plusSeconds(7200), 1300), 50L);
        when(showtimes.lockById(50L)).thenReturn(Optional.of(showtime));
        when(bookings.existsByShowtimeIdAndStatus(50L, BookingStatus.CONFIRMED)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(50L)).isInstanceOf(ConflictException.class);
        verify(showtimes, never()).delete(any());
    }

    @Test
    void list_rejectsHugeRanges() {
        assertThatThrownBy(() -> service.list(NOW, NOW.plus(Duration.ofDays(60))))
                .isInstanceOf(BadRequestException.class);
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}
