package com.jeps.modules.coin.repository;

import com.jeps.modules.coin.entity.CoinRewardEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface CoinRewardEventRepository extends JpaRepository<CoinRewardEvent, Long> {
    Optional<CoinRewardEvent> findByUserIdAndSourceTypeAndSourceId(Long userId, String sourceType, String sourceId);

    long countByUserIdAndRuleIdAndOccurredAtGreaterThanEqual(Long userId, Long ruleId, OffsetDateTime occurredAt);
    long countByUserIdAndRuleIdAndEventStatusAndOccurredAtGreaterThanEqual(
            Long userId, Long ruleId, String eventStatus, OffsetDateTime occurredAt);
    long countByUserIdAndRuleIdAndEventStatus(Long userId, Long ruleId, String eventStatus);
    Page<CoinRewardEvent> findAllByOrderByOccurredAtDesc(Pageable pageable);
}
