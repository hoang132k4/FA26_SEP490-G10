package com.jeps.modules.battle.controller;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
import com.jeps.modules.battle.dto.BattleAnswerResult;
import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleRoom;
import com.jeps.modules.battle.service.BattleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/battle")
public class BattleController {
    private final BattleService battleService;

    @PostMapping("/rooms")
    public BattleRoom createRoom(@AuthenticationPrincipal Object user,
                                 @RequestParam String mode,
                                 @RequestParam(defaultValue="2") int maxPlayers,
                                 @RequestParam(defaultValue="N5") String jlptLevel) {
        return battleService.createRoom(requireUser(user),mode,maxPlayers,jlptLevel);
    }

    @PostMapping("/matchmaking")
    public BattleRoom findMatch(@AuthenticationPrincipal Object user,
                                @RequestParam String mode,
                                @RequestParam(defaultValue="2") int maxPlayers,
                                @RequestParam(defaultValue="N5") String jlptLevel) {
        return battleService.findMatch(requireUser(user),mode,maxPlayers,jlptLevel);
    }

    @PostMapping("/rooms/{roomCode}/join")
    public BattleRoom joinRoom(@AuthenticationPrincipal Object user,
                               @PathVariable String roomCode) {
        return battleService.joinRoom(requireUser(user),roomCode);
    }

    @GetMapping("/rooms/{roomId}")
    public BattleRoom getRoom(@AuthenticationPrincipal Object user,
                              @PathVariable Long roomId) {
        return battleService.getRoom(requireUser(user),roomId);
    }

    @GetMapping("/rooms/{roomId}/state")
    public Map<String,Object> getRoomState(@AuthenticationPrincipal Object user,
                                           @PathVariable Long roomId) {
        return battleService.getRoomState(requireUser(user), roomId);
    }

    @PostMapping("/rooms/{roomId}/leave")
    public BattleRoom leaveRoom(@AuthenticationPrincipal Object user,
                                @PathVariable Long roomId) {
        return battleService.leaveRoom(requireUser(user),roomId);
    }

    @PostMapping("/rooms/{roomId}/ready")
    public BattleRoom setReady(@AuthenticationPrincipal Object user,
                               @PathVariable Long roomId,
                               @RequestParam(defaultValue="true") boolean ready) {
        return battleService.setReady(requireUser(user),roomId,ready);
    }

    @PostMapping("/rooms/{roomId}/start")
    public BattleMatch startMatch(@AuthenticationPrincipal Object user,
                                  @PathVariable Long roomId) {
        return battleService.startMatch(requireUser(user),roomId);
    }

    @GetMapping("/matches/{matchId}")
    public BattleMatch getMatch(@AuthenticationPrincipal Object user,
                                @PathVariable Long matchId) {
        return battleService.getMatch(requireUser(user),matchId);
    }

    @PostMapping("/matches/{matchId}/leave")
    public Map<String,Object> leaveMatch(@AuthenticationPrincipal Object user,
                                         @PathVariable Long matchId) {
        return battleService.leaveMatch(requireUser(user),matchId);
    }

    @GetMapping("/rooms/{roomId}/players")
    public List<Map<String,Object>> getRoomPlayers(@AuthenticationPrincipal Object user,
                                                   @PathVariable Long roomId) {
        return battleService.getRoomPlayers(requireUser(user),roomId);
    }

    @GetMapping("/matches/{matchId}/result")
    public Object getMatchResult(@AuthenticationPrincipal Object user,
                                 @PathVariable Long matchId) {
        return battleService.getMatchResult(requireUser(user),matchId);
    }

    @GetMapping("/matches/{matchId}/questions")
    public Map<String,Object> getQuestions(@AuthenticationPrincipal Object user,
                                           @PathVariable Long matchId) {
        return battleService.getActiveQuestions(requireUser(user),matchId);
    }

    @GetMapping("/matches/{matchId}/state")
    public ResponseEntity<Map<String,Object>> getMatchState(@AuthenticationPrincipal Object user,
                                                             @PathVariable Long matchId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(battleService.getMatchState(requireUser(user),matchId));
    }

    @PostMapping("/matches/{matchId}/timeout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void finalizeTimedOutMatch(@AuthenticationPrincipal Object user,
                                      @PathVariable Long matchId) {
        Long userId=requireUser(user);
        battleService.getMatch(userId,matchId);
        battleService.finalizeTimedOutMatch(matchId);
    }

    @PostMapping("/matches/{matchId}/answers")
    public BattleAnswerResult submitAnswer(@AuthenticationPrincipal Object user,
                                           @PathVariable Long matchId,
                                           @RequestParam Long battleQuestionId,
                                           @RequestParam String answer,
                                           @RequestParam(required=false) Integer responseTimeMs,
                                           @RequestParam(required=false) String requestId) {
        return battleService.submitAnswer(
                requireUser(user),matchId,battleQuestionId,answer,responseTimeMs,requestId);
    }

    @PostMapping("/matches/{matchId}/finish")
    public BattleMatch finishMatch(@AuthenticationPrincipal Object user,
                                   @PathVariable Long matchId) {
        return battleService.finishMatch(requireUser(user),matchId);
    }

    @GetMapping("/leaderboard")
    public Object leaderboard(@RequestParam(defaultValue="1V1") String mode,
                              @RequestParam(defaultValue="ALL_TIME") String period) {
        return battleService.getLeaderboard(mode,period);
    }

    @GetMapping("/me/overview")
    public Map<String,Object> getMyOverview(@AuthenticationPrincipal Object user) {
        return battleService.getPlayerOverview(requireUser(user));
    }

    private Long requireUser(Object user) {
        return AuthenticatedUserIdResolver.requireId(user);
    }
}
