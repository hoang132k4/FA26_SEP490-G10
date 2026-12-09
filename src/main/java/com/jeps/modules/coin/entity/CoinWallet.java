package com.jeps.modules.coin.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CoinWallet {
    private Long walletId;

    private Long userId;

    private Long availableBalance;

    private Long reservedBalance;

    private Long lifetimeEarned;

    private Long lifetimeSpent;

    private Long version;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
