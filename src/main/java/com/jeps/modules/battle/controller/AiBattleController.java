package com.jeps.modules.battle.controller;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
import com.jeps.modules.battle.service.AiBattleService;
import com.jeps.modules.battle.service.AiOpponentStrategy;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/battle/ai")
public class AiBattleController {
    private final AiBattleService aiBattleService;

    @GetMapping("/difficulties")
    public List<Map<String,Object>> difficulties(){
        List<Map<String,Object>> result=new ArrayList<>();
        for(String name:new String[]{"EASY","NORMAL","HARD","EXPERT"}){
            AiOpponentStrategy.AiProfile profile=AiOpponentStrategy.resolve(name);
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("difficulty",name);
            item.put("accuracyPercent",(int)Math.round(profile.accuracy()*100));
            item.put("minResponseSeconds",profile.minResponseMs()/1000);
            item.put("maxResponseSeconds",profile.maxResponseMs()/1000);
            result.add(item);
        }
        return result;
    }

    @PostMapping("/matches")
    public Map<String,Object> createMatch(@AuthenticationPrincipal Object user,
                                          @RequestParam String jlptLevel,
                                          @RequestParam(defaultValue="NORMAL") String difficulty,
                                          @RequestParam(defaultValue="10") Integer questionCount,
                                          @RequestParam(defaultValue="180") Integer durationSeconds){
        return aiBattleService.createAiMatch(AuthenticatedUserIdResolver.requireId(user),jlptLevel,difficulty,questionCount,durationSeconds);
    }

    @GetMapping("/matches/{matchId}/state")
    public ResponseEntity<Map<String,Object>> state(@AuthenticationPrincipal Object user,
                                                     @PathVariable Long matchId){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(aiBattleService.getAiMatchState(
                        AuthenticatedUserIdResolver.requireId(user),matchId));
    }

    @GetMapping("/matches/{matchId}/result")
    public ResponseEntity<Map<String,Object>> result(@AuthenticationPrincipal Object user,
                                                      @PathVariable Long matchId){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(aiBattleService.getAiMatchResult(
                        AuthenticatedUserIdResolver.requireId(user),matchId));
    }

    @PostMapping("/matches/{matchId}/leave")
    public Map<String,Object> leave(@AuthenticationPrincipal Object user,
                                    @PathVariable Long matchId){
        return aiBattleService.leaveAiMatch(AuthenticatedUserIdResolver.requireId(user),matchId);
    }
}
