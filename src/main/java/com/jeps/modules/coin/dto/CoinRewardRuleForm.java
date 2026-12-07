package com.jeps.modules.coin.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
public class CoinRewardRuleForm {
    @NotBlank
    @Size(max = 100)
    private String ruleCode;

    @NotBlank
    private String activityType;

    @NotBlank
    @Size(max = 255)
    private String displayName;

    @NotNull
    @Min(1)
    private Long rewardAmount;

    @DecimalMin("0")
    @DecimalMax("100")
    private BigDecimal minimumScore;

    @NotNull
    private Boolean firstCompletionOnly = false;

    @Min(1)
    private Integer dailyLimit;

    @NotNull
    private Boolean isActive = true;

    @Size(max = 2000)
    private String description;
}
