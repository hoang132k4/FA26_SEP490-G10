package com.jeps.modules.coin;

import com.jeps.modules.coin.entity.CoinReservation;
import com.jeps.modules.coin.entity.CoinSystemConfig;
import com.jeps.modules.coin.entity.CoinWallet;
import com.jeps.modules.coin.exception.CoinException;
import com.jeps.modules.coin.repository.CoinRedemptionRepository;
import com.jeps.modules.coin.repository.CoinReservationRepository;
import com.jeps.modules.coin.repository.CoinRewardEventRepository;
import com.jeps.modules.coin.repository.CoinRewardRuleRepository;
import com.jeps.modules.coin.repository.CoinSystemConfigRepository;
import com.jeps.modules.coin.repository.CoinTransactionRepository;
import com.jeps.modules.coin.repository.CoinWalletRepository;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.coin.service.impl.CoinServiceImpl;
import com.jeps.modules.payment.repository.PaymentRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CoinServiceImplTest {
    @Mock private CoinSystemConfigRepository configRepository;
    @Mock private CoinWalletRepository walletRepository;
    @Mock private CoinRewardRuleRepository rewardRuleRepository;
    @Mock private CoinTransactionRepository transactionRepository;
    @Mock private CoinRewardEventRepository rewardEventRepository;
    @Mock private CoinReservationRepository reservationRepository;
    @Mock private CoinRedemptionRepository redemptionRepository;
    @Mock private UserRepository userRepository;
    @Mock private PaymentRepository paymentRepository;

    private CoinServiceImpl coinService;

    @BeforeEach
    void setUp() {
        coinService = new CoinServiceImpl(
                configRepository, walletRepository, rewardRuleRepository, transactionRepository,
                rewardEventRepository, reservationRepository, redemptionRepository,
                userRepository, paymentRepository);
    }

    @Test
    void getExistingWallet() {
        CoinWallet wallet = wallet(5L, 100L, 0L);
        when(walletRepository.findByUserIdForUpdate(5L)).thenReturn(Optional.of(wallet));

        var result = coinService.getWallet(5L);

        assertEquals(100L, result.getAvailableBalance());
        assertEquals(0L, result.getReservedBalance());
    }

    @Test
    void createFirstWallet() {
        when(walletRepository.findByUserIdForUpdate(5L)).thenReturn(Optional.empty());
        User user = new User();
        user.setId(5L);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        when(walletRepository.saveAndFlush(any(CoinWallet.class))).thenAnswer(invocation ->
                {
                    CoinWallet wallet = invocation.getArgument(0);
                    wallet.setWalletId(10L);
                    return wallet;
                });

        var result = coinService.getWallet(5L);

        assertEquals(5L, result.getUserId());
        assertEquals(0L, result.getAvailableBalance());
    }

    @Test
    void calculateMax20PercentDiscountAndAvailableBalance() {
        CoinSystemConfig config = config();
        CoinWallet wallet = wallet(5L, 300L, 0L);
        when(configRepository.findById((short) 1)).thenReturn(Optional.of(config));
        when(walletRepository.findByUserIdForUpdate(5L)).thenReturn(Optional.of(wallet));

        CoinService.CheckoutCoinCalculation result =
                coinService.calculateCheckout(5L, new BigDecimal("100000"), 500L);

        assertEquals(new BigDecimal("20000.00"), result.discountAmount());
        assertEquals(new BigDecimal("80000.00"), result.finalAmount());
        assertEquals(200L, result.coinAmountUsed());
    }

    @Test
    void rejectInsufficientCoinBalanceForReservation() {
        CoinWallet wallet = wallet(5L, 10L, 0L);
        when(walletRepository.findByUserIdForUpdate(5L)).thenReturn(Optional.of(wallet));
        CoinService.CheckoutCoinCalculation calculation =
                new CoinService.CheckoutCoinCalculation(
                        new BigDecimal("100000"),
                        new BigDecimal("5000"),
                        new BigDecimal("95000"),
                        50L,
                        new BigDecimal("100"));

        assertThrows(CoinException.class, () ->
                coinService.reserveForPayment(
                        5L, 42L, calculation,
                        OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(15)));
    }

    @Test
    void reuseExistingPaymentReservationIsIdempotent() {
        CoinReservation existing = CoinReservation.builder()
                .reservationId(9L)
                .paymentId(42L)
                .userId(5L)
                .coinAmount(100L)
                .status("RESERVED")
                .build();
        when(reservationRepository.findByPaymentId(42L)).thenReturn(Optional.of(existing));

        CoinService.CoinReservationResult result = coinService.reserveForPayment(
                5L,
                42L,
                new CoinService.CheckoutCoinCalculation(
                        new BigDecimal("100000"),
                        new BigDecimal("10000"),
                        new BigDecimal("90000"),
                        100L,
                        new BigDecimal("100")),
                OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(15));

        assertEquals(9L, result.reservationId());
        assertEquals(100L, result.coinAmountUsed());
    }

    @Test
    void releasePaymentReservationReturnsCoinOnlyOnce() {
        CoinReservation reservation = CoinReservation.builder()
                .reservationId(9L)
                .paymentId(42L)
                .userId(5L)
                .coinAmount(10L)
                .status("RESERVED")
                .build();
        CoinWallet wallet = wallet(5L, 0L, 10L);
        when(reservationRepository.findByPaymentIdForUpdate(42L))
                .thenReturn(Optional.of(reservation));
        when(walletRepository.findByUserIdForUpdate(5L)).thenReturn(Optional.of(wallet));

        coinService.releasePaymentReservation(42L);
        coinService.releasePaymentReservation(42L);

        assertEquals(10L, wallet.getAvailableBalance());
        assertEquals(0L, wallet.getReservedBalance());
        assertEquals("RELEASED", reservation.getStatus());
        verify(walletRepository, times(1)).findByUserIdForUpdate(5L);
        verify(transactionRepository, times(1)).saveAndFlush(any());
    }

    private CoinSystemConfig config() {
        return CoinSystemConfig.builder()
                .configId((short) 1)
                .coinToVndRate(new BigDecimal("100"))
                .maxDiscountPercent(new BigDecimal("20"))
                .learningRewardBudgetPercent(new BigDecimal("50"))
                .battleRewardBudgetPercent(new BigDecimal("50"))
                .isEnabled(true)
                .build();
    }

    private CoinWallet wallet(Long userId, Long available, Long reserved) {
        return CoinWallet.builder()
                .walletId(10L)
                .userId(userId)
                .availableBalance(available)
                .reservedBalance(reserved)
                .lifetimeEarned(0L)
                .lifetimeSpent(0L)
                .version(0L)
                .build();
    }
}
