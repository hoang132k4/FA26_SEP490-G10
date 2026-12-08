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
public class CoinSystemConfig {
    private Short configId;

    private BigDecimal coinToVndRate;

    private BigDecimal maxDiscountPercent;

    private BigDecimal learningRewardBudgetPercent;

    private BigDecimal battleRewardBudgetPercent;

    private Boolean isEnabled;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
