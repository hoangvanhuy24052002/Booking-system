package com.booking.booking;

import com.booking.showtime.Showtime;
import com.booking.user.User;
import com.booking.venue.Seat;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "bookings")
public class Booking {

    /** Seats in reading order: A1, A2, ..., B1. */
    public static final Comparator<Seat> SEAT_ORDER =
            Comparator.comparing(Seat::getRowLabel).thenComparingInt(Seat::getSeatNumber);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "showtime_id")
    private Showtime showtime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BookingStatus status = BookingStatus.CONFIRMED;

    @Column(name = "total_cents", nullable = false)
    private int totalCents;

    /** The seats this booking was for. Kept after cancelling so the history still reads correctly. */
    @ManyToMany
    @JoinTable(name = "booking_seats",
            joinColumns = @JoinColumn(name = "booking_id"),
            inverseJoinColumns = @JoinColumn(name = "seat_id"))
    private Set<Seat> seats = new LinkedHashSet<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    protected Booking() {
        // for JPA
    }

    public Booking(User user, Showtime showtime, List<Seat> seats) {
        this.user = user;
        this.showtime = showtime;
        this.seats.addAll(seats);
        this.totalCents = showtime.getPriceCents() * seats.size();
    }

    public boolean isCancelled() {
        return status == BookingStatus.CANCELLED;
    }

    public void cancel(Instant now) {
        if (isCancelled()) {
            throw new IllegalStateException("Booking " + id + " is already cancelled");
        }
        this.status = BookingStatus.CANCELLED;
        this.cancelledAt = now;
    }

    public List<String> seatLabels() {
        return seats.stream().sorted(SEAT_ORDER).map(Seat::label).toList();
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public Showtime getShowtime() { return showtime; }
    public BookingStatus getStatus() { return status; }
    public int getTotalCents() { return totalCents; }
    public Set<Seat> getSeats() { return seats; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getCancelledAt() { return cancelledAt; }
}
