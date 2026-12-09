package com.booking.venue;

import jakarta.persistence.*;

/** A physical seat in a hall, such as C7. */
@Entity
@Table(name = "seats")
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "auditorium_id")
    private Auditorium auditorium;

    @Column(name = "row_label", nullable = false, length = 2)
    private String rowLabel;

    @Column(name = "seat_number", nullable = false)
    private int seatNumber;

    protected Seat() {
        // for JPA
    }

    public Seat(Auditorium auditorium, String rowLabel, int seatNumber) {
        this.auditorium = auditorium;
        this.rowLabel = rowLabel;
        this.seatNumber = seatNumber;
    }

    public String label() {
        return rowLabel + seatNumber;
    }

    public Long getId() { return id; }
    public Auditorium getAuditorium() { return auditorium; }
    public String getRowLabel() { return rowLabel; }
    public int getSeatNumber() { return seatNumber; }
}
