package com.booking.movie;

import com.booking.movie.MovieDtos.MovieRequest;
import com.booking.movie.MovieDtos.MovieResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Tag(name = "Movies")
public class MovieController {

    private final MovieService movieService;

    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    @GetMapping("/api/movies")
    @Operation(summary = "All movies (public)")
    public List<MovieResponse> list() {
        return movieService.list();
    }

    @GetMapping("/api/movies/{id}")
    @Operation(summary = "One movie (public)")
    public MovieResponse get(@PathVariable Long id) {
        return movieService.get(id);
    }

    @PostMapping("/api/admin/movies")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a movie (admin)")
    public MovieResponse create(@Valid @RequestBody MovieRequest request) {
        return movieService.create(request);
    }

    @PutMapping("/api/admin/movies/{id}")
    @Operation(summary = "Edit a movie (admin)")
    public MovieResponse update(@PathVariable Long id, @Valid @RequestBody MovieRequest request) {
        return movieService.update(id, request);
    }

    @DeleteMapping("/api/admin/movies/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a movie that has no showtimes (admin)")
    public void delete(@PathVariable Long id) {
        movieService.delete(id);
    }
}
