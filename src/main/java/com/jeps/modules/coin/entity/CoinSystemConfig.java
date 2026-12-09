package com.jeps.modules.coin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "coin_system_config")
public class CoinSystemConfig {
    @Id
    @Column(name = "config_id")
    private Short configId;

    @Column(name = "coin_to_vnd_rate", nullable = false)
    private BigDecimal coinToVndRate;

    @Column(name = "max_discount_percent", nullable = false)
    private BigDecimal maxDiscountPercent;

    @Column(name = "learning_reward_budget_percent", nullable = false)
    private BigDecimal learningRewardBudgetPercent;

    @Column(name = "battle_reward_budget_percent", nullable = false)
    private BigDecimal battleRewardBudgetPercent;

    @Column(name = "is_enabled", nullable = false)
    private Boolean isEnabled;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;
}
