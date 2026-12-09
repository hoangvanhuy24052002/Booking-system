package com.booking.booking;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class BookingDtos {

    private BookingDtos() {
    }

    public record BookingRequest(
            @NotNull Long showtimeId,
            @NotEmpty @Size(max = BookingService.MAX_SEATS_PER_BOOKING,
                    message = "at most " + BookingService.MAX_SEATS_PER_BOOKING + " seats per booking")
            List<@NotNull Long> seatIds) {
    }

    public record BookingResponse(Long id, BookingStatus status,
                                  Long showtimeId, String movieTitle, int posterHue, String auditoriumName,
                                  Instant startsAt, List<String> seats, int totalCents,
                                  Instant createdAt, Instant cancelledAt,
                                  String userEmail, String userName) {
        public static BookingResponse from(Booking b) {
            var st = b.getShowtime();
            return new BookingResponse(b.getId(), b.getStatus(),
                    st.getId(), st.getMovie().getTitle(), st.getMovie().getPosterHue(), st.getAuditorium().getName(),
                    st.getStartsAt(), b.seatLabels(), b.getTotalCents(),
                    b.getCreatedAt(), b.getCancelledAt(),
                    b.getUser().getEmail(), b.getUser().getFullName());
        }
    }
}
