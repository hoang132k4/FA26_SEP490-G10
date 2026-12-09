package com.jeps.modules.coin.service.impl;

import com.jeps.modules.coin.dto.CoinConfigDto;
import com.jeps.modules.coin.dto.CoinRewardRuleDto;
import com.jeps.modules.coin.dto.CoinTransactionDto;
import com.jeps.modules.coin.dto.CoinWalletDto;
import com.jeps.modules.coin.entity.CoinRedemption;
import com.jeps.modules.coin.entity.CoinReservation;
import com.jeps.modules.coin.entity.CoinSystemConfig;
import com.jeps.modules.coin.entity.CoinTransaction;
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
import com.jeps.modules.payment.entity.Payment;
import com.jeps.modules.payment.repository.PaymentRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class CoinServiceImpl implements CoinService {
    private static final Short CONFIG_ID = 1;
    private static final RoundingMode VND_ROUNDING = RoundingMode.HALF_UP;

    private final CoinSystemConfigRepository configRepository;
    private final CoinWalletRepository walletRepository;
    private final CoinRewardRuleRepository rewardRuleRepository;
    private final CoinTransactionRepository transactionRepository;
    private final CoinRewardEventRepository rewardEventRepository;
    private final CoinReservationRepository reservationRepository;
    private final CoinRedemptionRepository redemptionRepository;
    private final UserRepository userRepository;
    private final PaymentRepository paymentRepository;

    @Override
    @Transactional
    public CoinWalletDto getWallet(Long userId) {
        return toWalletDto(getOrCreateWallet(userId));
    }

    @Override
    @Transactional(readOnly = true)
    public CoinConfigDto getConfig() {
        CoinSystemConfig config = loadConfig();
        return CoinConfigDto.builder()
                .configId(config.getConfigId())
                .coinToVndRate(config.getCoinToVndRate())
                .maxDiscountPercent(config.getMaxDiscountPercent())
                .learningRewardBudgetPercent(config.getLearningRewardBudgetPercent())
                .battleRewardBudgetPercent(config.getBattleRewardBudgetPercent())
                .isEnabled(config.getIsEnabled())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CoinRewardRuleDto> getActiveRewardRules() {
        return rewardRuleRepository.findByIsActiveTrueOrderByRuleIdAsc().stream()
                .filter(rule -> !"FLASHCARD".equalsIgnoreCase(rule.getActivityType()))
                .map(rule -> CoinRewardRuleDto.builder()
                        .ruleId(rule.getRuleId())
                        .ruleCode(rule.getRuleCode())
                        .activityType(rule.getActivityType())
                        .displayName(rule.getDisplayName())
                        .rewardAmount(rule.getRewardAmount())
                        .minimumScore(rule.getMinimumScore())
                        .firstCompletionOnly(rule.getFirstCompletionOnly())
                        .dailyLimit(rule.getDailyLimit())
                        .isActive(rule.getIsActive())
                        .description(rule.getDescription())
                        .build())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CoinTransactionDto> getTransactions(Long userId, Pageable pageable) {
        return transactionRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(transaction -> CoinTransactionDto.builder()
                        .transactionId(transaction.getTransactionId())
                        .transactionType(transaction.getTransactionType())
                        .availableDelta(transaction.getAvailableDelta())
                        .reservedDelta(transaction.getReservedDelta())
                        .availableBalanceAfter(transaction.getAvailableBalanceAfter())
                        .reservedBalanceAfter(transaction.getReservedBalanceAfter())
                        .referenceType(transaction.getReferenceType())
                        .referenceId(transaction.getReferenceId())
                        .description(transaction.getDescription())
                        .createdAt(transaction.getCreatedAt())
                        .build());
    }

    @Override
    @Transactional
    public CheckoutCoinCalculation calculateCheckout(Long userId, BigDecimal originalAmount,
                                                       Long requestedCoinAmount) {
        if (originalAmount == null || originalAmount.signum() < 0) {
            throw new CoinException("Số tiền khóa học không hợp lệ.");
        }
        CoinSystemConfig config = loadConfig();
        if (!Boolean.TRUE.equals(config.getIsEnabled())) {
            return new CheckoutCoinCalculation(normalizeVnd(originalAmount), BigDecimal.ZERO,
                    normalizeVnd(originalAmount), 0L, config.getCoinToVndRate());
        }

        BigDecimal rate = config.getCoinToVndRate();
        if (rate == null || rate.signum() <= 0) {
            throw new CoinException("Tỷ giá Coin không hợp lệ.");
        }

        BigDecimal maxDiscount = normalizeVnd(originalAmount)
                .multiply(config.getMaxDiscountPercent())
                .divide(BigDecimal.valueOf(100), 2, VND_ROUNDING);
        long maxCoinByDiscount = maxDiscount.divide(rate, 0, RoundingMode.DOWN).longValue();

        CoinWallet wallet = getOrCreateWallet(userId);
        long requested = requestedCoinAmount == null ? 0L : Math.max(0L, requestedCoinAmount);
        long coinUsed = Math.min(requested, Math.min(maxCoinByDiscount, wallet.getAvailableBalance()));

        BigDecimal discount = normalizeVnd(BigDecimal.valueOf(coinUsed).multiply(rate));
        if (discount.compareTo(maxDiscount) > 0) {
            discount = maxDiscount;
            coinUsed = discount.divide(rate, 0, RoundingMode.DOWN).longValue();
            discount = normalizeVnd(BigDecimal.valueOf(coinUsed).multiply(rate));
        }
        BigDecimal finalAmount = normalizeVnd(originalAmount.subtract(discount));
        if (finalAmount.signum() < 0) {
            finalAmount = BigDecimal.ZERO;
        }
        return new CheckoutCoinCalculation(normalizeVnd(originalAmount), discount, finalAmount,
                coinUsed, rate);
    }

    @Override
    @Transactional
    public CoinReservationResult reserveForPayment(Long userId, Long paymentId,
                                                    CheckoutCoinCalculation calculation,
                                                    OffsetDateTime expiresAt) {
        if (calculation == null || calculation.coinAmountUsed() == 0L) {
            return new CoinReservationResult(null, 0L);
        }
        if (paymentId == null || userId == null) {
            throw new CoinException("Thông tin reservation không hợp lệ.");
        }
        Optional<CoinReservation> existing = reservationRepository.findByPaymentId(paymentId);
        if (existing.isPresent()) {
            CoinReservation reservation = existing.get();
            if (!userId.equals(reservation.getUserId())) {
                throw new CoinException(HttpStatus.CONFLICT, "Reservation không thuộc ví người dùng.");
            }
            if (!"RESERVED".equalsIgnoreCase(reservation.getStatus())
                    && !"COMMITTED".equalsIgnoreCase(reservation.getStatus())) {
                throw new CoinException(HttpStatus.CONFLICT, "Reservation này đã được giải phóng hoặc hết hạn.");
            }
            return new CoinReservationResult(reservation.getReservationId(), reservation.getCoinAmount());
        }

        CoinWallet wallet = walletRepository.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new CoinException(HttpStatus.NOT_FOUND, "Không tìm thấy ví Coin."));
        long coinAmount = calculation.coinAmountUsed();
        if (coinAmount < 0 || coinAmount > wallet.getAvailableBalance()) {
            throw new CoinException("Số Coin khả dụng không đủ.");
        }

        wallet.setAvailableBalance(wallet.getAvailableBalance() - coinAmount);
        wallet.setReservedBalance(wallet.getReservedBalance() + coinAmount);
        wallet.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        walletRepository.saveAndFlush(wallet);

        CoinTransaction transaction = appendTransaction(
                wallet, userId, "RESERVE", -coinAmount, coinAmount,
                "PAYMENT", String.valueOf(paymentId),
                "reserve-payment-" + paymentId);

        CoinReservation reservation = CoinReservation.builder()
                .paymentId(paymentId)
                .userId(userId)
                .coinAmount(coinAmount)
                .coinToVndRate(calculation.coinToVndRate())
                .discountAmount(calculation.discountAmount())
                .status("RESERVED")
                .expiresAt(expiresAt)
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .updatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
        CoinReservation saved = reservationRepository.save(reservation);
        log.debug("Reserved {} Coin for payment {}", coinAmount, paymentId);
        return new CoinReservationResult(saved.getReservationId(), coinAmount);
    }

    @Override
    @Transactional
    public void commitPaymentReservation(Long paymentId) {
        CoinReservation reservation = reservationRepository.findByPaymentIdForUpdate(paymentId).orElse(null);
        Optional<Payment> paymentOpt = paymentRepository.findById(paymentId);
        if (reservation == null) {
            Payment payment = paymentOpt.orElse(null);
            if (payment != null && payment.getCoinAmountUsed() != null
                    && payment.getCoinAmountUsed() > 0) {
                throw new CoinException(HttpStatus.CONFLICT,
                        "Payment yêu cầu Coin nhưng không có reservation hợp lệ.");
            }
            return;
        }
        if ("COMMITTED".equalsIgnoreCase(reservation.getStatus())) {
            return;
        }
        if (!"RESERVED".equalsIgnoreCase(reservation.getStatus())) {
            throw new CoinException("Reservation không còn ở trạng thái RESERVED.");
        }

        CoinWallet wallet = walletRepository.findByUserIdForUpdate(reservation.getUserId())
                .orElseThrow(() -> new CoinException(HttpStatus.NOT_FOUND, "Không tìm thấy ví Coin."));
        long coinAmount = reservation.getCoinAmount();
        if (coinAmount > wallet.getReservedBalance()) {
            throw new CoinException("Reserved balance không đủ để commit.");
        }

        wallet.setReservedBalance(wallet.getReservedBalance() - coinAmount);
        wallet.setLifetimeSpent(wallet.getLifetimeSpent() + coinAmount);
        wallet.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        walletRepository.saveAndFlush(wallet);

        appendTransaction(wallet, reservation.getUserId(), "SPEND",
                0L, -coinAmount, "PAYMENT", String.valueOf(paymentId),
                "spend-payment-" + paymentId);

        reservation.setStatus("COMMITTED");
        reservation.setCommittedAt(OffsetDateTime.now(ZoneOffset.UTC));
        reservation.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        reservationRepository.save(reservation);

        Optional<Payment> payment = paymentOpt;
        if (payment.isPresent()) {
            Payment p = payment.get();
            Optional<CoinRedemption> existing = redemptionRepository.findByPaymentId(paymentId);
            if (existing.isEmpty()) {
                BigDecimal original = p.getOriginalAmount() != null ? p.getOriginalAmount() : p.getAmount();
                BigDecimal discount = p.getDiscountAmount() != null ? p.getDiscountAmount() : BigDecimal.ZERO;
                CoinRedemption redemption = CoinRedemption.builder()
                        .paymentId(paymentId)
                        .reservationId(reservation.getReservationId())
                        .userId(reservation.getUserId())
                        .originalAmount(original)
                        .coinAmountUsed(coinAmount)
                        .coinToVndRate(reservation.getCoinToVndRate())
                        .discountAmount(discount)
                        .finalAmount(p.getAmount())
                        .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .build();
                redemptionRepository.save(redemption);
            }
            p.setCoinAmountUsed(coinAmount);
            p.setCoinReservationStatus("COMMITTED");
            paymentRepository.save(p);
        }
    }

    @Override
    @Transactional
    public void releasePaymentReservation(Long paymentId) {
        release(paymentId, "RELEASED");
    }

    @Override
    @Transactional
    public void expirePaymentReservation(Long paymentId) {
        release(paymentId, "EXPIRED");
    }

    @Override
    @Transactional
    public boolean processVerifiedReward(Long userId, String ruleCode, String sourceType, String sourceId,
                                         BigDecimal score) {
        if (userId == null || ruleCode == null || ruleCode.isBlank()
                || sourceType == null || sourceType.isBlank()
                || sourceId == null || sourceId.isBlank()) {
            throw new CoinException("Thông tin sự kiện thưởng không hợp lệ.");
        }

        com.jeps.modules.coin.entity.CoinRewardRule rule =
                rewardRuleRepository.findByRuleCodeIgnoreCaseAndIsActiveTrue(ruleCode)
                .orElse(null);
        if (rule == null) {
            return false;
        }

        CoinWallet wallet = getOrCreateWallet(userId);
        java.util.Optional<com.jeps.modules.coin.entity.CoinRewardEvent> existing =
                rewardEventRepository.findByUserIdAndSourceTypeAndSourceId(userId, sourceType, sourceId);
        if (existing.isPresent()) {
            return false;
        }

        if (rule.getMinimumScore() != null
                && (score == null || score.compareTo(rule.getMinimumScore()) < 0)) {
            com.jeps.modules.coin.entity.CoinRewardEvent rejected =
                    com.jeps.modules.coin.entity.CoinRewardEvent.builder()
                            .userId(userId)
                            .ruleId(rule.getRuleId())
                            .activityType(rule.getActivityType())
                            .sourceType(sourceType)
                            .sourceId(sourceId)
                            .rewardAmount(rule.getRewardAmount())
                            .eventStatus("REJECTED")
                            .metadata("{}")
                            .occurredAt(OffsetDateTime.now(ZoneOffset.UTC))
                            .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                            .build();
            rewardEventRepository.save(rejected);
            return false;
        }

        if (Boolean.TRUE.equals(rule.getFirstCompletionOnly())
                && rewardEventRepository.countByUserIdAndRuleIdAndEventStatus(
                        userId, rule.getRuleId(), "GRANTED") > 0) {
            return false;
        }

        if (rule.getDailyLimit() != null) {
            OffsetDateTime startOfDay = OffsetDateTime.now(ZoneOffset.UTC)
                    .withHour(0).withMinute(0).withSecond(0).withNano(0);
            long todayCount = rewardEventRepository
                    .countByUserIdAndRuleIdAndEventStatusAndOccurredAtGreaterThanEqual(
                            userId, rule.getRuleId(), "GRANTED", startOfDay);
            if (todayCount >= rule.getDailyLimit()) {
                return false;
            }
        }

        long rewardAmount = rule.getRewardAmount();
        wallet.setAvailableBalance(wallet.getAvailableBalance() + rewardAmount);
        wallet.setLifetimeEarned(wallet.getLifetimeEarned() + rewardAmount);
        wallet.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        walletRepository.saveAndFlush(wallet);

        CoinTransaction transaction = appendTransaction(
                wallet, userId, "REWARD", rewardAmount, 0L,
                sourceType, sourceId, "reward-" + sourceType + "-" + sourceId);

        com.jeps.modules.coin.entity.CoinRewardEvent event =
                com.jeps.modules.coin.entity.CoinRewardEvent.builder()
                        .userId(userId)
                        .ruleId(rule.getRuleId())
                        .activityType(rule.getActivityType())
                        .sourceType(sourceType)
                        .sourceId(sourceId)
                        .rewardAmount(rewardAmount)
                        .transactionId(transaction.getTransactionId())
                        .eventStatus("GRANTED")
                        .metadata("{}")
                        .occurredAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .build();
        rewardEventRepository.saveAndFlush(event);
        return true;
    }

    @Override
    @Transactional
    public boolean processVerifiedRewardByActivity(Long userId, String activityType, String sourceType,
                                                   String sourceId, BigDecimal score) {
        if (userId == null || activityType == null || sourceType == null || sourceId == null) {
            return false;
        }
        java.util.Optional<com.jeps.modules.coin.entity.CoinRewardRule> rule =
                rewardRuleRepository.findByIsActiveTrueOrderByRuleIdAsc().stream()
                        .filter(item -> activityType.equalsIgnoreCase(item.getActivityType()))
                        .filter(item -> item.getRuleCode().equalsIgnoreCase(
                                activityType.trim() + "_" + sourceType.trim()))
                        .findFirst();
        if (rule.isEmpty()) {
            List<com.jeps.modules.coin.entity.CoinRewardRule> activeRules =
                    rewardRuleRepository.findByIsActiveTrueOrderByRuleIdAsc().stream()
                            .filter(item -> activityType.equalsIgnoreCase(item.getActivityType()))
                            .toList();
            if (activeRules.size() == 1) {
                rule = java.util.Optional.of(activeRules.get(0));
            }
        }
        if (rule.isEmpty()) {
            return false;
        }
        return processVerifiedReward(userId, rule.get().getRuleCode(), sourceType, sourceId, score);
    }

    private void release(Long paymentId, String targetStatus) {
        CoinReservation reservation = reservationRepository.findByPaymentIdForUpdate(paymentId).orElse(null);
        if (reservation == null) {
            return;
        }
        if ("RELEASED".equalsIgnoreCase(reservation.getStatus())
                || "EXPIRED".equalsIgnoreCase(reservation.getStatus())
                || "COMMITTED".equalsIgnoreCase(reservation.getStatus())) {
            return;
        }

        CoinWallet wallet = walletRepository.findByUserIdForUpdate(reservation.getUserId())
                .orElseThrow(() -> new CoinException(HttpStatus.NOT_FOUND, "Không tìm thấy ví Coin."));
        long coinAmount = reservation.getCoinAmount();
        if (coinAmount > wallet.getReservedBalance()) {
            throw new CoinException("Reserved balance không đủ để release.");
        }

        wallet.setReservedBalance(wallet.getReservedBalance() - coinAmount);
        wallet.setAvailableBalance(wallet.getAvailableBalance() + coinAmount);
        wallet.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        walletRepository.saveAndFlush(wallet);

        appendTransaction(wallet, reservation.getUserId(), "EXPIRE".equals(targetStatus) ? "EXPIRE" : "RELEASE",
                coinAmount, -coinAmount, "PAYMENT", String.valueOf(paymentId),
                ("EXPIRE".equals(targetStatus) ? "expire-payment-" : "release-payment-") + paymentId);

        reservation.setStatus(targetStatus);
        reservation.setReleasedAt(OffsetDateTime.now(ZoneOffset.UTC));
        reservation.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        reservationRepository.save(reservation);

        paymentRepository.findById(paymentId).ifPresent(payment -> {
            payment.setCoinReservationStatus(targetStatus);
            paymentRepository.save(payment);
        });
    }

    private CoinTransaction appendTransaction(CoinWallet wallet, Long userId, String type,
                                               long availableDelta, long reservedDelta,
                                               String referenceType, String referenceId,
                                               String idempotencyKey) {
        java.util.Optional<CoinTransaction> existing =
                transactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return existing.get();
        }
        CoinTransaction transaction = CoinTransaction.builder()
                .walletId(wallet.getWalletId())
                .userId(userId)
                .transactionType(type)
                .availableDelta(availableDelta)
                .reservedDelta(reservedDelta)
                .availableBalanceAfter(wallet.getAvailableBalance())
                .reservedBalanceAfter(wallet.getReservedBalance())
                .referenceType(referenceType)
                .referenceId(referenceId)
                .idempotencyKey(idempotencyKey)
                .metadata("{}")
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
        try {
            return transactionRepository.saveAndFlush(transaction);
        } catch (DataIntegrityViolationException exception) {
            return transactionRepository.findByIdempotencyKey(idempotencyKey)
                    .orElseThrow(() -> exception);
        }
    }

    private CoinWallet getOrCreateWallet(Long userId) {
        if (userId == null) {
            throw new CoinException(HttpStatus.UNAUTHORIZED, "Bạn cần đăng nhập.");
        }
        CoinWallet existing = walletRepository.findByUserIdForUpdate(userId).orElse(null);
        if (existing != null) {
            return existing;
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CoinException(HttpStatus.NOT_FOUND, "Không tìm thấy người dùng."));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        CoinWallet wallet = CoinWallet.builder()
                .userId(user.getId())
                .availableBalance(0L)
                .reservedBalance(0L)
                .lifetimeEarned(0L)
                .lifetimeSpent(0L)
                .version(0L)
                .createdAt(now)
                .updatedAt(now)
                .build();
        try {
            return walletRepository.saveAndFlush(wallet);
        } catch (DataIntegrityViolationException exception) {
            return walletRepository.findByUserIdForUpdate(userId)
                    .orElseThrow(() -> exception);
        }
    }

    private CoinSystemConfig loadConfig() {
        return configRepository.findById(CONFIG_ID)
                .orElseThrow(() -> new CoinException(HttpStatus.CONFLICT,
                        "Chưa cấu hình JEPS Coin."));
    }

    private CoinWalletDto toWalletDto(CoinWallet wallet) {
        return CoinWalletDto.builder()
                .walletId(wallet.getWalletId())
                .userId(wallet.getUserId())
                .availableBalance(wallet.getAvailableBalance())
                .reservedBalance(wallet.getReservedBalance())
                .lifetimeEarned(wallet.getLifetimeEarned())
                .lifetimeSpent(wallet.getLifetimeSpent())
                .build();
    }

    private BigDecimal normalizeVnd(BigDecimal amount) {
        if (amount == null) {
            return BigDecimal.ZERO.setScale(2, VND_ROUNDING);
        }
        return amount.setScale(2, VND_ROUNDING);
    }
}
