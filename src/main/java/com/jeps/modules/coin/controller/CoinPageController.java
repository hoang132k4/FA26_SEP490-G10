package com.jeps.modules.coin.controller;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
import com.jeps.modules.coin.dto.CoinWalletDto;
import com.jeps.modules.coin.service.CoinService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequiredArgsConstructor
public class CoinPageController {
    private final CoinService coinService;

    @GetMapping("/coins")
    public String coinWallet(@AuthenticationPrincipal Object principal,
                             @RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "20") int size,
                             Model model) {
        Long userId;
        try {
            userId = AuthenticatedUserIdResolver.requireId(principal);
        } catch (ResponseStatusException exception) {
            return "redirect:/auth/login";
        }
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tham số phân trang không hợp lệ.");
        }
        CoinWalletDto wallet = coinService.getWallet(userId);
        model.addAttribute("wallet", wallet);
        model.addAttribute("transactions", coinService.getTransactions(
                userId, org.springframework.data.domain.PageRequest.of(page, size)));
        model.addAttribute("rewardRules", coinService.getActiveRewardRules());
        model.addAttribute("coinConfig", coinService.getConfig());
        model.addAttribute("activeMenu", "coins");
        model.addAttribute("pageTitle", "Ví JEPS Coin");
        return "pages/coin/wallet";
    }
}
