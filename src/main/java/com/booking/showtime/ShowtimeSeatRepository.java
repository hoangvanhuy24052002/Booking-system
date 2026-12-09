package com.booking.showtime;

import com.booking.showtime.ShowtimeDtos.FreeSeatCount;
import com.booking.showtime.ShowtimeDtos.SeatRow;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ShowtimeSeatRepository extends JpaRepository<ShowtimeSeat, Long> {

    /**
     * The core of "no double bookings": SELECT ... FOR UPDATE on exactly the requested seats.
     * <ul>
     *   <li>A second transaction asking for any of these rows waits until the first commits, then
     *       re-reads them and sees they are taken.</li>
     *   <li>Rows are locked in seat id order, so two bookings with overlapping seats
     *       (A1+A2 and A2+A3) can't deadlock each other.</li>
     *   <li>Only these rows are locked: people picking other seats in the same showtime aren't slowed down.</li>
     * </ul>
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select ss from ShowtimeSeat ss
            where ss.showtime.id = :showtimeId and ss.seat.id in :seatIds
            order by ss.seat.id""")
    List<ShowtimeSeat> lockSeats(@Param("showtimeId") Long showtimeId, @Param("seatIds") Collection<Long> seatIds);

    /** The seat map: every seat with who (if anyone) holds it. */
    @Query("""
            select new com.booking.showtime.ShowtimeDtos$SeatRow(s.id, s.rowLabel, s.seatNumber, b.id, u.id)
            from ShowtimeSeat ss join ss.seat s left join ss.booking b left join b.user u
            where ss.showtime.id = :showtimeId
            order by s.rowLabel, s.seatNumber""")
    List<SeatRow> findSeatMap(@Param("showtimeId") Long showtimeId);

    @Query("""
            select new com.booking.showtime.ShowtimeDtos$FreeSeatCount(ss.showtime.id, count(ss))
            from ShowtimeSeat ss
            where ss.showtime.id in :showtimeIds and ss.booking is null
            group by ss.showtime.id""")
    List<FreeSeatCount> countFreeSeats(@Param("showtimeIds") Collection<Long> showtimeIds);

    /** Creates the seat inventory of a new showtime: one row per seat in its hall. */
    @Modifying
    @Query(value = """
            insert into showtime_seats (showtime_id, seat_id)
            select :showtimeId, id from seats where auditorium_id = :auditoriumId""", nativeQuery = true)
    int createInventory(@Param("showtimeId") Long showtimeId, @Param("auditoriumId") Long auditoriumId);

    /** Frees every seat a booking holds. */
    @Modifying(flushAutomatically = true)
    @Query("update ShowtimeSeat ss set ss.booking = null where ss.booking.id = :bookingId")
    int release(@Param("bookingId") Long bookingId);
}
