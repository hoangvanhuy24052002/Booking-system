package com.booking.movie;

import com.booking.common.ConflictException;
import com.booking.common.NotFoundException;
import com.booking.movie.MovieDtos.MovieRequest;
import com.booking.movie.MovieDtos.MovieResponse;
import com.booking.showtime.ShowtimeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class MovieService {

    private static final int DEFAULT_HUE = 220;

    private final MovieRepository movies;
    private final ShowtimeRepository showtimes;

    public MovieService(MovieRepository movies, ShowtimeRepository showtimes) {
        this.movies = movies;
        this.showtimes = showtimes;
    }

    @Transactional(readOnly = true)
    public List<MovieResponse> list() {
        return movies.findAllByOrderByTitleAsc().stream().map(MovieResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public MovieResponse get(Long id) {
        return MovieResponse.from(find(id));
    }

    @Transactional
    public MovieResponse create(MovieRequest r) {
        Movie movie = new Movie(r.title().trim(), blankToNull(r.description()), blankToNull(r.genre()),
                r.durationMinutes(), blankToNull(r.rating()), r.posterHue() == null ? DEFAULT_HUE : r.posterHue());
        return MovieResponse.from(movies.save(movie));
    }

    /** Changing the running time doesn't move showtimes that are already scheduled. */
    @Transactional
    public MovieResponse update(Long id, MovieRequest r) {
        Movie movie = find(id);
        movie.update(r.title().trim(), blankToNull(r.description()), blankToNull(r.genre()),
                r.durationMinutes(), blankToNull(r.rating()), r.posterHue() == null ? movie.getPosterHue() : r.posterHue());
        return MovieResponse.from(movie);
    }

    @Transactional
    public void delete(Long id) {
        Movie movie = find(id);
        if (showtimes.existsByMovieId(id)) {
            throw new ConflictException("Delete this movie's showtimes first");
        }
        movies.delete(movie);
    }

    private Movie find(Long id) {
        return movies.findById(id).orElseThrow(() -> new NotFoundException("Movie " + id + " not found"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
