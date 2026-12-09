package com.booking.booking;

import com.booking.common.ConflictException;

import java.util.List;

/** Someone else got (some of) the seats first. The API answers 409 and names them. */
public class SeatsUnavailableException extends ConflictException {

    private final List<Long> seatIds;
    private final List<String> seatLabels;

    public SeatsUnavailableException(List<Long> seatIds, List<String> seatLabels) {
        super((seatLabels.size() == 1 ? "Seat " + seatLabels.getFirst() + " was" : "Seats " + String.join(", ", seatLabels) + " were")
                + " just taken by someone else");
        this.seatIds = List.copyOf(seatIds);
        this.seatLabels = List.copyOf(seatLabels);
    }

    public List<Long> getSeatIds() { return seatIds; }
    public List<String> getSeatLabels() { return seatLabels; }
}
