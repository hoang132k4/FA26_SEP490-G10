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
public class CoinRedemption {
    private Long redemptionId;

    private Long paymentId;

    private Long reservationId;

    private Long userId;

    private BigDecimal originalAmount;

    private Long coinAmountUsed;

    private BigDecimal coinToVndRate;

    private BigDecimal discountAmount;

    private BigDecimal finalAmount;

    private OffsetDateTime createdAt;
}
