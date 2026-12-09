package com.jeps.modules.coin.controller;

import com.jeps.modules.coin.dto.CoinRewardRuleForm;
import com.jeps.modules.coin.exception.CoinException;
import com.jeps.modules.coin.service.CoinManagerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;

@Controller
@RequiredArgsConstructor
@RequestMapping("/manager/coins")
@PreAuthorize("hasRole('MANAGER') and !hasRole('ADMIN')")
public class ManagerCoinController {
    private final CoinManagerService managerService;

    @GetMapping({"/rules", ""})
    public String rewardRules(@RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size,
                              Model model) {
        validatePage(page, size);
        model.addAttribute("rules", managerService.getRewardRules(PageRequest.of(page, size)));
        model.addAttribute("activeMenu", "manager-coins");
        model.addAttribute("pageTitle", "JEPS Coin - Quy tắc thưởng");
        return "pages/manager/coin/rules";
    }

    @PostMapping("/quick-setup")
    public String applySimpleRewardSetup(RedirectAttributes redirectAttributes) {
        managerService.applySimpleRewardSetup();
        redirectAttributes.addFlashAttribute("successMessage",
                "Đã áp dụng: bài học 5 Coin, hoàn thành khóa học 10 Coin, luyện tập 5 Coin, thắng Battle 5 Coin. Flashcard không thưởng Coin.");
        return "redirect:/manager/coins/rules";
    }

    @GetMapping("/rules/new")
    public String newRewardRule(Model model) {
        model.addAttribute("form", new CoinRewardRuleForm());
        model.addAttribute("activityTypes", new String[]{"LESSON", "QUIZ", "EXAM", "EXERCISE", "BATTLE"});
        model.addAttribute("activeMenu", "manager-coins");
        model.addAttribute("pageTitle", "Tạo quy tắc thưởng");
        return "pages/manager/coin/rule-form";
    }

    @PostMapping("/rules")
    public String createRewardRule(@Valid @ModelAttribute("form") CoinRewardRuleForm form,
                                   BindingResult bindingResult,
                                   Model model,
                                   RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("activityTypes", new String[]{"LESSON", "QUIZ", "EXAM", "EXERCISE", "BATTLE"});
            model.addAttribute("activeMenu", "manager-coins");
            model.addAttribute("pageTitle", "Tạo quy tắc thưởng");
            return "pages/manager/coin/rule-form";
        }
        try {
            managerService.createRewardRule(form);
            redirectAttributes.addFlashAttribute("successMessage", "Đã tạo quy tắc thưởng.");
            return "redirect:/manager/coins/rules";
        } catch (CoinException exception) {
            bindingResult.reject("coinRuleError", exception.getMessage());
            model.addAttribute("activityTypes", new String[]{"LESSON", "QUIZ", "EXAM", "EXERCISE", "BATTLE"});
            model.addAttribute("activeMenu", "manager-coins");
            model.addAttribute("pageTitle", "Tạo quy tắc thưởng");
            return "pages/manager/coin/rule-form";
        }
    }

    @GetMapping("/rules/{ruleId}/edit")
    public String editRewardRule(@PathVariable Long ruleId, Model model) {
        var rule = managerService.getRewardRule(ruleId);
        CoinRewardRuleForm form = new CoinRewardRuleForm();
        form.setRuleCode(rule.getRuleCode());
        form.setActivityType(rule.getActivityType());
        form.setDisplayName(rule.getDisplayName());
        form.setRewardAmount(rule.getRewardAmount());
        form.setMinimumScore(rule.getMinimumScore());
        form.setFirstCompletionOnly(rule.getFirstCompletionOnly());
        form.setDailyLimit(rule.getDailyLimit());
        form.setIsActive(rule.getIsActive());
        form.setDescription(rule.getDescription());
        model.addAttribute("form", form);
        model.addAttribute("ruleId", ruleId);
        model.addAttribute("activityTypes", new String[]{"LESSON", "QUIZ", "EXAM", "EXERCISE", "BATTLE"});
        model.addAttribute("activeMenu", "manager-coins");
        model.addAttribute("pageTitle", "Cập nhật quy tắc thưởng");
        return "pages/manager/coin/rule-form";
    }

    @PostMapping("/rules/{ruleId}")
    public String updateRewardRule(@PathVariable Long ruleId,
                                   @Valid @ModelAttribute("form") CoinRewardRuleForm form,
                                   BindingResult bindingResult,
                                   Model model,
                                   RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("ruleId", ruleId);
            model.addAttribute("activityTypes", new String[]{"LESSON", "QUIZ", "EXAM", "EXERCISE", "BATTLE"});
            model.addAttribute("activeMenu", "manager-coins");
            model.addAttribute("pageTitle", "Cập nhật quy tắc thưởng");
            return "pages/manager/coin/rule-form";
        }
        try {
            managerService.updateRewardRule(ruleId, form);
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật quy tắc thưởng.");
            return "redirect:/manager/coins/rules";
        } catch (CoinException exception) {
            bindingResult.reject("coinRuleError", exception.getMessage());
            model.addAttribute("ruleId", ruleId);
            model.addAttribute("activityTypes", new String[]{"LESSON", "QUIZ", "EXAM", "EXERCISE", "BATTLE"});
            model.addAttribute("activeMenu", "manager-coins");
            model.addAttribute("pageTitle", "Cập nhật quy tắc thưởng");
            return "pages/manager/coin/rule-form";
        }
    }

    @PostMapping("/rules/{ruleId}/enable")
    public String enableRewardRule(@PathVariable Long ruleId, RedirectAttributes redirectAttributes) {
        try {
            managerService.setRewardRuleActive(ruleId, true);
            redirectAttributes.addFlashAttribute("successMessage", "Đã bật quy tắc thưởng.");
        } catch (CoinException exception) {
            redirectAttributes.addFlashAttribute("errorMessage", exception.getMessage());
        }
        return "redirect:/manager/coins/rules";
    }

    @PostMapping("/rules/{ruleId}/disable")
    public String disableRewardRule(@PathVariable Long ruleId, RedirectAttributes redirectAttributes) {
        try {
            managerService.setRewardRuleActive(ruleId, false);
            redirectAttributes.addFlashAttribute("successMessage", "Đã tắt quy tắc thưởng.");
        } catch (CoinException exception) {
            redirectAttributes.addFlashAttribute("errorMessage", exception.getMessage());
        }
        return "redirect:/manager/coins/rules";
    }

    @GetMapping("/events")
    public String rewardEvents(@RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size,
                               Model model) {
        validatePage(page, size);
        model.addAttribute("events", managerService.getRewardEvents(PageRequest.of(page, size)));
        model.addAttribute("activeMenu", "manager-coins");
        model.addAttribute("pageTitle", "Lịch sử thưởng Coin");
        return "pages/manager/coin/events";
    }

    @GetMapping("/config")
    public String systemConfig(Model model) {
        model.addAttribute("coinConfig", managerService.getConfig());
        model.addAttribute("activeMenu", "manager-coins");
        model.addAttribute("pageTitle", "Cấu hình JEPS Coin");
        return "pages/manager/coin/config";
    }

    @PostMapping("/config")
    public String updateConfig(@RequestParam BigDecimal coinToVndRate,
                               @RequestParam BigDecimal maxDiscountPercent,
                               @RequestParam BigDecimal learningBudget,
                               @RequestParam BigDecimal battleBudget,
                               RedirectAttributes redirectAttributes) {
        try {
            managerService.updateConfig(coinToVndRate, maxDiscountPercent, learningBudget, battleBudget);
            redirectAttributes.addFlashAttribute("successMessage", "Cấu hình JEPS Coin đã được xác nhận.");
        } catch (CoinException exception) {
            redirectAttributes.addFlashAttribute("errorMessage", exception.getMessage());
        }
        return "redirect:/manager/coins/config";
    }

    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Tham số phân trang không hợp lệ.");
        }
    }
}
