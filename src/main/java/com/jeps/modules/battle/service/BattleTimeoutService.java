package com.jeps.modules.battle.service;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.repository.BattleMatchRepository;
import com.jeps.modules.battle.repository.BattleAiParticipantRepository;
import com.jeps.modules.battle.service.BattleStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
@RequiredArgsConstructor
public class BattleTimeoutService {
    private final BattleMatchRepository matchRepository;
    private final BattleAiParticipantRepository aiParticipantRepository;
    private final BattleService battleService;
    private final SimpMessagingTemplate messagingTemplate;
    private final Map<Long,Integer> lastQuestionIndex=new ConcurrentHashMap<>();

    @Scheduled(fixedDelayString = "${battle.timeout-sweep-ms:5000}")
    public void finalizeTimedOutMatches() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        for (BattleMatch match : matchRepository.findByMatchStatus(BattleStatus.Match.IN_PROGRESS)) {
            if (match.getStartedAt() == null) continue;
            if (aiParticipantRepository.findByMatchId(match.getMatchId()).isPresent()) continue;
            if (now.isAfter(match.getStartedAt().plusSeconds(match.getDurationSeconds()))) {
                battleService.finalizeExpiredMatch(match.getMatchId());
                lastQuestionIndex.remove(match.getMatchId());
                continue;
            }
            int count=match.getQuestionCount()==null?0:match.getQuestionCount();
            if(count<=0) continue;
            long seconds=Math.max(1L,(long)match.getDurationSeconds()/count);
            long elapsed=java.time.Duration.between(match.getStartedAt(),now).getSeconds();
            int index=(int)Math.min(count-1L,Math.max(0L,elapsed/seconds));
            Integer previous=lastQuestionIndex.put(match.getMatchId(),index);
            if(previous==null){
                messagingTemplate.convertAndSend("/topic/battle/match."+match.getMatchId()+".event",
                        Map.of("type","QUESTION_STARTED","matchId",match.getMatchId(),
                                "currentQuestionIndex",index,
                                "questionStartedAt",match.getStartedAt().plusSeconds((long)index*seconds).toString(),
                                "questionDeadline",match.getStartedAt().plusSeconds((long)(index+1)*seconds).toString()));
            }else if(index>previous){
                messagingTemplate.convertAndSend("/topic/battle/match."+match.getMatchId()+".event",
                        Map.of("type","QUESTION_TIMEOUT","matchId",match.getMatchId(),
                                "previousQuestionIndex",previous,
                                "currentQuestionIndex",index));
                messagingTemplate.convertAndSend("/topic/battle/match."+match.getMatchId()+".event",
                        Map.of("type","QUESTION_CHANGED","matchId",match.getMatchId(),
                                "currentQuestionIndex",index));
                messagingTemplate.convertAndSend("/topic/battle/match."+match.getMatchId()+".event",
                        Map.of("type","QUESTION_STARTED","matchId",match.getMatchId(),
                                "currentQuestionIndex",index,
                                "questionStartedAt",match.getStartedAt().plusSeconds((long)index*seconds).toString(),
                                "questionDeadline",match.getStartedAt().plusSeconds((long)(index+1)*seconds).toString()));
            }
        }
    }
}
