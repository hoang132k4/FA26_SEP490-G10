package com.jeps.modules.coin.repository;

import com.jeps.modules.coin.entity.CoinTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CoinTransactionRepository extends JpaRepository<CoinTransaction, Long> {
    Optional<CoinTransaction> findByIdempotencyKey(String idempotencyKey);
    Page<CoinTransaction> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);
}
