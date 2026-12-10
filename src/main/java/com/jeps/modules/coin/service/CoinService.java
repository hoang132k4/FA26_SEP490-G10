package com.jeps.modules.coin.service;

import com.jeps.modules.coin.dto.CoinConfigDto;
import com.jeps.modules.coin.dto.CoinRewardRuleDto;
import com.jeps.modules.coin.dto.CoinTransactionDto;
import com.jeps.modules.coin.dto.CoinWalletDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public interface CoinService {
    CoinWalletDto getWallet(Long userId);

    CoinConfigDto getConfig();

    java.util.List<CoinRewardRuleDto> getActiveRewardRules();

    Page<CoinTransactionDto> getTransactions(Long userId, Pageable pageable);

    CheckoutCoinCalculation calculateCheckout(Long userId, BigDecimal originalAmount, Long requestedCoinAmount);

    CoinReservationResult reserveForPayment(Long userId, Long paymentId, CheckoutCoinCalculation calculation,
                                            OffsetDateTime expiresAt);

    void commitPaymentReservation(Long paymentId);

    void releasePaymentReservation(Long paymentId);

    void expirePaymentReservation(Long paymentId);

    boolean processVerifiedReward(Long userId, String ruleCode, String sourceType, String sourceId,
                                  BigDecimal score);

    boolean processVerifiedRewardByActivity(Long userId, String activityType, String sourceType,
                                            String sourceId, BigDecimal score);

    record CheckoutCoinCalculation(BigDecimal originalAmount, BigDecimal discountAmount, BigDecimal finalAmount,
                                   Long coinAmountUsed, BigDecimal coinToVndRate) {}

    record CoinReservationResult(Long reservationId, Long coinAmountUsed) {}
}
