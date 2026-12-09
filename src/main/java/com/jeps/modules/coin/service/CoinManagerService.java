package com.jeps.modules.coin.service;

import com.jeps.modules.coin.dto.CoinConfigDto;
import com.jeps.modules.coin.dto.CoinRewardEventDto;
import com.jeps.modules.coin.dto.CoinRewardRuleDto;
import com.jeps.modules.coin.dto.CoinRewardRuleForm;
import com.jeps.modules.coin.entity.CoinRewardRule;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;

public interface CoinManagerService {
    Page<CoinRewardRule> getRewardRules(Pageable pageable);
    CoinRewardRule getRewardRule(Long ruleId);
    CoinRewardRule createRewardRule(CoinRewardRuleForm form);
    CoinRewardRule updateRewardRule(Long ruleId, CoinRewardRuleForm form);
    void setRewardRuleActive(Long ruleId, boolean active);
    void applySimpleRewardSetup();
    Page<CoinRewardEventDto> getRewardEvents(Pageable pageable);
    CoinConfigDto getConfig();
    CoinConfigDto updateConfig(BigDecimal coinToVndRate, BigDecimal maxDiscountPercent,
                               BigDecimal learningBudget, BigDecimal battleBudget);
}
