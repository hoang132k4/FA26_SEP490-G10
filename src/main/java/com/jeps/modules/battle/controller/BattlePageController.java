package com.jeps.modules.battle.controller;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class BattlePageController {
    @GetMapping("/battle")
    public String battleLanding(Model model,
                                @AuthenticationPrincipal Object principal,
                                @RequestParam(required=false) Long roomId,
                                @RequestParam(required=false) Long matchId) {
        model.addAttribute("roomId",roomId);
        model.addAttribute("matchId",matchId);
        model.addAttribute("currentUserId", AuthenticatedUserIdResolver.requireId(principal));
        model.addAttribute("activeMenu","battle");
        model.addAttribute("pageTitle","JEPS Battle Arena");
        return "pages/battle/arena";
    }

    @GetMapping("/battle/leaderboard")
    public String leaderboard(Model model, @AuthenticationPrincipal Object principal) {
        model.addAttribute("currentUserId", AuthenticatedUserIdResolver.requireId(principal));
        model.addAttribute("activeMenu","battle");
        model.addAttribute("pageTitle","Bảng xếp hạng Battle");
        return "pages/battle/leaderboard";
    }
}
