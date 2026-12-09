package com.jeps.modules.coin.service.impl;

import com.jeps.modules.coin.dto.CoinConfigDto;
import com.jeps.modules.coin.dto.CoinRewardEventDto;
import com.jeps.modules.coin.dto.CoinRewardRuleForm;
import com.jeps.modules.coin.entity.CoinRewardEvent;
import com.jeps.modules.coin.entity.CoinRewardRule;
import com.jeps.modules.coin.entity.CoinSystemConfig;
import com.jeps.modules.coin.exception.CoinException;
import com.jeps.modules.coin.repository.CoinRewardEventRepository;
import com.jeps.modules.coin.repository.CoinRewardRuleRepository;
import com.jeps.modules.coin.repository.CoinSystemConfigRepository;
import com.jeps.modules.coin.service.CoinManagerService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CoinManagerServiceImpl implements CoinManagerService {
    private static final short CONFIG_ID = 1;
    private static final Set<String> ACTIVITY_TYPES =
            Set.of("LESSON", "QUIZ", "EXAM", "EXERCISE", "BATTLE");
    private static final BigDecimal FIXED_RATE = new BigDecimal("100");
    private static final BigDecimal FIXED_MAX_DISCOUNT = new BigDecimal("20");
    private static final BigDecimal FIXED_LEARNING = new BigDecimal("50");
    private static final BigDecimal FIXED_BATTLE = new BigDecimal("50");
    private static final Set<String> SIMPLE_RULE_CODES = Set.of(
            "LESSON_LESSON_COMPLETION",
            "LESSON_COURSE_COMPLETION",
            "QUIZ_QUIZ_RESULT",
            "BATTLE_BATTLE_WIN");

    private final CoinRewardRuleRepository ruleRepository;
    private final CoinRewardEventRepository eventRepository;
    private final CoinSystemConfigRepository configRepository;
    private final UserRepository userRepository;

    @Override
    @Transactional(readOnly = true)
    public Page<CoinRewardRule> getRewardRules(Pageable pageable) {
        return ruleRepository.findAllByOrderByRuleIdDesc(pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public CoinRewardRule getRewardRule(Long ruleId) {
        return ruleRepository.findById(ruleId)
                .orElseThrow(() -> new CoinException(HttpStatus.NOT_FOUND, "Không tìm thấy reward rule."));
    }

    @Override
    @Transactional
    public CoinRewardRule createRewardRule(CoinRewardRuleForm form) {
        validateForm(form);
        if (ruleRepository.existsByRuleCodeIgnoreCase(form.getRuleCode().trim())) {
            throw new CoinException(HttpStatus.CONFLICT, "Mã reward rule đã tồn tại.");
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        CoinRewardRule rule = CoinRewardRule.builder()
                .ruleCode(form.getRuleCode().trim().toUpperCase(Locale.ROOT))
                .activityType(form.getActivityType().trim().toUpperCase(Locale.ROOT))
                .displayName(form.getDisplayName().trim())
                .rewardAmount(form.getRewardAmount())
                .minimumScore(form.getMinimumScore())
                .firstCompletionOnly(Boolean.TRUE.equals(form.getFirstCompletionOnly()))
                .dailyLimit(form.getDailyLimit())
                .isActive(Boolean.TRUE.equals(form.getIsActive()))
                .description(form.getDescription())
                .createdAt(now)
                .updatedAt(now)
                .build();
        return ruleRepository.save(rule);
    }

    @Override
    @Transactional
    public CoinRewardRule updateRewardRule(Long ruleId, CoinRewardRuleForm form) {
        validateForm(form);
        CoinRewardRule rule = getRewardRule(ruleId);
        ruleRepository.findByRuleCodeIgnoreCase(form.getRuleCode().trim())
                .filter(existing -> !existing.getRuleId().equals(ruleId))
                .ifPresent(existing -> {
                    throw new CoinException(HttpStatus.CONFLICT, "Mã reward rule đã tồn tại.");
                });
        rule.setRuleCode(form.getRuleCode().trim().toUpperCase(Locale.ROOT));
        rule.setActivityType(form.getActivityType().trim().toUpperCase(Locale.ROOT));
        rule.setDisplayName(form.getDisplayName().trim());
        rule.setRewardAmount(form.getRewardAmount());
        rule.setMinimumScore(form.getMinimumScore());
        rule.setFirstCompletionOnly(Boolean.TRUE.equals(form.getFirstCompletionOnly()));
        rule.setDailyLimit(form.getDailyLimit());
        rule.setIsActive(Boolean.TRUE.equals(form.getIsActive()));
        rule.setDescription(form.getDescription());
        rule.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        return ruleRepository.save(rule);
    }

    @Override
    @Transactional
    public void setRewardRuleActive(Long ruleId, boolean active) {
        CoinRewardRule rule = getRewardRule(ruleId);
        if (active && "FLASHCARD".equalsIgnoreCase(rule.getActivityType())) {
            throw new CoinException(HttpStatus.BAD_REQUEST,
                    "Flashcard chưa có lịch sử ôn tập theo từng người dùng nên không thể bật thưởng.");
        }
        rule.setIsActive(active);
        rule.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        ruleRepository.save(rule);
    }

    @Override
    @Transactional
    public void applySimpleRewardSetup() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Set<String> managedActivities = Set.of("LESSON", "QUIZ", "BATTLE", "FLASHCARD");
        for (CoinRewardRule rule : ruleRepository.findByIsActiveTrueOrderByRuleIdAsc()) {
            if (managedActivities.contains(rule.getActivityType().toUpperCase(Locale.ROOT))
                    && !SIMPLE_RULE_CODES.contains(rule.getRuleCode().toUpperCase(Locale.ROOT))) {
                rule.setIsActive(false);
                rule.setUpdatedAt(now);
                ruleRepository.save(rule);
            }
        }

        upsertSimpleRule("LESSON_LESSON_COMPLETION", "LESSON", "Hoàn thành bài học",
                5L, now);
        upsertSimpleRule("LESSON_COURSE_COMPLETION", "LESSON", "Hoàn thành khóa học",
                10L, now);
        upsertSimpleRule("QUIZ_QUIZ_RESULT", "QUIZ", "Hoàn thành bài luyện tập",
                5L, now);
        upsertSimpleRule("BATTLE_BATTLE_WIN", "BATTLE", "Thắng trận Battle",
                5L, now);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CoinRewardEventDto> getRewardEvents(Pageable pageable) {
        Page<CoinRewardEvent> events = eventRepository.findAllByOrderByOccurredAtDesc(pageable);
        List<Long> userIds = events.getContent().stream()
                .map(CoinRewardEvent::getUserId)
                .distinct()
                .toList();
        Map<Long, User> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, user -> user));
        return events.map(event -> CoinRewardEventDto.builder()
                .rewardEventId(event.getRewardEventId())
                .userId(event.getUserId())
                .userName(users.containsKey(event.getUserId())
                        ? users.get(event.getUserId()).getFullName()
                        : "Người dùng #" + event.getUserId())
                .activityType(event.getActivityType())
                .sourceType(event.getSourceType())
                .sourceId(event.getSourceId())
                .rewardAmount(event.getRewardAmount())
                .eventStatus(event.getEventStatus())
                .occurredAt(event.getOccurredAt())
                .createdAt(event.getCreatedAt())
                .build());
    }

    @Override
    @Transactional(readOnly = true)
    public CoinConfigDto getConfig() {
        CoinSystemConfig config = getConfigEntity();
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
    @Transactional
    public CoinConfigDto updateConfig(BigDecimal coinToVndRate, BigDecimal maxDiscountPercent,
                                      BigDecimal learningBudget, BigDecimal battleBudget) {
        if (coinToVndRate == null || coinToVndRate.compareTo(FIXED_RATE) != 0
                || maxDiscountPercent == null || maxDiscountPercent.compareTo(FIXED_MAX_DISCOUNT) != 0
                || learningBudget == null || learningBudget.compareTo(FIXED_LEARNING) != 0
                || battleBudget == null || battleBudget.compareTo(FIXED_BATTLE) != 0) {
            throw new CoinException(HttpStatus.BAD_REQUEST,
                    "Chỉ được giữ nguyên: 1 Coin = 100 VND, giảm tối đa 20%, ngân sách learning/battle 50/50.");
        }
        CoinSystemConfig config = getConfigEntity();
        config.setCoinToVndRate(FIXED_RATE);
        config.setMaxDiscountPercent(FIXED_MAX_DISCOUNT);
        config.setLearningRewardBudgetPercent(FIXED_LEARNING);
        config.setBattleRewardBudgetPercent(FIXED_BATTLE);
        config.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        configRepository.save(config);
        return getConfig();
    }

    private CoinSystemConfig getConfigEntity() {
        return configRepository.findById(CONFIG_ID)
                .orElseThrow(() -> new CoinException(HttpStatus.CONFLICT,
                        "coin_system_config chưa được cấu hình."));
    }

    private void validateForm(CoinRewardRuleForm form) {
        if (form == null) {
            throw new CoinException(HttpStatus.BAD_REQUEST, "Dữ liệu reward rule không hợp lệ.");
        }
        if (form.getRewardAmount() == null || form.getRewardAmount() <= 0) {
            throw new CoinException(HttpStatus.BAD_REQUEST, "Reward amount phải lớn hơn 0.");
        }
        if (form.getMinimumScore() != null
                && (form.getMinimumScore().compareTo(BigDecimal.ZERO) < 0
                || form.getMinimumScore().compareTo(new BigDecimal("100")) > 0)) {
            throw new CoinException(HttpStatus.BAD_REQUEST, "Minimum score phải trong khoảng 0–100.");
        }
        if (form.getDailyLimit() != null && form.getDailyLimit() <= 0) {
            throw new CoinException(HttpStatus.BAD_REQUEST, "Daily limit phải lớn hơn 0 hoặc để trống.");
        }
        String activity = form.getActivityType() == null
                ? "" : form.getActivityType().trim().toUpperCase(Locale.ROOT);
        if (!ACTIVITY_TYPES.contains(activity)) {
            throw new CoinException(HttpStatus.BAD_REQUEST, "Activity type không hợp lệ.");
        }
    }

    private void upsertSimpleRule(String ruleCode, String activityType, String displayName,
                                  long rewardAmount, OffsetDateTime now) {
        CoinRewardRule rule = ruleRepository.findByRuleCodeIgnoreCase(ruleCode)
                .orElseGet(() -> CoinRewardRule.builder()
                        .ruleCode(ruleCode)
                        .createdAt(now)
                        .build());
        rule.setActivityType(activityType);
        rule.setDisplayName(displayName);
        rule.setRewardAmount(rewardAmount);
        rule.setMinimumScore(null);
        rule.setFirstCompletionOnly(false);
        rule.setDailyLimit(null);
        rule.setIsActive(true);
        rule.setDescription("Quy tắc Coin đơn giản do Manager cấu hình.");
        rule.setUpdatedAt(now);
        ruleRepository.save(rule);
    }
}
