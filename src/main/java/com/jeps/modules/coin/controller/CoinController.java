package com.jeps.modules.coin.controller;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
import com.jeps.modules.coin.dto.CoinConfigDto;
import com.jeps.modules.coin.dto.CoinRewardRuleDto;
import com.jeps.modules.coin.dto.CoinTransactionDto;
import com.jeps.modules.coin.dto.CoinWalletDto;
import com.jeps.modules.coin.service.CoinService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/coins")
public class CoinController {
    private final CoinService coinService;

    @GetMapping("/wallet")
    public CoinWalletDto getWallet(@AuthenticationPrincipal Object principal) {
        return coinService.getWallet(AuthenticatedUserIdResolver.requireId(principal));
    }

    @GetMapping("/transactions")
    public Page<CoinTransactionDto> getTransactions(
            @AuthenticationPrincipal Object principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tham số phân trang không hợp lệ.");
        }
        return coinService.getTransactions(AuthenticatedUserIdResolver.requireId(principal), PageRequest.of(page, size));
    }

    @GetMapping("/reward-rules")
    public List<CoinRewardRuleDto> getRewardRules() {
        return coinService.getActiveRewardRules();
    }

    @GetMapping("/config")
    public CoinConfigDto getConfig() {
        return coinService.getConfig();
    }
}
