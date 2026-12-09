package com.jeps.modules.coin.repository;

import com.jeps.modules.coin.entity.CoinRedemption;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CoinRedemptionRepository extends JpaRepository<CoinRedemption, Long> {
    Optional<CoinRedemption> findByPaymentId(Long paymentId);
}
