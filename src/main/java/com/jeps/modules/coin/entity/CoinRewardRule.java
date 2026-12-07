package com.jeps.modules.coin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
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
@Table(name = "coin_reward_rules")
public class CoinRewardRule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "rule_id")
    private Long ruleId;

    @Column(name = "rule_code", nullable = false)
    private String ruleCode;

    @Column(name = "activity_type", nullable = false)
    private String activityType;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "reward_amount", nullable = false)
    private Long rewardAmount;

    @Column(name = "minimum_score")
    private BigDecimal minimumScore;

    @Column(name = "first_completion_only", nullable = false)
    private Boolean firstCompletionOnly;

    @Column(name = "daily_limit")
    private Integer dailyLimit;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive;

    @Column(name = "description")
    private String description;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;
}
