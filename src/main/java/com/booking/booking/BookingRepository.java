package com.booking.booking;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    /** SELECT ... FOR UPDATE, so two cancels of one booking (two tabs, user + admin) can't both go through. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> lockById(@Param("id") Long id);

    @Query("""
            select b from Booking b
            join fetch b.showtime st join fetch st.movie join fetch st.auditorium
            left join fetch b.seats
            where b.user.id = :userId
            order by st.startsAt""")
    List<Booking> findAllForUser(@Param("userId") Long userId);

    @Query("""
            select b from Booking b
            join fetch b.user
            join fetch b.showtime st join fetch st.movie join fetch st.auditorium
            left join fetch b.seats
            where (:status is null or b.status = :status)
            order by b.createdAt desc""")
    List<Booking> findAllWithDetails(@Param("status") BookingStatus status);

    boolean existsByShowtimeIdAndStatus(Long showtimeId, BookingStatus status);

    long countByShowtimeIdAndStatus(Long showtimeId, BookingStatus status);
}
