package com.booking.booking;

import com.booking.booking.BookingDtos.BookingRequest;
import com.booking.booking.BookingDtos.BookingResponse;
import com.booking.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Tag(name = "Bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping("/api/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Reserve seats. 409 names any seat someone else got first.")
    public BookingResponse book(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody BookingRequest request) {
        return bookingService.book(user.id(), request);
    }

    @GetMapping("/api/bookings/mine")
    @Operation(summary = "My bookings, upcoming and past")
    public List<BookingResponse> mine(@AuthenticationPrincipal AuthUser user) {
        return bookingService.mine(user.id());
    }

    @PostMapping("/api/bookings/{id}/cancel")
    @Operation(summary = "Cancel one of my bookings before the showtime starts")
    public BookingResponse cancel(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return bookingService.cancel(id, user.id(), false);
    }

    @GetMapping("/api/admin/bookings")
    @Operation(summary = "All bookings, newest first (admin)")
    public List<BookingResponse> all(@RequestParam(required = false) BookingStatus status) {
        return bookingService.all(status);
    }

    @PostMapping("/api/admin/bookings/{id}/cancel")
    @Operation(summary = "Cancel any booking (admin)")
    public BookingResponse cancelAny(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return bookingService.cancel(id, user.id(), true);
    }
}
