package com.jeps.modules.coin;

import com.jeps.modules.coin.entity.CoinReservation;
import com.jeps.modules.coin.entity.CoinRewardEvent;
import com.jeps.modules.coin.entity.CoinRewardRule;
import com.jeps.modules.coin.entity.CoinSystemConfig;
import com.jeps.modules.coin.entity.CoinTransaction;
import com.jeps.modules.coin.entity.CoinWallet;
import com.jeps.modules.coin.exception.CoinException;
import com.jeps.modules.coin.service.CoinRecordStore;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.coin.service.impl.CoinServiceImpl;
import com.jeps.modules.notification.service.NotificationService;
import com.jeps.modules.payment.repository.PaymentRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CoinServiceImplTest {
    @Mock private CoinRecordStore coinRecords;
    @Mock private UserRepository userRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private NotificationService notificationService;

    private CoinServiceImpl coinService;

    @BeforeEach
    void setUp() {
        coinService = new CoinServiceImpl(
                coinRecords, userRepository, paymentRepository, notificationService);
    }

    @Test
    void getExistingWallet() {
        CoinWallet wallet = wallet(5L, 100L, 0L);
        when(coinRecords.findByUserForUpdate("WALLET", 5L, CoinWallet.class))
                .thenReturn(Optional.of(wallet));

        var result = coinService.getWallet(5L);

        assertEquals(100L, result.getAvailableBalance());
        assertEquals(0L, result.getReservedBalance());
    }

    @Test
    void transactionTimestampsUseVietnamTime() {
        OffsetDateTime utcTimestamp = OffsetDateTime.parse("2026-12-09T17:30:00Z");
        when(coinRecords.findAllByUser("TRANSACTION", 5L, CoinTransaction.class))
                .thenReturn(List.of(CoinTransaction.builder()
                        .transactionId(1L)
                        .transactionType("REWARD")
                        .referenceType("LESSON_COMPLETION")
                        .createdAt(utcTimestamp)
                        .build()));

        var result = coinService.getTransactions(5L, PageRequest.of(0, 20));

        assertEquals(
                OffsetDateTime.parse("2026-12-10T00:30:00+07:00"),
                result.getContent().get(0).getCreatedAt());
        assertEquals(ZoneId.of("Asia/Ho_Chi_Minh").getRules().getOffset(utcTimestamp.toInstant()),
                result.getContent().get(0).getCreatedAt().getOffset());
        assertEquals("Hoàn thành bài học", result.getContent().get(0).getDescription());
    }

    @Test
    void createFirstWallet() {
        when(coinRecords.findByUserForUpdate("WALLET", 5L, CoinWallet.class))
                .thenReturn(Optional.empty(), Optional.empty());
        User user = new User();
        user.setId(5L);
        when(userRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(user));
        when(coinRecords.nextBusinessId("WALLET")).thenReturn(10L);
        when(coinRecords.<CoinWallet>saveAndFlush(
                eq("WALLET"), eq(10L), eq(5L), isNull(), any(CoinWallet.class)))
                .thenAnswer(invocation -> invocation.getArgument(4));

        var result = coinService.getWallet(5L);

        assertEquals(5L, result.getUserId());
        assertEquals(0L, result.getAvailableBalance());
    }

    @Test
    void calculateMax20PercentDiscountAndAvailableBalance() {
        CoinSystemConfig config = config();
        CoinWallet wallet = wallet(5L, 300L, 0L);
        when(coinRecords.find("SYSTEM_CONFIG", 1L, CoinSystemConfig.class))
                .thenReturn(Optional.of(config));
        when(coinRecords.findByUserForUpdate("WALLET", 5L, CoinWallet.class))
                .thenReturn(Optional.of(wallet));

        CoinService.CheckoutCoinCalculation result =
                coinService.calculateCheckout(5L, new BigDecimal("100000"), 500L);

        assertEquals(new BigDecimal("20000.00"), result.discountAmount());
        assertEquals(new BigDecimal("80000.00"), result.finalAmount());
        assertEquals(200L, result.coinAmountUsed());
    }

    @Test
    void rejectInsufficientCoinBalanceForReservation() {
        CoinWallet wallet = wallet(5L, 10L, 0L);
        when(coinRecords.findByPaymentForUpdate("RESERVATION", 42L, CoinReservation.class))
                .thenReturn(Optional.empty());
        when(coinRecords.findByUserForUpdate("WALLET", 5L, CoinWallet.class))
                .thenReturn(Optional.of(wallet));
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
        when(coinRecords.findByPaymentForUpdate("RESERVATION", 42L, CoinReservation.class))
                .thenReturn(Optional.of(existing));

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
        when(coinRecords.findByPaymentForUpdate("RESERVATION", 42L, CoinReservation.class))
                .thenReturn(Optional.of(reservation));
        when(coinRecords.findByUserForUpdate("WALLET", 5L, CoinWallet.class))
                .thenReturn(Optional.of(wallet));
        when(coinRecords.findTransactionByIdempotencyKey("release-payment-42"))
                .thenReturn(Optional.empty());
        when(coinRecords.nextBusinessId("TRANSACTION")).thenReturn(11L);

        coinService.releasePaymentReservation(42L);
        coinService.releasePaymentReservation(42L);

        assertEquals(10L, wallet.getAvailableBalance());
        assertEquals(0L, wallet.getReservedBalance());
        assertEquals("RELEASED", reservation.getStatus());
        verify(coinRecords, times(1))
                .findByUserForUpdate("WALLET", 5L, CoinWallet.class);
        verify(coinRecords, times(1)).saveAndFlush(
                eq("TRANSACTION"), anyLong(), eq(5L), isNull(), any(CoinTransaction.class));
    }

    @Test
    void grantVerifiedRewardOnlyOnceForTheSameSource() {
        CoinRewardRule rule = CoinRewardRule.builder()
                .ruleId(20L)
                .ruleCode("LESSON_LESSON_COMPLETION")
                .activityType("LESSON")
                .displayName("Hoàn thành bài học")
                .rewardAmount(5L)
                .isActive(true)
                .build();
        CoinWallet wallet = wallet(5L, 0L, 0L);
        CoinRewardEvent existingEvent = CoinRewardEvent.builder()
                .rewardEventId(30L)
                .userId(5L)
                .ruleId(20L)
                .sourceType("LESSON")
                .sourceId("44")
                .eventStatus("GRANTED")
                .build();
        when(coinRecords.findAll("REWARD_RULE", CoinRewardRule.class)).thenReturn(java.util.List.of(rule));
        when(coinRecords.findByUserForUpdate("WALLET", 5L, CoinWallet.class))
                .thenReturn(Optional.of(wallet));
        when(coinRecords.findAllByUser("REWARD_EVENT", 5L, CoinRewardEvent.class))
                .thenReturn(java.util.List.of(), java.util.List.of(existingEvent));
        when(coinRecords.findTransactionByIdempotencyKey("reward-5-LESSON-44"))
                .thenReturn(Optional.empty());
        when(coinRecords.nextBusinessId("TRANSACTION")).thenReturn(21L);
        when(coinRecords.nextBusinessId("REWARD_EVENT")).thenReturn(22L);
        when(coinRecords.<CoinWallet>saveAndFlush(
                eq("WALLET"), eq(10L), eq(5L), isNull(), any(CoinWallet.class)))
                .thenAnswer(invocation -> invocation.getArgument(4));
        when(coinRecords.<CoinTransaction>saveAndFlush(
                eq("TRANSACTION"), eq(21L), eq(5L), isNull(), any(CoinTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(4));
        when(coinRecords.<CoinRewardEvent>saveAndFlush(
                eq("REWARD_EVENT"), eq(22L), eq(5L), isNull(), any(CoinRewardEvent.class)))
                .thenAnswer(invocation -> invocation.getArgument(4));

        assertTrue(coinService.processVerifiedReward(
                5L, "LESSON_LESSON_COMPLETION", "LESSON", "44", null));
        assertFalse(coinService.processVerifiedReward(
                5L, "LESSON_LESSON_COMPLETION", "LESSON", "44", null));

        assertEquals(5L, wallet.getAvailableBalance());
        verify(coinRecords, times(1)).saveAndFlush(
                eq("WALLET"), eq(10L), eq(5L), isNull(), any(CoinWallet.class));
        ArgumentCaptor<CoinTransaction> transactionCaptor =
                ArgumentCaptor.forClass(CoinTransaction.class);
        verify(coinRecords).saveAndFlush(
                eq("TRANSACTION"), eq(21L), eq(5L), isNull(), transactionCaptor.capture());
        assertEquals("Hoàn thành bài học", transactionCaptor.getValue().getDescription());
        verify(notificationService, times(1)).createUserNotification(
                5L,
                "Đã cộng 5 JEPS Coin vào ví",
                "Phần thưởng được cộng do: Hoàn thành bài học.",
                "COIN",
                "bi-coin",
                "text-warning",
                "/coins");
    }

    @Test
    void doesNotUseCourseCompletionRuleForLessonCompletionWhenLessonRuleIsDisabled() {
        CoinRewardRule courseCompletionRule = CoinRewardRule.builder()
                .ruleId(21L)
                .ruleCode("LESSON_COURSE_COMPLETION")
                .activityType("LESSON")
                .rewardAmount(10L)
                .isActive(true)
                .build();
        when(coinRecords.findAll("REWARD_RULE", CoinRewardRule.class))
                .thenReturn(List.of(courseCompletionRule));

        assertFalse(coinService.processVerifiedRewardByActivity(
                5L, "LESSON", "LESSON_COMPLETION", "44:7", BigDecimal.valueOf(100)));

        verify(coinRecords, never())
                .findByUserForUpdate("WALLET", 5L, CoinWallet.class);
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
