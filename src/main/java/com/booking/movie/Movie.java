package com.booking.movie;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "movies")
public class Movie {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(length = 2000)
    private String description;

    @Column(length = 60)
    private String genre;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(length = 10)
    private String rating;

    /** Colour of the generated poster (0-359 on the colour wheel). */
    @Column(name = "poster_hue", nullable = false)
    private int posterHue;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Movie() {
        // for JPA
    }

    public Movie(String title, String description, String genre, int durationMinutes, String rating, int posterHue) {
        update(title, description, genre, durationMinutes, rating, posterHue);
    }

    public void update(String title, String description, String genre, int durationMinutes, String rating, int posterHue) {
        this.title = title;
        this.description = description;
        this.genre = genre;
        this.durationMinutes = durationMinutes;
        this.rating = rating;
        this.posterHue = posterHue;
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getGenre() { return genre; }
    public int getDurationMinutes() { return durationMinutes; }
    public String getRating() { return rating; }
    public int getPosterHue() { return posterHue; }
    public Instant getCreatedAt() { return createdAt; }
}
