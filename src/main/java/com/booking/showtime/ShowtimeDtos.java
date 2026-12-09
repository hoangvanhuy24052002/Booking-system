package com.booking.showtime;

import com.booking.movie.MovieDtos.MovieResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;

public final class ShowtimeDtos {

    private ShowtimeDtos() {
    }

    public record ShowtimeRequest(
            @NotNull Long movieId,
            @NotNull Long auditoriumId,
            @NotNull Instant startsAt,
            @NotNull @Min(0) @Max(100_000) Integer priceCents) {
    }

    public record ShowtimeSummary(Long id, Long movieId, String movieTitle, int posterHue, int durationMinutes,
                                  Long auditoriumId, String auditoriumName,
                                  Instant startsAt, Instant endsAt, int priceCents,
                                  long seatsLeft, int capacity) {
        static ShowtimeSummary from(Showtime s, long seatsLeft) {
            return new ShowtimeSummary(s.getId(), s.getMovie().getId(), s.getMovie().getTitle(),
                    s.getMovie().getPosterHue(), s.getMovie().getDurationMinutes(),
                    s.getAuditorium().getId(), s.getAuditorium().getName(),
                    s.getStartsAt(), s.getEndsAt(), s.getPriceCents(), seatsLeft, s.getAuditorium().capacity());
        }
    }

    public enum SeatStatus { AVAILABLE, TAKEN, MINE }

    public record SeatView(Long id, String row, int number, SeatStatus status) {
    }

    public record ShowtimeDetail(ShowtimeSummary showtime, MovieResponse movie,
                                 int seatRows, int seatsPerRow, boolean bookable, List<SeatView> seats) {
    }

    /** Query result: one seat of the map and the booking holding it, if any. */
    public record SeatRow(Long seatId, String rowLabel, int seatNumber, Long bookingId, Long bookingUserId) {
    }

    /** Query result: free seats per showtime. */
    public record FreeSeatCount(Long showtimeId, Long free) {
    }
}
