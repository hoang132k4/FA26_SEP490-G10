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
public class CoinConfigDto {
    private Short configId;
    private BigDecimal coinToVndRate;
    private BigDecimal maxDiscountPercent;
    private BigDecimal learningRewardBudgetPercent;
    private BigDecimal battleRewardBudgetPercent;
    private Boolean isEnabled;
}
