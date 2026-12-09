package com.booking.venue;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AuditoriumRepository extends JpaRepository<Auditorium, Long> {

    List<Auditorium> findAllByOrderByNameAsc();

    /**
     * SELECT ... FOR UPDATE on the hall. Scheduling in a hall takes this lock first, so two admins
     * adding showtimes to the same hall at once are handled one after the other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Auditorium a where a.id = :id")
    Optional<Auditorium> lockById(@Param("id") Long id);
}
