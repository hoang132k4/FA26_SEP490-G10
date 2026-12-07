package com.jeps.modules.coin.repository;

import com.jeps.modules.coin.entity.CoinReservation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CoinReservationRepository extends JpaRepository<CoinReservation, Long> {
    Optional<CoinReservation> findByPaymentId(Long paymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CoinReservation r where r.paymentId = :paymentId")
    Optional<CoinReservation> findByPaymentIdForUpdate(@Param("paymentId") Long paymentId);
}
