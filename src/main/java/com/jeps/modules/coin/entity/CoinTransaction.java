package com.jeps.modules.coin.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.util.Map;
import java.time.OffsetDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CoinTransaction {
    private Long transactionId;

    private Long walletId;

    private Long userId;

    private String transactionType;

    private Long availableDelta;

    private Long reservedDelta;

    private Long availableBalanceAfter;

    private Long reservedBalanceAfter;

    private String referenceType;

    private String referenceId;

    private String idempotencyKey;

    private String description;

    private Map<String, Object> metadata;

    private OffsetDateTime createdAt;
}
