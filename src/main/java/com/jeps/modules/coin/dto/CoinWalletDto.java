package com.jeps.modules.coin.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CoinWalletDto {
    private Long walletId;
    private Long userId;
    private Long availableBalance;
    private Long reservedBalance;
    private Long lifetimeEarned;
    private Long lifetimeSpent;
}
