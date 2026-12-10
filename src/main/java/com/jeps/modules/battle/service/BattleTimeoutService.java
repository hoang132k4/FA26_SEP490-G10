package com.jeps.modules.battle.service;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.repository.BattleMatchRepository;
import com.jeps.modules.battle.service.BattleStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class BattleTimeoutService {
    private final BattleMatchRepository matchRepository;
    private final BattleService battleService;

    @Scheduled(fixedDelayString = "${battle.timeout-sweep-ms:1000}")
    public void finalizeTimedOutMatches() {
        for (BattleMatch match : matchRepository.findByMatchStatus(BattleStatus.Match.IN_PROGRESS)) {
            battleService.advanceTimedOutQuestion(match.getMatchId());
        }
    }
}
