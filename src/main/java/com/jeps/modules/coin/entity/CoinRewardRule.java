package com.jeps.modules.coin.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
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
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CoinRewardRule {
    private Long ruleId;

    private String ruleCode;

    private String activityType;

    private String displayName;

    private Long rewardAmount;

    private BigDecimal minimumScore;

    private Boolean firstCompletionOnly;

    private Integer dailyLimit;

    private Boolean isActive;

    private String description;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
