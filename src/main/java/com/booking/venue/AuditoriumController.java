package com.booking.venue;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Halls")
public class AuditoriumController {

    private final AuditoriumRepository auditoriums;

    public AuditoriumController(AuditoriumRepository auditoriums) {
        this.auditoriums = auditoriums;
    }

    @GetMapping("/api/auditoriums")
    @Transactional(readOnly = true)
    @Operation(summary = "All halls with their size (public)")
    public List<AuditoriumResponse> list() {
        return auditoriums.findAllByOrderByNameAsc().stream().map(AuditoriumResponse::from).toList();
    }

    public record AuditoriumResponse(Long id, String name, int seatRows, int seatsPerRow, int capacity) {
        static AuditoriumResponse from(Auditorium a) {
            return new AuditoriumResponse(a.getId(), a.getName(), a.getSeatRows(), a.getSeatsPerRow(), a.capacity());
        }
    }
}
