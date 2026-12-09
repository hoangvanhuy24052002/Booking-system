package com.booking.showtime;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ShowtimeRepository extends JpaRepository<Showtime, Long> {

    @Query("""
            select s from Showtime s join fetch s.movie join fetch s.auditorium
            where s.startsAt >= :from and s.startsAt < :to
            order by s.startsAt, s.auditorium.name""")
    List<Showtime> findStartingBetween(@Param("from") Instant from, @Param("to") Instant to);

    @Query("select s from Showtime s join fetch s.movie join fetch s.auditorium where s.id = :id")
    Optional<Showtime> findDetailed(@Param("id") Long id);

    /** Exclusive row lock on the showtime, taken when deleting it. Waits for bookings in progress. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Showtime s where s.id = :id")
    Optional<Showtime> lockById(@Param("id") Long id);

    /**
     * SELECT ... FOR SHARE, taken by every booking. Shared locks don't block each other, so bookings for
     * the same showtime still run side by side, but a delete has to wait until they finish.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from Showtime s join fetch s.movie join fetch s.auditorium where s.id = :id")
    Optional<Showtime> findForBooking(@Param("id") Long id);

    /** Does anything in this hall run during [start, end)? Two ranges overlap when each starts before the other ends. */
    @Query("""
            select count(s) > 0 from Showtime s
            where s.auditorium.id = :auditoriumId and s.startsAt < :end and s.endsAt > :start""")
    boolean existsOverlapping(@Param("auditoriumId") Long auditoriumId,
                              @Param("start") Instant start, @Param("end") Instant end);

    boolean existsByMovieId(Long movieId);
}
