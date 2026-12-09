package com.booking.venue;

import jakarta.persistence.*;

/** A cinema hall. Its seats are created by the database migration. */
@Entity
@Table(name = "auditoriums")
public class Auditorium {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 60)
    private String name;

    @Column(name = "seat_rows", nullable = false)
    private int seatRows;

    @Column(name = "seats_per_row", nullable = false)
    private int seatsPerRow;

    protected Auditorium() {
        // for JPA
    }

    public Auditorium(String name, int seatRows, int seatsPerRow) {
        this.name = name;
        this.seatRows = seatRows;
        this.seatsPerRow = seatsPerRow;
    }

    public int capacity() {
        return seatRows * seatsPerRow;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public int getSeatRows() { return seatRows; }
    public int getSeatsPerRow() { return seatsPerRow; }
}
