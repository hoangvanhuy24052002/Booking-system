package com.booking.showtime;

import com.booking.movie.Movie;
import com.booking.venue.Auditorium;
import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "showtimes")
public class Showtime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "movie_id")
    private Movie movie;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "auditorium_id")
    private Auditorium auditorium;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    /** When the hall is free again: start + running time + cleaning break. */
    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "price_cents", nullable = false)
    private int priceCents;

    protected Showtime() {
        // for JPA
    }

    public Showtime(Movie movie, Auditorium auditorium, Instant startsAt, Instant endsAt, int priceCents) {
        this.movie = movie;
        this.auditorium = auditorium;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.priceCents = priceCents;
    }

    public boolean hasStarted(Instant now) {
        return !startsAt.isAfter(now);
    }

    public Long getId() { return id; }
    public Movie getMovie() { return movie; }
    public Auditorium getAuditorium() { return auditorium; }
    public Instant getStartsAt() { return startsAt; }
    public Instant getEndsAt() { return endsAt; }
    public int getPriceCents() { return priceCents; }
}
