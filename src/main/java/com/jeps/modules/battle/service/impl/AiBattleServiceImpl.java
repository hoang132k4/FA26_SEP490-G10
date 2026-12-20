package com.jeps.modules.battle.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.battle.service.AiBattleService;
import com.jeps.modules.battle.service.AiOpponentStrategy;
import com.jeps.modules.battle.service.BattleStatus;
import com.jeps.modules.battle.service.BattleQuestionOptionResolver;
import com.jeps.modules.battle.service.BattleRoundState;
import com.jeps.modules.battle.domain.engine.BattleEngine;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiBattleServiceImpl implements AiBattleService {
    private static final int MAX_HEALTH = BattleEngine.MAX_HEALTH;
    private static final int DAMAGE_PER_CORRECT_ANSWER = BattleEngine.DAMAGE_PER_CORRECT_ANSWER;

    private final BattleMatchRepository matchRepository;
    private final BattleMatchPlayerRepository matchPlayerRepository;
    private final BattleQuestionRepository battleQuestionRepository;
    private final BattleAnswerRepository answerRepository;
    private final BattleAiParticipantRepository aiParticipantRepository;
    private final BattleAiAnswerRepository aiAnswerRepository;
    private final QuestionRepository questionRepository;
    private final QuestionOptionRepository optionRepository;
    private final ObjectMapper objectMapper;
    private final CoinService coinService;
    private final SimpMessagingTemplate messagingTemplate;
    private final PlatformTransactionManager transactionManager;
    private final EntityManager entityManager;
    @Value("${battle.ai-sweep-batch-size:100}")
    private int aiSweepBatchSize=100;
    private long aiSweepCursor;

    @Override
    @Transactional
    public Map<String,Object> createAiMatch(Long userId, String jlptLevel, String difficulty,
                                             Integer questionCount, Integer durationSeconds) {
        if(userId==null) throw new ResponseStatusException(UNAUTHORIZED,"Bạn cần đăng nhập.");
        String level=jlptLevel==null?"N5":jlptLevel.trim().toUpperCase(Locale.ROOT);
        if(!Set.of("N5","N4","N3","N2","N1").contains(level)){
            throw new ResponseStatusException(BAD_REQUEST,"JLPT level không hợp lệ.");
        }
        String diff=difficulty==null?"NORMAL":difficulty.trim().toUpperCase(Locale.ROOT);
        if(!AiOpponentStrategy.PROFILES.containsKey(diff)){
            throw new ResponseStatusException(BAD_REQUEST,"Difficulty không hợp lệ.");
        }
        int count=questionCount==null?10:questionCount;
        int duration=durationSeconds==null?300:durationSeconds;
        if(count<10||count>30) throw new ResponseStatusException(BAD_REQUEST,"Số câu hỏi phải từ 10 đến 30.");
        if(duration<30||duration>900) throw new ResponseStatusException(BAD_REQUEST,"Thời lượng phải từ 30 đến 900 giây.");

        OffsetDateTime now=now();
        BattleMatch match=BattleMatch.builder()
                .roomId(null).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(count).durationSeconds(duration)
                .matchConfig(Map.of("mode","AI","jlptLevel",level,"difficulty",diff,
                        "knockoutOnly",true,"selectedQuestionCount",count))
                .createdAt(now).startedAt(now).build();
        BattleMatch saved=matchRepository.save(match);
        BattleMatchPlayer player=BattleMatchPlayer.builder()
                .matchId(saved.getMatchId()).userId(userId).score(0)
                .correctAnswers(0).wrongAnswers(0).unansweredQuestions(count)
                .playerStatus(BattleStatus.Player.ACTIVE).joinedAt(now).build();

        Random random=new Random(System.nanoTime());
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(saved.getMatchId()).aiName(aiName(diff))
                .difficulty(diff).jlptLevel(level).score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(count).participantStatus(BattleStatus.Player.ACTIVE)
                .aiSeed(random.nextLong()).createdAt(now).updatedAt(now).build();
        List<BattleQuestion> snapshots=createQuestionSnapshots(
                saved,level,count,userId,ai.getAiParticipantId());
        int actualQuestionCount=snapshots.size();
        saved.setQuestionCount(actualQuestionCount);
        Map<String,Object> config=matchConfigMap(saved);
        config.put("selectedQuestionCount",count);
        config.put("knockoutOnly",true);
        saved.setMatchConfig(config);
        player.setUnansweredQuestions(actualQuestionCount);
        ai.setUnansweredQuestions(actualQuestionCount);
        saved.setStartedAt(now());
        battleQuestionRepository.saveAll(snapshots);
        matchRepository.saveAndFlush(saved);
        matchPlayerRepository.save(player);
        aiParticipantRepository.save(ai, saved);
        BattleRoundState.initialize(saved);
        return Map.of(
                "matchId",saved.getMatchId(),
                "jlptLevel",level,
                "difficulty",diff,
                "questionCount",saved.getQuestionCount(),
                "durationSeconds",duration,
                "startedAt",saved.getStartedAt().toString(),
                "aiParticipantId",ai.getAiParticipantId(),
                "aiName",ai.getAiName());
    }

    @Override
    @Transactional(readOnly=true)
    public Map<String,Object> getAiMatchState(Long userId,Long matchId){
        requireHuman(matchId,userId);
        entityManager.clear();
        BattleMatch match=matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        List<BattleAnswer> humanMatchAnswers=answerRepository.findByMatchIdAndUserId(matchId,userId);
        List<BattleAiAnswer> aiMatchAnswers=ai==null?List.of():
                aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,ai.getAiParticipantId());
        OffsetDateTime now=now();
        BattleMatchPlayer human=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).orElseThrow();
        int count=match.getQuestionCount()==null?0:match.getQuestionCount();
        List<BattleQuestion> questions=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        BattleEngine.ScoreSummary humanAnswers=summarizeHumanAnswers(
                match,userId,humanMatchAnswers,questions);
        BattleEngine.ScoreSummary aiAnswers=summarizeAiAnswers(
                match,ai,aiMatchAnswers,questions);
        CombatSummary combat=calculateCombat(
                match,human,ai,now,humanMatchAnswers,aiMatchAnswers,questions);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())){
            Map<String,Object> finishedState=new LinkedHashMap<>();
            finishedState.put("matchId",matchId);
            finishedState.put("matchStatus",match.getMatchStatus());
            finishedState.put("battleMode",match.getBattleMode());
            finishedState.put("questionCount",match.getQuestionCount());
            finishedState.put("knockoutOnly",isKnockoutOnly(match));
            finishedState.put("stateVersion",BattleRoundState.stateVersion(match));
            finishedState.put("playerFinished",true);
            finishedState.put("matchRemainingMs",0L);
            finishedState.put("aiName",ai==null?"AI":ai.getAiName());
            finishedState.put("question",Map.of());
            finishedState.put("lastAnswer",lastHumanAnswer(humanMatchAnswers,human.getUserId(),
                    questions));
            addCombatState(finishedState,combat);
            return finishedState;
        }
        List<BattleQuestion> playerQuestions=questionsForPlayer(match,String.valueOf(userId),questions);
        int index=Math.min(count,currentHumanQuestionIndex(match,userId,questions,humanMatchAnswers));
        List<BattleQuestion> aiQuestions=ai==null?List.of():questionsForPlayer(
                match,"AI:"+ai.getAiParticipantId(),questions);
        int aiIndex=currentAiQuestionIndex(aiQuestions,aiMatchAnswers);
        OffsetDateTime questionStartedAt=questionStartedAtForPlayer(
                match,human.getUserId(),playerQuestions,humanMatchAnswers,index);
        boolean playerFinished=index>=count || index>=playerQuestions.size();
        BattleQuestion current=playerFinished?null:playerQuestions.get(index);
        Map<String,Object> question=Map.of();
        if(current!=null){
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("battleQuestionId",current.getBattleQuestionId());
            item.put("questionOrder",current.getQuestionOrder());
            item.put("prompt",readJson(current.getPromptSnapshot()));
            item.put("options",readJson(current.getOptionsSnapshot()));
            question=item;
        }
        boolean answered=current!=null && humanMatchAnswers.stream()
                .anyMatch(answer->Objects.equals(answer.getBattleQuestionId(),
                        current.getBattleQuestionId()));
        Map<String,Object> state = new LinkedHashMap<>();
        state.put("matchId",matchId);
        state.put("matchStatus",match.getMatchStatus());
        state.put("battleMode",match.getBattleMode());
        state.put("questionCount",count);
        boolean knockoutOnly=isKnockoutOnly(match);
        state.put("knockoutOnly",knockoutOnly);
        state.put("aiName",ai==null?"AI":ai.getAiName());
        state.put("difficulty",ai==null?"NORMAL":ai.getDifficulty());
        state.put("jlptLevel",ai==null?"N5":ai.getJlptLevel());
        state.put("currentQuestionIndex",index);
        state.put("aiCurrentQuestionIndex",aiIndex);
        state.put("stateVersion",BattleRoundState.stateVersion(match));
        state.put("playerFinished",playerFinished);
        state.put("question",question);
        state.put("answeredCurrentQuestion",answered);
        OffsetDateTime matchDeadline=matchDeadline(match);
        long matchRemainingMs=knockoutOnly?Long.MAX_VALUE:
                Math.max(0L,java.time.Duration.between(now,matchDeadline).toMillis());
        state.put("questionDeadline",playerFinished||knockoutOnly?"":matchDeadline.toString());
        state.put("questionStartsInMs",playerFinished?0L:Math.max(0L,
                java.time.Duration.between(now,questionStartedAt).toMillis()));
        state.put("questionRemainingMs",matchRemainingMs);
        state.put("matchRemainingMs",matchRemainingMs);
        state.put("matchDeadline",knockoutOnly?"":matchDeadline.toString());
        state.put("humanScore",humanAnswers.score());
        state.put("aiScore",aiAnswers.score());
        state.put("humanCorrect",humanAnswers.correctAnswers());
        state.put("humanWrong",humanAnswers.wrongAnswers());
        state.put("humanUnanswered",humanAnswers.unansweredQuestions());
        state.put("myAnswer",current==null?Map.of():humanMatchAnswers.stream()
                .filter(answer->Objects.equals(answer.getBattleQuestionId(),
                        current.getBattleQuestionId()))
                .findFirst()
                .map(answer->Map.of("isCorrect",Boolean.TRUE.equals(answer.getIsCorrect()),
                        "pointsAwarded",answer.getPointsAwarded()==null?0:answer.getPointsAwarded()))
                .orElse(Map.of()));
        state.put("lastAnswer",lastHumanAnswer(humanMatchAnswers,human.getUserId(),questions));
        state.put("aiAnsweredCurrentQuestion",current!=null && ai!=null
                && aiMatchAnswers.stream().anyMatch(answer->Objects.equals(
                        answer.getBattleQuestionId(),current.getBattleQuestionId())));
        state.put("humanAnswerCorrect",current==null?null:humanMatchAnswers.stream()
                .filter(answer->Objects.equals(answer.getBattleQuestionId(),
                        current.getBattleQuestionId()))
                .findFirst().map(BattleAnswer::getIsCorrect).orElse(null));
        addCombatState(state,combat);
        return state;
    }

    private List<BattleQuestion> questionsForPlayer(BattleMatch match,String playerKey,
                                                    List<BattleQuestion> questions) {
        Object rawAssignments=matchConfigMap(match).get("playerQuestionIds");
        if(!(rawAssignments instanceof Map<?,?> assignments)
                || !(assignments.get(playerKey) instanceof List<?> ids)) {
            throw new ResponseStatusException(CONFLICT,
                    "Không thể xác định danh sách câu hỏi được giao cho AI match.");
        }
        Map<Long,BattleQuestion> byId=new HashMap<>();
        questions.forEach(question->byId.put(question.getBattleQuestionId(),question));
        List<BattleQuestion> assigned=new ArrayList<>();
        Set<Long> seenIds=new HashSet<>();
        for(Object rawId:ids) {
            Long questionId=questionIdValue(rawId);
            BattleQuestion question=questionId==null?null:byId.get(questionId);
            if(question==null || !seenIds.add(questionId)) {
                throw new ResponseStatusException(CONFLICT,
                        "Danh sách câu hỏi được giao cho AI không hợp lệ.");
            }
            assigned.add(question);
        }
        int expectedCount=match.getQuestionCount()==null?assigned.size():match.getQuestionCount();
        if(assigned.size()!=expectedCount) {
            throw new ResponseStatusException(CONFLICT,
                    "Số câu hỏi được giao cho AI không khớp với cấu hình trận đấu.");
        }
        return assigned;
    }

    private Long questionIdValue(Object rawId) {
        if(rawId instanceof Number number) return number.longValue();
        if(rawId instanceof String value) {
            try {
                return Long.parseLong(value);
            } catch(NumberFormatException exception) {
                return null;
            }
        }
        return null;
    }

    private int currentQuestionIndex(List<BattleQuestion> playerQuestions,List<BattleAnswer> answers) {
        Set<Long> answeredQuestionIds=new HashSet<>();
        for(BattleAnswer answer:answers) {
            if(answer.getBattleQuestionId()!=null) answeredQuestionIds.add(answer.getBattleQuestionId());
        }
        List<Long> stableQuestionIds=playerQuestions.stream()
                .map(BattleQuestion::getBattleQuestionId)
                .filter(Objects::nonNull)
                .toList();
        return BattleEngine.resolveQuestionProgress(
                stableQuestionIds,answeredQuestionIds).index();
    }

    private int currentHumanQuestionIndex(BattleMatch match,Long userId,
                                          List<BattleQuestion> questions,
                                          List<BattleAnswer> humanAnswers) {
        int count=match.getQuestionCount()==null?questions.size():match.getQuestionCount();
        List<BattleQuestion> humanQuestions=questionsForPlayer(
                match,String.valueOf(userId),questions);
        return Math.max(0,Math.min(count,currentQuestionIndex(humanQuestions,humanAnswers)));
    }

    private int currentAiQuestionIndex(List<BattleQuestion> aiQuestions,
                                       List<BattleAiAnswer> aiAnswers) {
        Set<Long> answeredQuestionIds=new HashSet<>();
        for(BattleAiAnswer answer:aiAnswers) {
            if(answer.getBattleQuestionId()!=null) answeredQuestionIds.add(answer.getBattleQuestionId());
        }
        List<Long> stableQuestionIds=aiQuestions.stream()
                .map(BattleQuestion::getBattleQuestionId)
                .filter(Objects::nonNull)
                .toList();
        return BattleEngine.resolveQuestionProgress(
                stableQuestionIds,answeredQuestionIds).index();
    }

    private OffsetDateTime questionStartedAtForPlayer(BattleMatch match,Long userId,
                                                       List<BattleQuestion> playerQuestions,
                                                       List<BattleAnswer> answers,int index) {
        if(index<=0 || index>playerQuestions.size()) {
            return match.getStartedAt();
        }
        Long previousQuestionId=playerQuestions.get(index-1).getBattleQuestionId();
        return answers.stream()
                .filter(answer->Objects.equals(answer.getUserId(),userId)
                        &&Objects.equals(answer.getBattleQuestionId(),previousQuestionId))
                .map(BattleAnswer::getSubmittedAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(match.getStartedAt());
    }

    private OffsetDateTime aiQuestionStartedAt(BattleMatch match,List<BattleQuestion> aiQuestions,
                                                List<BattleAiAnswer> aiAnswers,int index) {
        if(index<=0 || index>aiQuestions.size()) return match.getStartedAt();
        Long previousQuestionId=aiQuestions.get(index-1).getBattleQuestionId();
        return aiAnswers.stream()
                .filter(answer->Objects.equals(answer.getBattleQuestionId(),previousQuestionId))
                .map(BattleAiAnswer::getSubmittedAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(match.getStartedAt());
    }

    private Object lastHumanAnswer(Long matchId,Long userId,List<BattleQuestion> questions) {
        return lastHumanAnswer(answerRepository.findByMatchIdAndUserId(matchId,userId),
                userId,questions);
    }

    private Object lastHumanAnswer(List<BattleAnswer> answers,Long userId,
                                   List<BattleQuestion> questions) {
        Map<Long,BattleQuestion> questionsById=new HashMap<>();
        questions.forEach(question->questionsById.put(question.getBattleQuestionId(),question));
        return answers.stream()
                .filter(answer->Objects.equals(answer.getUserId(),userId))
                .max(Comparator.comparing(BattleAnswer::getSubmittedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .<Object>map(answer->{
                    Map<String,Object> result=new LinkedHashMap<>();
                    result.put("battleQuestionId",answer.getBattleQuestionId());
                    BattleQuestion question=questionsById.get(answer.getBattleQuestionId());
                    if(question!=null) result.put("questionOrder",question.getQuestionOrder());
                    result.put("isCorrect",Boolean.TRUE.equals(answer.getIsCorrect()));
                    result.put("pointsAwarded",answer.getPointsAwarded()==null?0:answer.getPointsAwarded());
                    return result;
                }).orElse(Map.of());
    }

    private Map<String,Object> matchConfigMap(BattleMatch match) {
        Map<String,Object> config=new LinkedHashMap<>();
        Object raw=readJson(match.getMatchConfig());
        if(raw instanceof Map<?,?> values) {
            values.forEach((key,value)->{
                if(key instanceof String name) config.put(name,value);
            });
        }
        return config;
    }

    private boolean isAiMatch(BattleMatch match) {
        return "AI".equalsIgnoreCase(String.valueOf(matchConfigMap(match).get("mode")));
    }

    private boolean isKnockoutOnly(BattleMatch match) {
        return Boolean.TRUE.equals(matchConfigMap(match).get("knockoutOnly"));
    }

    private int selectedQuestionCount(BattleMatch match) {
        Object raw=matchConfigMap(match).get("selectedQuestionCount");
        if(raw instanceof Number number && number.intValue()>0) return number.intValue();
        return match.getQuestionCount()==null?0:match.getQuestionCount();
    }

    @Override
    @Transactional(readOnly=true)
    public Map<String,Object> getAiMatchResult(Long userId,Long matchId){
        requireHuman(matchId,userId);
        BattleMatch match=matchRepository.findById(matchId).orElseThrow();
        boolean abandoned=BattleStatus.Match.ABORTED.equals(match.getMatchStatus());
        if(!abandoned && !BattleStatus.Match.FINISHED.equals(match.getMatchStatus())){
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa được máy chủ hoàn tất.");
        }
        BattleMatchPlayer human=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).orElseThrow();
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        List<BattleAnswer> humanMatchAnswers=answerRepository.findByMatchIdAndUserId(matchId,userId);
        List<BattleAiAnswer> aiMatchAnswers=ai==null?List.of()
                :aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,ai.getAiParticipantId());
        List<BattleQuestion> questions=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        BattleEngine.ScoreSummary humanAnswers=summarizeHumanAnswers(
                match,userId,humanMatchAnswers,questions);
        BattleEngine.ScoreSummary aiAnswers=summarizeAiAnswers(
                match,ai,aiMatchAnswers,questions);
        CombatSummary combat=calculateCombat(
                match,human,ai,now(),humanMatchAnswers,aiMatchAnswers,questions);
        String result=abandoned?"CANCELLED":"DRAW";
        boolean scoreTiebreak=Boolean.TRUE.equals(
                matchConfigMap(match).get("scoreTiebreak"));
        if(!abandoned && ai!=null){
            result=BattleEngine.aiMatchResult(scoreTiebreak,
                    humanAnswers.score(),aiAnswers.score(),
                    combat.humanHealth(),combat.aiHealth());
        }
        Map<String,Object> payload=new LinkedHashMap<>();
        payload.put("matchId",matchId);
        payload.put("matchStatus",match.getMatchStatus());
        payload.put("questionCount",match.getQuestionCount()==null?0:match.getQuestionCount());
        payload.put("jlptLevel",ai==null?"N5":ai.getJlptLevel());
        payload.put("result",result);
        payload.put("scoreTiebreak",scoreTiebreak);
        payload.put("humanScore",humanAnswers.score());
        payload.put("aiScore",aiAnswers.score());
        payload.put("humanCorrect",humanAnswers.correctAnswers());
        payload.put("humanWrong",humanAnswers.wrongAnswers());
        payload.put("humanUnanswered",humanAnswers.unansweredQuestions());
        payload.put("aiName",ai==null?"AI":ai.getAiName());
        payload.put("aiDifficulty",ai==null?"NORMAL":ai.getDifficulty());
        payload.put("maxHealth",combat.maxHealth());
        payload.put("humanHealth",combat.humanHealth());
        payload.put("aiHealth",combat.aiHealth());
        payload.put("combatEvents",combat.combatEvents());
        payload.put("damagePerCorrectAnswer",combat.damagePerCorrectAnswer());
        payload.put("lastAttack",combat.lastAttack());
        payload.put("startedAt",match.getStartedAt()==null?"":match.getStartedAt().toString());
        payload.put("endedAt",match.getEndedAt()==null?"":match.getEndedAt().toString());
        payload.put("durationSeconds",match.getStartedAt()==null?0L:
                java.time.Duration.between(match.getStartedAt(),
                        match.getEndedAt()==null?now():match.getEndedAt()).getSeconds());
        return payload;
    }

    @Override
    @Transactional
    public Map<String,Object> leaveAiMatch(Long userId,Long matchId) {
        requireHuman(matchId,userId);
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId)
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        entityManager.refresh(match);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) {
            return Map.of("matchId",matchId,"matchStatus",match.getMatchStatus());
        }
        OffsetDateTime endedAt=now();
        BattleMatchPlayer human=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId)
                .orElseThrow(()->new ResponseStatusException(FORBIDDEN,"Bạn không thuộc trận đấu."));
        human.setPlayerStatus(BattleStatus.Player.FORFEIT);
        human.setFinishedAt(endedAt);
        matchPlayerRepository.save(human);
        aiParticipantRepository.findByMatchId(matchId).ifPresent(ai->{
            ai.setParticipantStatus(BattleStatus.Player.FORFEIT);
            ai.setUpdatedAt(endedAt);
            aiParticipantRepository.save(ai,match);
        });
        match.setMatchStatus(BattleStatus.Match.ABORTED);
        match.setEndedAt(endedAt);
        return Map.of("matchId",matchId,"matchStatus",match.getMatchStatus());
    }

    @Scheduled(fixedDelayString="${battle.ai-sweep-ms:1000}")
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public synchronized void processAiAnswers(){
        TransactionTemplate transactionTemplate=new TransactionTemplate(transactionManager);
        List<Long> matchIds=matchRepository.findAiMatchBatch(
                BattleStatus.Match.IN_PROGRESS,aiSweepCursor,
                PageRequest.of(0,aiSweepBatchSize));
        if(matchIds.isEmpty()) {
            aiSweepCursor=0L;
            return;
        }
        for(Long matchId:matchIds){
            aiSweepCursor=matchId;
            BattleMatch candidate=matchRepository.findById(matchId).orElse(null);
            if(candidate==null) continue;
            OffsetDateTime checkTime=now();
            if(!shouldProcessAiMatch(candidate,checkTime)) continue;
            transactionTemplate.executeWithoutResult(status->processAiAnswerForMatch(matchId));
            if(shouldFinalizeAiMatch(matchId)) {
                transactionTemplate.executeWithoutResult(status->finalizeIfRequired(matchId));
            }
        }
        if(matchIds.size()<aiSweepBatchSize) aiSweepCursor=0L;
    }

    private void processAiAnswerForMatch(Long matchId){
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null) return;
        entityManager.refresh(match);
        if(!shouldProcessAiMatch(match,now())) return;
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        if(ai==null) return;
        BattleMatchPlayer human=matchPlayerRepository.findByMatchId(matchId).stream()
                .findFirst().orElse(null);
        if(human==null) return;
        List<BattleQuestion> questions=
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        processAiForMatch(match,ai,questions);
    }

    private boolean shouldFinalizeAiMatch(Long matchId){
        BattleMatch match=matchRepository.findById(matchId).orElse(null);
        if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return false;
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        BattleMatchPlayer human=matchPlayerRepository.findByMatchId(matchId).stream()
                .findFirst().orElse(null);
        if(ai==null || human==null) return false;
        List<BattleQuestion> questions=
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        int humanIndex=currentHumanQuestionIndex(match,human.getUserId(),questions,
                answerRepository.findByMatchIdAndUserId(matchId,human.getUserId()));
        List<BattleQuestion> aiQuestions=questionsForPlayer(
                match,"AI:"+ai.getAiParticipantId(),questions);
        int aiIndex=currentAiQuestionIndex(aiQuestions,
                aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,ai.getAiParticipantId()));
        int questionCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        if(calculateCombat(match,human,ai,now()).knockout()) return true;
        if(isKnockoutOnly(match)) {
            return humanIndex>=questionCount && aiIndex>=questionCount
                    && !hasMoreQuestions(ai,aiQuestions);
        }
        if(humanIndex>=questionCount && aiIndex>=questionCount) return true;
        return match.getStartedAt()!=null && !now().isBefore(matchDeadline(match));
    }

    private boolean shouldProcessAiMatch(BattleMatch match,OffsetDateTime currentTime){
        if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())
                || !isAiMatch(match) || match.getStartedAt()==null) return false;
        if(!isKnockoutOnly(match) && !currentTime.isBefore(matchDeadline(match))) return true;
        int count=match.getQuestionCount()==null?0:match.getQuestionCount();
        if(count<=0) return false;
        List<BattleAiParticipant> participants=aiParticipantRepository.findAllByMatchId(match.getMatchId());
        List<BattleQuestion> questions=
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(match.getMatchId());
        if(participants==null || participants.isEmpty() || questions==null || questions.isEmpty()) return false;
        if(matchPlayerRepository.findByMatchId(match.getMatchId()).isEmpty()) return false;
        BattleAiParticipant ai=participants.get(0);
        List<BattleQuestion> aiQuestions=questionsForPlayer(
                match,"AI:"+ai.getAiParticipantId(),questions);
        List<BattleAiAnswer> aiAnswers=
                aiAnswerRepository.findByMatchIdAndAiParticipantId(
                        match.getMatchId(),ai.getAiParticipantId());
        int aiIndex=currentAiQuestionIndex(aiQuestions,aiAnswers);
        if(aiIndex>=count || aiIndex>=aiQuestions.size()) return false;
        BattleQuestion question=aiQuestions.get(aiIndex);
        if(aiAnswers.stream().anyMatch(answer->
                Objects.equals(answer.getBattleQuestionId(),question.getBattleQuestionId())
                        && Objects.equals(answer.getAiParticipantId(),ai.getAiParticipantId()))) {
            return false;
        }
        long elapsedMs=Math.max(0L,java.time.Duration.between(
                aiQuestionStartedAt(match,aiQuestions,aiAnswers,aiIndex),currentTime).toMillis());
        long maxResponseMs=Math.max(1L,(long)match.getDurationSeconds()*1000L-100L);
        return elapsedMs>=plannedAiResponseMs(ai,question,maxResponseMs);
    }

    private int plannedAiResponseMs(BattleAiParticipant ai,BattleQuestion question,long maxResponseMs){
        Random random=new Random(ai.getAiSeed()+question.getBattleQuestionId());
        AiOpponentStrategy.AiProfile profile=AiOpponentStrategy.resolve(ai.getDifficulty());
        int latestResponseMs=(int)Math.max(1L,Math.min(Integer.MAX_VALUE,maxResponseMs));
        int minimumResponseMs=Math.min(profile.minResponseMs(),latestResponseMs);
        int maximumResponseMs=Math.max(minimumResponseMs,Math.min(profile.maxResponseMs(),latestResponseMs));
        return minimumResponseMs+random.nextInt(Math.max(1,maximumResponseMs-minimumResponseMs+1));
    }

    private void processAiForMatch(BattleMatch match,BattleAiParticipant ai,
                                   List<BattleQuestion> questions){
        OffsetDateTime now=now();
        if(match.getStartedAt()==null
                ||(!isKnockoutOnly(match)&&!now.isBefore(matchDeadline(match)))) return;
        int count=match.getQuestionCount()==null?0:match.getQuestionCount();
        if(count<=0) return;
        List<BattleQuestion> aiQuestions=questionsForPlayer(
                match,"AI:"+ai.getAiParticipantId(),questions);
        List<BattleAiAnswer> aiAnswers=aiAnswerRepository.findByMatchIdAndAiParticipantId(
                match.getMatchId(),ai.getAiParticipantId());
        int index=currentAiQuestionIndex(aiQuestions,aiAnswers);
        if(index>=count || index>=aiQuestions.size()) return;
        BattleQuestion question=aiQuestions.get(index);
        if(aiAnswerRepository.findByMatchIdAndBattleQuestionIdAndAiParticipantId(
                match.getMatchId(),question.getBattleQuestionId(),ai.getAiParticipantId()).isPresent()) return;

        Random random=new Random(ai.getAiSeed()+question.getBattleQuestionId());
        long maxResponseMs=Math.max(1L,(long)match.getDurationSeconds()*1000L-100L);
        int responseMs=plannedAiResponseMs(ai,question,maxResponseMs);
        long elapsedForQuestionMs=Math.max(0L,java.time.Duration.between(
                aiQuestionStartedAt(match,aiQuestions,aiAnswers,index),now).toMillis());
        if(elapsedForQuestionMs<responseMs) return;

        Object optionSnapshot=readJson(question.getOptionsSnapshot());
        if(!(optionSnapshot instanceof List<?> options)) return;
        List<String> optionLabels=new ArrayList<>();
        for(Object option:options){
            if(option instanceof Map<?,?> optionMap){
                Object label=optionMap.get("label");
                if(label!=null && !String.valueOf(label).isBlank()){
                    optionLabels.add(String.valueOf(label));
                }
            }
        }
        Object answerSnapshot=readJson(question.getCorrectAnswerSnapshot());
        String correctLabel=answerSnapshot instanceof Map<?,?> answer
                ?String.valueOf(answer.get("label")):null;
        if(correctLabel==null || !optionLabels.contains(correctLabel)) return;
        String answerLabel=AiOpponentStrategy.chooseAnswerLabel(
                correctLabel,optionLabels,ai.getDifficulty(),random);
        BattleEngine.AnswerOutcome answerOutcome=BattleEngine.resolveAnswer(
                answerLabel,correctLabel,question.getPoints());
        boolean correct=answerOutcome.correct();
        int points=answerOutcome.pointsAwarded();
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .aiParticipantId(ai.getAiParticipantId()).matchId(match.getMatchId())
                .battleQuestionId(question.getBattleQuestionId()).answerLabel(answerLabel)
                .isCorrect(correct).pointsAwarded(points).responseTimeMs(responseMs)
                .submittedAt(now()).build(),match);
        List<BattleAiAnswer> aiAnswerHistory=aiAnswerRepository.findByMatchIdAndAiParticipantId(
                match.getMatchId(),ai.getAiParticipantId());
        BattleEngine.ScoreSummary progress=summarizeAiAnswers(
                match,ai,aiAnswerHistory,questions);
        warnScoreMismatch("AI",match.getMatchId(),ai.getAiParticipantId(),
                ai.getScore(),progress.score());
        ai.setScore(progress.score());
        ai.setCorrectAnswers(progress.correctAnswers());
        ai.setWrongAnswers(progress.wrongAnswers());
        ai.setUnansweredQuestions(progress.unansweredQuestions());
        ai.setUpdatedAt(now());
        aiParticipantRepository.saveAnswerProgress(ai,match);
        BattleMatchPlayer human=matchPlayerRepository.findByMatchId(match.getMatchId()).stream()
                .findFirst().orElse(null);
        if(human!=null) appendQuestionBatchIfRequired(match,human,ai,questions);
        entityManager.clear();
        BattleMatch latestMatch=matchRepository.findForUpdateByMatchId(match.getMatchId())
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        long stateVersion=BattleRoundState.incrementVersion(latestMatch);
        matchRepository.saveAndFlush(latestMatch);
        publishMatchEvent(latestMatch.getMatchId(),Map.of(
                "type","AI_ANSWER_RESULT",
                "eventId",latestMatch.getMatchId()+":ai:"+ai.getAiParticipantId()+":"+question.getBattleQuestionId()+":"+now(),
                "matchId",latestMatch.getMatchId(),
                "aiParticipantId",ai.getAiParticipantId(),
                "battleQuestionId",question.getBattleQuestionId(),
                "questionOrder",question.getQuestionOrder()==null?0:question.getQuestionOrder(),
                "isCorrect",correct,
                "points",points,
                "currentQuestionIndex",Math.min(latestMatch.getQuestionCount(),index+1),
                "stateVersion",stateVersion));
    }

    @Transactional
    public void finalizeAiMatch(Long matchId){
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null) return;
        entityManager.refresh(match);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        if(ai==null) return;
        List<BattleMatchPlayer> humans=matchPlayerRepository.findByMatchId(matchId);
        finishAiMatch(match,ai,humans,now());
    }

    @Override
    @Transactional
    public void finalizeIfRequired(Long matchId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null) return;
        entityManager.refresh(match);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        BattleMatchPlayer human=matchPlayerRepository.findByMatchId(matchId).stream()
                .findFirst().orElse(null);
        if(ai==null||human==null) return;
        List<BattleQuestion> questions=
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        int humanIndex=currentHumanQuestionIndex(match,human.getUserId(),questions,
                answerRepository.findByMatchIdAndUserId(matchId,human.getUserId()));
        List<BattleQuestion> aiQuestions=questionsForPlayer(
                match,"AI:"+ai.getAiParticipantId(),questions);
        int aiIndex=currentAiQuestionIndex(aiQuestions,
                aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,ai.getAiParticipantId()));
        int questionCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        boolean knockedOut=calculateCombat(match,human,ai,now()).knockout();
        if(knockedOut) {
            finishAiMatch(match,ai,matchPlayerRepository.findByMatchId(matchId),now());
            return;
        }
        if(isKnockoutOnly(match)) {
            boolean appended=appendQuestionBatchIfRequired(match,human,ai,questions);
            if(appended) return;
            boolean complete=humanIndex>=questionCount&&aiIndex>=questionCount;
            if(complete&&!hasMoreQuestions(ai,aiQuestions)) {
                finishAiMatch(match,ai,matchPlayerRepository.findByMatchId(matchId),now(),true);
            }
            return;
        }
        boolean complete=humanIndex>=questionCount&&aiIndex>=questionCount;
        boolean expired=match.getStartedAt()!=null&&!now().isBefore(matchDeadline(match));
        if(complete||expired) {
            finishAiMatch(match,ai,matchPlayerRepository.findByMatchId(matchId),now());
        }
    }

    private void finishAiMatch(BattleMatch match,BattleAiParticipant ai,
                               List<BattleMatchPlayer> humans,OffsetDateTime ended) {
        finishAiMatch(match,ai,humans,ended,false);
    }

    private void finishAiMatch(BattleMatch match,BattleAiParticipant ai,
                               List<BattleMatchPlayer> humans,OffsetDateTime ended,
                               boolean scoreTiebreak) {
        Long matchId=match.getMatchId();
        if(scoreTiebreak) {
            Map<String,Object> config=matchConfigMap(match);
            config.put("scoreTiebreak",true);
            match.setMatchConfig(config);
        }
        match.setMatchStatus(BattleStatus.Match.FINISHED);
        match.setEndedAt(ended);
        if(!humans.isEmpty()){
            BattleMatchPlayer human=humans.get(0);
            List<BattleQuestion> questions=
                    battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
            List<BattleAnswer> humanMatchAnswers=
                    answerRepository.findByMatchIdAndUserId(matchId,human.getUserId());
            BattleEngine.ScoreSummary humanAnswers=summarizeHumanAnswers(
                    match,human.getUserId(),humanMatchAnswers,questions);
            warnScoreMismatch("human",matchId,human.getUserId(),
                    human.getScore(),humanAnswers.score());
            human.setScore(humanAnswers.score());
            human.setCorrectAnswers(humanAnswers.correctAnswers());
            human.setWrongAnswers(humanAnswers.wrongAnswers());
            human.setUnansweredQuestions(humanAnswers.unansweredQuestions());
            human.setPlayerStatus(BattleStatus.Player.FINISHED);
            human.setFinishedAt(ended);
            matchPlayerRepository.save(human);
            if(ai!=null){
                BattleEngine.ScoreSummary aiAnswers=summarizeAiAnswers(
                        match,ai,aiAnswerRepository.findByMatchIdAndAiParticipantId(
                                matchId,ai.getAiParticipantId()),questions);
                warnScoreMismatch("AI",matchId,ai.getAiParticipantId(),
                        ai.getScore(),aiAnswers.score());
                ai.setScore(aiAnswers.score());
                ai.setCorrectAnswers(aiAnswers.correctAnswers());
                ai.setWrongAnswers(aiAnswers.wrongAnswers());
                ai.setUnansweredQuestions(aiAnswers.unansweredQuestions());
                ai.setParticipantStatus(BattleStatus.Player.FINISHED);
                ai.setUpdatedAt(ended);
                CombatSummary combat=calculateCombat(match,human,ai,ended);
                boolean humanWon="WIN".equals(BattleEngine.aiMatchResult(scoreTiebreak,
                        humanAnswers.score(),aiAnswers.score(),
                        combat.humanHealth(),combat.aiHealth()));
                if(humanWon) {
                    match.setWinnerUserId(human.getUserId());
                    coinService.processVerifiedRewardByActivity(
                            human.getUserId(), "BATTLE", "BATTLE_WIN",
                            matchId + ":" + human.getUserId(),
                            java.math.BigDecimal.valueOf(human.getScore()));
                }
                aiParticipantRepository.save(ai,match);
            }
        }
        long stateVersion=BattleRoundState.incrementVersion(match);
        publishMatchEvent(matchId,Map.of(
                "type","MATCH_FINISHED",
                "eventId",matchId+":finished:"+stateVersion,
                "matchId",matchId,
                "matchStatus","FINISHED",
                "stateVersion",stateVersion));
    }

    private BattleEngine.ScoreSummary summarizeHumanAnswers(
            BattleMatch match,Long userId,List<BattleAnswer> answers,
            List<BattleQuestion> questions) {
        List<BattleQuestion> assigned=questionsForPlayer(match,String.valueOf(userId),questions);
        Set<Long> assignedIds=assigned.stream().map(BattleQuestion::getBattleQuestionId)
                .collect(java.util.stream.Collectors.toSet());
        List<BattleEngine.AnswerRecord> records=new ArrayList<>();
        for(BattleAnswer answer:answers) {
            if(!Objects.equals(answer.getUserId(),userId)) continue;
            if(!assignedIds.contains(answer.getBattleQuestionId())) {
                throw new IllegalStateException(
                        "Human answer history contains a question outside its assignment.");
            }
            records.add(new BattleEngine.AnswerRecord(answer.getBattleQuestionId(),
                    answer.getIsCorrect(),answer.getPointsAwarded()));
        }
        return BattleEngine.summarizeAnswers(records,assigned.size());
    }

    private BattleEngine.ScoreSummary summarizeAiAnswers(
            BattleMatch match,BattleAiParticipant ai,List<BattleAiAnswer> answers,
            List<BattleQuestion> questions) {
        if(ai==null) return BattleEngine.summarizeAnswers(List.of(),0);
        List<BattleQuestion> assigned=questionsForPlayer(
                match,"AI:"+ai.getAiParticipantId(),questions);
        Set<Long> assignedIds=assigned.stream().map(BattleQuestion::getBattleQuestionId)
                .collect(java.util.stream.Collectors.toSet());
        List<BattleEngine.AnswerRecord> records=new ArrayList<>();
        for(BattleAiAnswer answer:answers) {
            if(!Objects.equals(answer.getAiParticipantId(),ai.getAiParticipantId())) continue;
            if(!assignedIds.contains(answer.getBattleQuestionId())) {
                throw new IllegalStateException(
                        "AI answer history contains a question outside its assignment.");
            }
            records.add(new BattleEngine.AnswerRecord(answer.getBattleQuestionId(),
                    answer.getIsCorrect(),answer.getPointsAwarded()));
        }
        return BattleEngine.summarizeAnswers(records,assigned.size());
    }

    private void warnScoreMismatch(String participantType,Long matchId,Long participantId,
                                   Integer storedScore,int derivedScore) {
        int stored=storedScore==null?0:storedScore;
        if(stored!=derivedScore) {
            log.warn("Reconciled Battle score from answer history: matchId={}, participantType={}, participantId={}, storedScore={}, derivedScore={}",
                    matchId,participantType,participantId,stored,derivedScore);
        }
    }

    private CombatSummary calculateCombat(BattleMatch match, BattleMatchPlayer human,
                                          BattleAiParticipant ai, OffsetDateTime now) {
        return calculateCombat(match,human,ai,now,
                answerRepository.findByMatchIdAndUserId(match.getMatchId(),human.getUserId()),
                ai==null?List.of():aiAnswerRepository.findByMatchIdAndAiParticipantId(
                        match.getMatchId(),ai.getAiParticipantId()));
    }

    private CombatSummary calculateCombat(BattleMatch match, BattleMatchPlayer human,
                                          BattleAiParticipant ai, OffsetDateTime now,
                                          List<BattleAnswer> humanAnswerList,
                                          List<BattleAiAnswer> aiAnswerList) {
        return calculateCombat(match,human,ai,now,humanAnswerList,aiAnswerList,
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(match.getMatchId()));
    }

    private CombatSummary calculateCombat(BattleMatch match, BattleMatchPlayer human,
                                          BattleAiParticipant ai, OffsetDateTime now,
                                          List<BattleAnswer> humanAnswerList,
                                          List<BattleAiAnswer> aiAnswerList,
                                          List<BattleQuestion> questions) {
        if(ai==null || match.getStartedAt()==null || match.getQuestionCount()==null
                || match.getQuestionCount()<=0) {
            return new CombatSummary(MAX_HEALTH,MAX_HEALTH,MAX_HEALTH,
                    DAMAGE_PER_CORRECT_ANSWER,false,Map.of(),List.of());
        }
        int damagePerCorrectAnswer=
                BattleEngine.aiDamagePerCorrectAnswer(selectedQuestionCount(match));

        Map<Long,BattleQuestion> questionsById=new HashMap<>();
        for(BattleQuestion question:questions) {
            if(question.getBattleQuestionId()==null || question.getQuestionOrder()==null
                    || questionsById.put(question.getBattleQuestionId(),question)!=null) {
                throw new IllegalStateException("AI Battle question snapshots are invalid.");
            }
        }
        List<BattleEngine.AiAttack> attacks=new ArrayList<>();
        for(BattleAnswer answer:humanAnswerList) {
            if(!Objects.equals(answer.getUserId(),human.getUserId())
                    || !Boolean.TRUE.equals(answer.getIsCorrect())) continue;
            BattleQuestion question=questionsById.get(answer.getBattleQuestionId());
            if(question==null) {
                throw new IllegalStateException("Human combat answer has no question snapshot.");
            }
            attacks.add(new BattleEngine.AiAttack(
                    answer.getId(),answer.getBattleQuestionId(),
                    question.getQuestionOrder(),BattleEngine.Combatant.PLAYER,
                    answer.getSubmittedAt()));
        }
        if(ai!=null) {
            for(BattleAiAnswer answer:aiAnswerList) {
                if(!Objects.equals(answer.getAiParticipantId(),ai.getAiParticipantId())
                        || !Boolean.TRUE.equals(answer.getIsCorrect())) continue;
                BattleQuestion question=questionsById.get(answer.getBattleQuestionId());
                if(question==null) {
                    throw new IllegalStateException("AI combat answer has no question snapshot.");
                }
                attacks.add(new BattleEngine.AiAttack(
                        answer.getId(),answer.getBattleQuestionId(),
                        question.getQuestionOrder(),BattleEngine.Combatant.AI,
                        answer.getSubmittedAt()));
            }
        }
        BattleEngine.AiCombatOutcome outcome=BattleEngine.calculateAiCombat(
                attacks,MAX_HEALTH,damagePerCorrectAnswer);
        List<Map<String,Object>> combatEvents=new ArrayList<>();
        Map<String,Object> lastAttack=Map.of();
        for(BattleEngine.AiAttackOutcome attack:outcome.attacks()) {
            BattleQuestion question=questionsById.get(attack.questionId());
            String attacker=attack.attacker().name();
            combatEvents.add(combatEvent(match.getMatchId(),question,attack.answerId(),
                    attacker,attack.attacker()==BattleEngine.Combatant.PLAYER?"AI":"PLAYER",
                    attack.defenderHealthBefore(),attack.defenderHealthAfter(),
                    attack.eventTime(),attack.simultaneousAttackCount(),
                    damagePerCorrectAnswer));
        }
        if(!outcome.attacks().isEmpty()) {
            BattleEngine.AiAttackOutcome latest=outcome.attacks()
                    .get(outcome.attacks().size()-1);
            List<BattleEngine.AiAttackOutcome> latestBatch=outcome.attacks().stream()
                    .filter(attack->Objects.equals(attack.questionId(),latest.questionId())).toList();
            boolean playerAttacked=latestBatch.stream().anyMatch(
                    attack->attack.attacker()==BattleEngine.Combatant.PLAYER);
            boolean aiAttacked=latestBatch.stream().anyMatch(
                    attack->attack.attacker()==BattleEngine.Combatant.AI);
            String attacker=playerAttacked&&aiAttacked?"BOTH":playerAttacked?"PLAYER":"AI";
            BattleQuestion question=questionsById.get(latest.questionId());
            lastAttack=Map.of(
                    "eventId",match.getMatchId()+":combat:"+latest.eventTime()+":"
                            +latestBatch.stream().map(attack->String.valueOf(attack.answerId()))
                            .collect(java.util.stream.Collectors.joining(",")),
                    "eventTimestamp",latest.eventTime().toString(),
                    "battleQuestionId",latest.questionId(),
                    "questionOrder",latest.questionOrder(),
                    "attacker",attacker,
                    "message",attackMessage(attacker,damagePerCorrectAnswer),
                    "humanHealth",outcome.humanHealth(),
                    "aiHealth",outcome.aiHealth());
        }
        return new CombatSummary(MAX_HEALTH,outcome.humanHealth(),outcome.aiHealth(),
                damagePerCorrectAnswer,
                outcome.knockout(),lastAttack,combatEvents);
    }

    private void addCombatState(Map<String,Object> state,CombatSummary combat){
        state.put("maxHealth",combat.maxHealth());
        state.put("humanHealth",combat.humanHealth());
        state.put("aiHealth",combat.aiHealth());
        state.put("combatEvents",combat.combatEvents());
        state.put("damagePerCorrectAnswer",combat.damagePerCorrectAnswer());
        state.put("lastAttack",combat.lastAttack());
    }

    private Map<String,Object> combatEvent(Long matchId,BattleQuestion question,Long answerId,
                                           String attacker,
                                           String defender,int defenderHealthBefore,
                                           int defenderHealthAfter,OffsetDateTime eventTime,
                                           int simultaneousAttackCount,
                                           int damagePerCorrectAnswer) {
        Map<String,Object> event=new LinkedHashMap<>();
        event.put("eventId",matchId+":answer:"+attacker+":"+question.getBattleQuestionId()+":"
                +(answerId==null?"legacy":answerId));
        event.put("answerId",answerId);
        event.put("matchId",matchId);
        event.put("round",question.getQuestionOrder());
        event.put("battleQuestionId",question.getBattleQuestionId());
        event.put("questionOrder",question.getQuestionOrder());
        event.put("attacker",attacker);
        event.put("defender",defender);
        event.put("damage",damagePerCorrectAnswer);
        event.put("healthBefore",defenderHealthBefore);
        event.put("healthAfter",defenderHealthAfter);
        event.put("simultaneousAttackCount",simultaneousAttackCount);
        event.put("eventTimestamp",eventTime.toString());
        event.put("message",attackMessage(attacker,damagePerCorrectAnswer));
        return event;
    }

    private String attackMessage(String attacker,int damagePerCorrectAnswer){
        return switch(attacker){
            case "PLAYER"->"Bạn trả lời đúng và ra đòn! Đối thủ mất "+damagePerCorrectAnswer+" HP.";
            case "AI"->"Đối thủ trả lời đúng và ra đòn! Bạn mất "+damagePerCorrectAnswer+" HP.";
            case "BOTH"->"Cả hai cùng trả lời đúng và ra đòn! Mỗi bên mất "+damagePerCorrectAnswer+" HP.";
            default->"Chưa có đòn đánh.";
        };
    }

    private List<BattleQuestion> createQuestionSnapshots(BattleMatch match,String level,int count,
                                                          Long userId,Long aiParticipantId){
        List<Question> candidates=eligibleQuestions(level);
        Map<Long,BattleQuestionOptionResolver.Snapshot> optionsByQuestion=
                resolveQuestionOptions(candidates);
        List<Question> selectedQuestions=candidates.stream()
                .filter(question -> optionsByQuestion.containsKey(question.getId()))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        Collections.shuffle(selectedQuestions,new SecureRandom());
        selectedQuestions=selectedQuestions.stream().limit(count).toList();
        int order=1;
        List<Long> questionIds=new ArrayList<>();
        List<BattleQuestion> snapshots=new ArrayList<>();
        for(Question q:selectedQuestions){
            BattleQuestionOptionResolver.Snapshot options=optionsByQuestion.get(q.getId());
            long questionId=order;
            questionIds.add(questionId);
            snapshots.add(BattleQuestion.builder()
                    .matchId(match.getMatchId()).battleQuestionId(questionId)
                    .questionId(q.getId()).legacyQuestionId(q.getId()).questionOrder(order++)
                    .questionType(q.getQuestionType()).promptSnapshot(Map.of("content",q.getContent()))
                    .optionsSnapshot(options.options())
                    .correctAnswerSnapshot(Map.of("label",options.correctLabel()))
                    .explanationSnapshot(objectMapper.valueToTree(q.getExplanation()))
                    .points(1).createdAt(now()).build());
        }
        match.setQuestionCount(order-1);
        if(order==1){
            throw new ResponseStatusException(CONFLICT,
                    "Không có câu hỏi hợp lệ cho cấp JLPT này. Vui lòng liên hệ quản lý nội dung.");
        }
        Map<String,Object> assignments=new LinkedHashMap<>();
        assignments.put(String.valueOf(userId),questionIds);
        assignments.put("AI:"+aiParticipantId,questionIds);
        Map<String,Object> config=matchConfigMap(match);
        config.put("playerQuestionIds",assignments);
        match.setMatchConfig(config);
        return snapshots;
    }

    private boolean appendQuestionBatchIfRequired(BattleMatch match,BattleMatchPlayer human,
                                                   BattleAiParticipant ai,
                                                   List<BattleQuestion> questions) {
        if(!isKnockoutOnly(match)) return false;
        Long matchId=match.getMatchId();
        List<BattleAnswer> humanAnswers=
                answerRepository.findByMatchIdAndUserId(matchId,human.getUserId());
        List<BattleAiAnswer> aiAnswers=
                aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,ai.getAiParticipantId());
        if(calculateCombat(match,human,ai,now(),humanAnswers,aiAnswers,questions).knockout()) {
            return false;
        }

        int currentCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        List<BattleQuestion> humanQuestions=questionsForPlayer(
                match,String.valueOf(human.getUserId()),questions);
        List<BattleQuestion> aiQuestions=questionsForPlayer(
                match,"AI:"+ai.getAiParticipantId(),questions);
        int humanIndex=currentHumanQuestionIndex(match,human.getUserId(),questions,humanAnswers);
        int aiIndex=currentAiQuestionIndex(aiQuestions,aiAnswers);
        if(humanIndex<currentCount && aiIndex<currentCount) return false;

        int batchSize=selectedQuestionCount(match);
        if(batchSize<=0) {
            throw new IllegalStateException("AI Battle question batch size is invalid.");
        }
        Set<Long> usedQuestionIds=humanQuestions.stream()
                .map(BattleQuestion::getQuestionId)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());

        List<Question> candidates=eligibleQuestions(ai.getJlptLevel());
        Map<Long,BattleQuestionOptionResolver.Snapshot> optionsByQuestion=
                resolveQuestionOptions(candidates);
        List<Question> randomizedCandidates=candidates.stream()
                .filter(question->optionsByQuestion.containsKey(question.getId())
                        && !usedQuestionIds.contains(question.getId()))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        Collections.shuffle(randomizedCandidates,new SecureRandom());
        List<Question> selectedQuestions=randomizedCandidates.stream()
                .limit(batchSize)
                .toList();
        if(selectedQuestions.isEmpty()) return false;

        List<BattleQuestion> addedQuestions=new ArrayList<>();
        List<Long> addedIds=new ArrayList<>();
        int nextOrder=currentCount+1;
        for(int index=0;index<selectedQuestions.size();index++) {
            long questionId=(long)nextOrder+index;
            Question source=selectedQuestions.get(index);
            BattleQuestionOptionResolver.Snapshot options=optionsByQuestion.get(source.getId());
            BattleQuestion snapshot=BattleQuestion.builder()
                    .matchId(matchId).battleQuestionId(questionId)
                    .questionId(source.getId()).legacyQuestionId(source.getId())
                    .questionOrder(nextOrder+index).questionType(source.getQuestionType())
                    .promptSnapshot(Map.of("content",source.getContent()))
                    .optionsSnapshot(options.options())
                    .correctAnswerSnapshot(Map.of("label",options.correctLabel()))
                    .explanationSnapshot(objectMapper.valueToTree(source.getExplanation()))
                    .points(1).createdAt(now()).build();
            addedQuestions.add(snapshot);
            addedIds.add(questionId);
        }

        Map<String,Object> config=matchConfigMap(match);
        Object rawAssignments=config.get("playerQuestionIds");
        if(!(rawAssignments instanceof Map<?,?> rawMap)) {
            throw new IllegalStateException("AI Battle question assignments are invalid.");
        }
        Map<String,Object> assignments=new LinkedHashMap<>();
        rawMap.forEach((key,value)->{
            if(key instanceof String playerKey) assignments.put(playerKey,value);
        });
        appendQuestionIds(assignments,String.valueOf(human.getUserId()),addedIds);
        appendQuestionIds(assignments,"AI:"+ai.getAiParticipantId(),addedIds);
        config.put("playerQuestionIds",assignments);
        match.setMatchConfig(config);
        match.setQuestionCount(currentCount+addedQuestions.size());
        List<BattleQuestion> allQuestions=new ArrayList<>(questions);
        allQuestions.addAll(battleQuestionRepository.saveAll(addedQuestions));

        BattleEngine.ScoreSummary humanProgress=summarizeHumanAnswers(
                match,human.getUserId(),humanAnswers,allQuestions);
        human.setScore(humanProgress.score());
        human.setCorrectAnswers(humanProgress.correctAnswers());
        human.setWrongAnswers(humanProgress.wrongAnswers());
        human.setUnansweredQuestions(humanProgress.unansweredQuestions());
        matchPlayerRepository.save(human);

        BattleEngine.ScoreSummary aiProgress=summarizeAiAnswers(match,ai,aiAnswers,allQuestions);
        ai.setScore(aiProgress.score());
        ai.setCorrectAnswers(aiProgress.correctAnswers());
        ai.setWrongAnswers(aiProgress.wrongAnswers());
        ai.setUnansweredQuestions(aiProgress.unansweredQuestions());
        ai.setUpdatedAt(now());
        aiParticipantRepository.saveAnswerProgress(ai,match);
        BattleRoundState.incrementVersion(match);
        matchRepository.saveAndFlush(match);
        return true;
    }

    private void appendQuestionIds(Map<String,Object> assignments,String playerKey,
                                   List<Long> questionIds) {
        Object rawIds=assignments.get(playerKey);
        if(!(rawIds instanceof List<?> currentIds)) {
            throw new IllegalStateException("AI Battle question assignment is missing.");
        }
        List<Object> updatedIds=new ArrayList<>(currentIds);
        updatedIds.addAll(questionIds);
        assignments.put(playerKey,updatedIds);
    }

    private List<Question> eligibleQuestions(String level) {
        return questionRepository
                .findByStatusAndJlptLevelIgnoreCaseOrderByIdAsc("ACTIVE",level).stream()
                .filter(question->question.getParentId()==null
                        && !"PASSAGE".equalsIgnoreCase(question.getQuestionType()))
                .filter(question->question.getContent()!=null&&!question.getContent().isBlank())
                .toList();
    }

    private boolean hasMoreQuestions(BattleAiParticipant ai,
                                     List<BattleQuestion> assignedQuestions) {
        Set<Long> usedQuestionIds=assignedQuestions.stream()
                .map(BattleQuestion::getQuestionId)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        List<Question> candidates=eligibleQuestions(ai.getJlptLevel());
        Map<Long,BattleQuestionOptionResolver.Snapshot> optionsByQuestion=
                resolveQuestionOptions(candidates);
        return candidates.stream().anyMatch(question->
                !usedQuestionIds.contains(question.getId())
                        && optionsByQuestion.containsKey(question.getId()));
    }

    private Map<Long,BattleQuestionOptionResolver.Snapshot> resolveQuestionOptions(
            List<Question> candidates) {
        Map<Long,List<QuestionOption>> optionsByQuestion=new HashMap<>();
        if(!candidates.isEmpty()) {
            List<Long> candidateIds=candidates.stream().map(Question::getId).toList();
            for(QuestionOption option:optionRepository
                    .findByQuestionIdInOrderByQuestionIdAscLabelAsc(candidateIds)) {
                optionsByQuestion.computeIfAbsent(option.getQuestionId(),key->new ArrayList<>())
                        .add(option);
            }
        }
        Map<Long,BattleQuestionOptionResolver.Snapshot> resolved=new HashMap<>();
        for(Question question:candidates) {
            BattleQuestionOptionResolver.resolve(question,
                    optionsByQuestion.getOrDefault(question.getId(),List.of()))
                    .ifPresent(snapshot->resolved.put(question.getId(),snapshot));
        }
        return resolved;
    }

    private void requireHuman(Long matchId,Long userId){
        if(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).isEmpty()){
            throw new ResponseStatusException(FORBIDDEN,"Bạn không thuộc trận đấu.");
        }
    }
    private String aiName(String difficulty){
        return switch(difficulty){
            case "EASY"->"JEPS Rookie";
            case "NORMAL"->"JEPS Challenger";
            case "HARD"->"JEPS Expert";
            case "EXPERT"->"JEPS Master";
            default->"JEPS Challenger";
        };
    }
    private OffsetDateTime matchDeadline(BattleMatch match) {
        return match.getStartedAt().plusSeconds(match.getDurationSeconds());
    }

    private OffsetDateTime now(){return OffsetDateTime.now(ZoneOffset.UTC);}

    private void publishMatchEvent(Long matchId,Map<String,Object> payload) {
        String destination="/topic/battle/match."+matchId+".event";
        if(TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    messagingTemplate.convertAndSend(destination,payload);
                }
            });
        } else {
            messagingTemplate.convertAndSend(destination,payload);
        }
    }

    private Object readJson(Object value){
        if (!(value instanceof String json)) {
            return value;
        }
        try {
            return objectMapper.readValue(json,Object.class);
        }catch(java.io.IOException exception){
            throw new IllegalStateException("Invalid Battle JSON payload.",exception);
        }
}
    private record CombatSummary(int maxHealth,int humanHealth,int aiHealth,
                                 int damagePerCorrectAnswer,
                                 boolean knockout,Map<String,Object> lastAttack,
                                 List<Map<String,Object>> combatEvents) {}

}
