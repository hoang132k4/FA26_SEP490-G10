package com.jeps.modules.coin.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CoinTransactionDto {
    private Long transactionId;
    private String transactionType;
    private Long availableDelta;
    private Long reservedDelta;
    private Long availableBalanceAfter;
    private Long reservedBalanceAfter;
    private String referenceType;
    private String referenceId;
    private String description;
    private OffsetDateTime createdAt;
}
