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
public class CoinReservation {
    private Long reservationId;

    private Long paymentId;

    private Long userId;

    private Long coinAmount;

    private BigDecimal coinToVndRate;

    private BigDecimal discountAmount;

    private String status;

    private OffsetDateTime expiresAt;

    private OffsetDateTime committedAt;

    private OffsetDateTime releasedAt;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
