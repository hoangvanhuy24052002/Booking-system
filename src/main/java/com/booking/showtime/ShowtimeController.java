package com.booking.showtime;

import com.booking.security.AuthUser;
import com.booking.showtime.ShowtimeDtos.ShowtimeDetail;
import com.booking.showtime.ShowtimeDtos.ShowtimeRequest;
import com.booking.showtime.ShowtimeDtos.ShowtimeSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

@RestController
@Tag(name = "Showtimes")
public class ShowtimeController {

    private final ShowtimeService showtimeService;
    private final Clock clock;

    public ShowtimeController(ShowtimeService showtimeService, Clock clock) {
        this.showtimeService = showtimeService;
        this.clock = clock;
    }

    @GetMapping("/api/showtimes")
    @Operation(summary = "Showtimes starting in [from, to) with seats left (public). Defaults to the next 7 days.")
    public List<ShowtimeSummary> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        Instant start = from != null ? from : clock.instant();
        Instant end = to != null ? to : start.plus(Duration.ofDays(7));
        return showtimeService.list(start, end);
    }

    @GetMapping("/api/showtimes/{id}")
    @Operation(summary = "A showtime with its seat map (public; signed-in users see their own seats as MINE)")
    public ShowtimeDetail detail(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        return showtimeService.detail(id, user == null ? null : user.id());
    }

    @PostMapping("/api/admin/showtimes")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Schedule a showtime (admin). 409 if the hall is busy then.")
    public ShowtimeSummary create(@Valid @RequestBody ShowtimeRequest request) {
        return showtimeService.create(request);
    }

    @DeleteMapping("/api/admin/showtimes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a showtime without confirmed bookings (admin)")
    public void delete(@PathVariable Long id) {
        showtimeService.delete(id);
    }
}
