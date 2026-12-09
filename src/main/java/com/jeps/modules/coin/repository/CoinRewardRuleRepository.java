package com.jeps.modules.coin.repository;

import com.jeps.modules.coin.entity.CoinRewardRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface CoinRewardRuleRepository extends JpaRepository<CoinRewardRule, Long> {
    List<CoinRewardRule> findByIsActiveTrueOrderByRuleIdAsc();
    Optional<CoinRewardRule> findByRuleCodeIgnoreCaseAndIsActiveTrue(String ruleCode);
    Optional<CoinRewardRule> findByRuleCodeIgnoreCase(String ruleCode);
    boolean existsByRuleCodeIgnoreCase(String ruleCode);
    boolean existsByActivityTypeIgnoreCaseAndIsActiveTrue(String activityType);
    boolean existsByActivityTypeIgnoreCaseAndIsActiveTrueAndRuleIdNot(String activityType, Long ruleId);
    Page<CoinRewardRule> findAllByOrderByRuleIdDesc(Pageable pageable);
}
