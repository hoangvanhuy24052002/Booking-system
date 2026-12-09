package com.booking.showtime;

import com.booking.booking.Booking;
import com.booking.venue.Seat;
import jakarta.persistence.*;

/**
 * One seat for one showtime: the unit that gets locked and sold.
 * Free while {@code booking} is null.
 */
@Entity
@Table(name = "showtime_seats")
public class ShowtimeSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "showtime_id")
    private Showtime showtime;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_id")
    private Seat seat;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_id")
    private Booking booking;

    protected ShowtimeSeat() {
        // for JPA
    }

    public ShowtimeSeat(Showtime showtime, Seat seat) {
        this.showtime = showtime;
        this.seat = seat;
    }

    public boolean isTaken() {
        return booking != null;
    }

    public void assignTo(Booking booking) {
        if (this.booking != null) {
            throw new IllegalStateException("Seat " + seat.label() + " is already taken");
        }
        this.booking = booking;
    }

    public Long getId() { return id; }
    public Showtime getShowtime() { return showtime; }
    public Seat getSeat() { return seat; }
    public Booking getBooking() { return booking; }
}
