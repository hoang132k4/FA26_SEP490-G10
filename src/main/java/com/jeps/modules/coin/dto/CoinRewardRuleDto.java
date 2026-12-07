package com.jeps.modules.coin.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CoinRewardRuleDto {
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
}
