package com.jeps.modules.battle.service;

import com.jeps.modules.battle.repository.BattleMatchRepository;
import com.jeps.modules.battle.service.BattleStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
@RequiredArgsConstructor
public class BattleTimeoutService {
    private final BattleMatchRepository matchRepository;
    private final BattleService battleService;

    @Value("${battle.timeout-sweep-batch-size:100}")
    private int batchSize=100;

    @Scheduled(fixedDelayString = "${battle.timeout-sweep-ms:5000}")
    public void finalizeTimedOutMatches() {
        for (BattleMatchRepository.MatchDeadlineCandidate match :
                matchRepository.findDueMatchCandidatesByStatus(
                        BattleStatus.Match.IN_PROGRESS,
                        OffsetDateTime.now(ZoneOffset.UTC),
                        PageRequest.of(0,batchSize))) {
            battleService.finalizeTimedOutMatch(match.getMatchId());
        }
    }
}
