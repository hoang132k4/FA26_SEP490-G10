package com.jeps.modules.coin.controller;

import com.jeps.modules.coin.dto.CoinRewardRuleForm;
import com.jeps.modules.coin.entity.CoinRewardRule;
import com.jeps.modules.coin.service.CoinManagerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/manager/coins")
@PreAuthorize("hasRole('MANAGER') and !hasRole('ADMIN')")
public class ManagerCoinApiController {
    private final CoinManagerService managerService;

    @GetMapping("/reward-rules")
    public Page<CoinRewardRule> getRules(@RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tham số phân trang không hợp lệ.");
        }
        return managerService.getRewardRules(PageRequest.of(page, size));
    }

    @PostMapping("/reward-rules")
    public CoinRewardRule createRule(@Valid @RequestBody CoinRewardRuleForm form) {
        return managerService.createRewardRule(form);
    }

    @PutMapping("/reward-rules/{ruleId}")
    public CoinRewardRule updateRule(@PathVariable Long ruleId,
                                     @Valid @RequestBody CoinRewardRuleForm form) {
        return managerService.updateRewardRule(ruleId, form);
    }

    @PostMapping("/reward-rules/{ruleId}/enable")
    public void enableRule(@PathVariable Long ruleId) {
        managerService.setRewardRuleActive(ruleId, true);
    }

    @PostMapping("/reward-rules/{ruleId}/disable")
    public void disableRule(@PathVariable Long ruleId) {
        managerService.setRewardRuleActive(ruleId, false);
    }

    @GetMapping("/reward-events")
    public Object getEvents(@RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tham số phân trang không hợp lệ.");
        }
        return managerService.getRewardEvents(PageRequest.of(page, size));
    }
}
