package com.booking.movie;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class MovieDtos {

    private MovieDtos() {
    }

    public record MovieRequest(
            @NotBlank @Size(max = 150) String title,
            @Size(max = 2000) String description,
            @Size(max = 60) String genre,
            @Min(1) @Max(600) int durationMinutes,
            @Size(max = 10) String rating,
            @Min(0) @Max(359) Integer posterHue) {
    }

    public record MovieResponse(Long id, String title, String description, String genre,
                                int durationMinutes, String rating, int posterHue) {
        public static MovieResponse from(Movie m) {
            return new MovieResponse(m.getId(), m.getTitle(), m.getDescription(), m.getGenre(),
                    m.getDurationMinutes(), m.getRating(), m.getPosterHue());
        }
    }
}
