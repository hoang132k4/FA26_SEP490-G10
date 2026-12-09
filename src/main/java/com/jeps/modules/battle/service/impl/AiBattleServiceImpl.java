package com.jeps.modules.battle.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.battle.service.AiBattleService;
import com.jeps.modules.battle.service.AiOpponentStrategy;
import com.jeps.modules.battle.service.BattleStatus;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiBattleServiceImpl implements AiBattleService {
    private static final int MAX_HEALTH = 100;
    private static final int DAMAGE_PER_CORRECT_ANSWER = 10;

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
        int duration=durationSeconds==null?180:durationSeconds;
        if(count<1||count>30) throw new ResponseStatusException(BAD_REQUEST,"Số câu hỏi phải từ 1 đến 30.");
        if(duration<30||duration>900) throw new ResponseStatusException(BAD_REQUEST,"Thời lượng phải từ 30 đến 900 giây.");

        OffsetDateTime now=now();
        BattleMatch match=BattleMatch.builder()
                .roomId(null).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(count).durationSeconds(duration)
                .matchConfig(Map.of("mode","AI","jlptLevel",level,"difficulty",diff))
                .createdAt(now).startedAt(now).build();
        BattleMatch saved=matchRepository.save(match);
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(saved.getMatchId()).userId(userId).score(0)
                .correctAnswers(0).wrongAnswers(0).unansweredQuestions(count)
                .playerStatus(BattleStatus.Player.ACTIVE).joinedAt(now).build());

        Random random=new Random(System.nanoTime());
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .matchId(saved.getMatchId()).aiName(aiName(diff))
                .difficulty(diff).jlptLevel(level).score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(count).participantStatus(BattleStatus.Player.ACTIVE)
                .aiSeed(random.nextLong()).createdAt(now).updatedAt(now).build();
        BattleAiParticipant savedAi=aiParticipantRepository.save(ai);
        createQuestionSnapshots(saved,level,count);
        int actualQuestionCount=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(saved.getMatchId()).size();
        saved.setQuestionCount(actualQuestionCount);
        matchPlayerRepository.findByMatchIdAndUserId(saved.getMatchId(),userId).ifPresent(player -> {
            player.setUnansweredQuestions(actualQuestionCount);
            matchPlayerRepository.save(player);
        });
        savedAi.setUnansweredQuestions(actualQuestionCount);
        aiParticipantRepository.save(savedAi);
        matchRepository.save(saved);
        return Map.of(
                "matchId",saved.getMatchId(),
                "jlptLevel",level,
                "difficulty",diff,
                "questionCount",saved.getQuestionCount(),
                "durationSeconds",duration,
                "startedAt",saved.getStartedAt().toString(),
                "aiParticipantId",savedAi.getAiParticipantId(),
                "aiName",savedAi.getAiName());
    }

    @Override
    @Transactional(readOnly=true)
    public Map<String,Object> getAiMatchState(Long userId,Long matchId){
        requireHuman(matchId,userId);
        BattleMatch match=matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        OffsetDateTime now=now();
        BattleMatchPlayer human=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).orElseThrow();
        CombatSummary combat=calculateCombat(match,human,ai,now);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())){
            Map<String,Object> finishedState=new LinkedHashMap<>();
            finishedState.put("matchId",matchId);
            finishedState.put("matchStatus",match.getMatchStatus());
            finishedState.put("battleMode",match.getBattleMode());
            finishedState.put("questionCount",match.getQuestionCount());
            finishedState.put("aiName",ai==null?"AI":ai.getAiName());
            finishedState.put("question",Map.of());
            addCombatState(finishedState,combat);
            return finishedState;
        }
        int count=match.getQuestionCount()==null?0:match.getQuestionCount();
        long questionSeconds=count>0?Math.max(1L,(long)match.getDurationSeconds()/count):1L;
        long elapsed=java.time.Duration.between(match.getStartedAt(),now).getSeconds();
        int index=(int)Math.min(count-1L,Math.max(0L,elapsed/questionSeconds));
        List<BattleQuestion> questions=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        BattleQuestion current=questions.stream()
                .filter(q->q.getQuestionOrder()==index+1).findFirst().orElse(null);
        Map<String,Object> question=Map.of();
        if(current!=null){
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("battleQuestionId",current.getBattleQuestionId());
            item.put("questionOrder",current.getQuestionOrder());
            item.put("prompt",readJson(current.getPromptSnapshot()));
            item.put("options",readJson(current.getOptionsSnapshot()));
            question=item;
        }
        boolean answered=current!=null && answerRepository
                .findByMatchIdAndBattleQuestionIdAndUserId(matchId,current.getBattleQuestionId(),userId)
                .isPresent();
        Map<String,Object> state = new LinkedHashMap<>();
        state.put("matchId",matchId);
        state.put("matchStatus",match.getMatchStatus());
        state.put("battleMode",match.getBattleMode());
        state.put("questionCount",count);
        state.put("durationSeconds",match.getDurationSeconds());
        state.put("aiName",ai==null?"AI":ai.getAiName());
        state.put("difficulty",ai==null?"NORMAL":ai.getDifficulty());
        state.put("jlptLevel",ai==null?"N5":ai.getJlptLevel());
        state.put("currentQuestionIndex",index);
        state.put("question",question);
        state.put("answeredCurrentQuestion",answered);
        OffsetDateTime questionDeadline=match.getStartedAt().plusSeconds((long)(index+1)*questionSeconds);
        state.put("questionDeadline",questionDeadline.toString());
        state.put("questionRemainingMs",Math.max(0L,
                java.time.Duration.between(now,questionDeadline).toMillis()));
        state.put("matchDeadline",match.getStartedAt().plusSeconds(match.getDurationSeconds()).toString());
        state.put("humanScore",human.getScore());
        state.put("aiScore",ai==null?0:ai.getScore());
        state.put("aiAnsweredCurrentQuestion",current!=null && ai!=null
                && aiAnswerRepository.findByMatchIdAndBattleQuestionIdAndAiParticipantId(
                        matchId,current.getBattleQuestionId(),ai.getAiParticipantId()).isPresent());
        state.put("humanAnswerCorrect",current==null?null:answerRepository
                .findByMatchIdAndBattleQuestionIdAndUserId(matchId,current.getBattleQuestionId(),userId)
                .map(BattleAnswer::getIsCorrect).orElse(null));
        addCombatState(state,combat);
        return state;
    }

    @Override
    @Transactional(readOnly=true)
    public Map<String,Object> getAiMatchResult(Long userId,Long matchId){
        requireHuman(matchId,userId);
        BattleMatch match=matchRepository.findById(matchId).orElseThrow();
        if(!BattleStatus.Match.FINISHED.equals(match.getMatchStatus())){
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa được máy chủ hoàn tất.");
        }
        BattleMatchPlayer human=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).orElseThrow();
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        CombatSummary combat=calculateCombat(match,human,ai,now());
        String result="DRAW";
        if(ai!=null){
            if(combat.humanHealth()>combat.aiHealth()) result="WIN";
            else if(combat.humanHealth()<combat.aiHealth()) result="LOSE";
        }
        Map<String,Object> payload=new LinkedHashMap<>();
        payload.put("matchId",matchId);
        payload.put("matchStatus",match.getMatchStatus());
        payload.put("questionCount",match.getQuestionCount()==null?0:match.getQuestionCount());
        payload.put("jlptLevel",ai==null?"N5":ai.getJlptLevel());
        payload.put("result",result);
        payload.put("humanScore",human.getScore());
        payload.put("aiScore",ai==null?0:ai.getScore());
        payload.put("humanCorrect",human.getCorrectAnswers());
        payload.put("humanWrong",human.getWrongAnswers());
        payload.put("humanUnanswered",human.getUnansweredQuestions());
        payload.put("aiName",ai==null?"AI":ai.getAiName());
        payload.put("aiDifficulty",ai==null?"NORMAL":ai.getDifficulty());
        payload.put("maxHealth",combat.maxHealth());
        payload.put("humanHealth",combat.humanHealth());
        payload.put("aiHealth",combat.aiHealth());
        payload.put("damagePerCorrectAnswer",DAMAGE_PER_CORRECT_ANSWER);
        payload.put("lastAttack",combat.lastAttack());
        payload.put("startedAt",match.getStartedAt()==null?"":match.getStartedAt().toString());
        payload.put("endedAt",match.getEndedAt()==null?"":match.getEndedAt().toString());
        payload.put("durationSeconds",match.getStartedAt()==null?0L:
                java.time.Duration.between(match.getStartedAt(),
                        match.getEndedAt()==null?now():match.getEndedAt()).getSeconds());
        return payload;
    }

    @Scheduled(fixedDelayString="${battle.ai-sweep-ms:1000}")
    @Transactional
    public void processAiAnswers(){
        for(BattleMatch candidate:matchRepository.findByMatchStatus(BattleStatus.Match.IN_PROGRESS)){
            BattleMatch match=matchRepository.findForUpdateByMatchId(candidate.getMatchId()).orElse(null);
            if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) continue;
            BattleAiParticipant ai=aiParticipantRepository.findByMatchId(match.getMatchId()).orElse(null);
            if(ai==null) continue;
            processAiForMatch(match,ai);
            BattleMatchPlayer human=matchPlayerRepository.findByMatchId(match.getMatchId()).stream()
                    .findFirst().orElse(null);
            if(human==null) continue;
            CombatSummary combat=calculateCombat(match,human,ai,now());
            if(combat.knockout() || match.getStartedAt()!=null
                    && now().isAfter(match.getStartedAt().plusSeconds(match.getDurationSeconds()))){
                finalizeAiMatch(match.getMatchId());
            }
        }
    }

    private void processAiForMatch(BattleMatch match,BattleAiParticipant ai){
        OffsetDateTime now=now();
        if(match.getStartedAt()==null||now.isAfter(match.getStartedAt().plusSeconds(match.getDurationSeconds()))) return;
        int count=match.getQuestionCount()==null?0:match.getQuestionCount();
        long questionSeconds=count>0?Math.max(1L,(long)match.getDurationSeconds()/count):1L;
        long elapsed=java.time.Duration.between(match.getStartedAt(),now).getSeconds();
        int index=(int)Math.min(count-1L,Math.max(0L,elapsed/questionSeconds));
        BattleQuestion question=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(match.getMatchId()).stream()
                .filter(q->q.getQuestionOrder()==index+1).findFirst().orElse(null);
        if(question==null) return;
        if(aiAnswerRepository.findByMatchIdAndBattleQuestionIdAndAiParticipantId(
                match.getMatchId(),question.getBattleQuestionId(),ai.getAiParticipantId()).isPresent()) return;

        Random random=new Random(ai.getAiSeed()+question.getBattleQuestionId());
        AiOpponentStrategy.AiProfile profile=AiOpponentStrategy.resolve(ai.getDifficulty());
        long elapsedForQuestion=Math.max(0,elapsed-(long)index*questionSeconds);
        int latestResponseMs=(int)Math.max(1L,Math.min(Integer.MAX_VALUE,questionSeconds*1000L-100L));
        int minimumResponseMs=Math.min(profile.minResponseMs(),latestResponseMs);
        int maximumResponseMs=Math.max(minimumResponseMs,Math.min(profile.maxResponseMs(),latestResponseMs));
        int responseMs=minimumResponseMs
                +random.nextInt(Math.max(1,maximumResponseMs-minimumResponseMs+1));
        if(elapsedForQuestion*1000L<responseMs) return;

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
        List<String> incorrectLabels=optionLabels.stream()
                .filter(label->!label.equals(correctLabel)).toList();
        if(incorrectLabels.isEmpty()) return;
        boolean correct=random.nextDouble()<profile.accuracy();
        String answerLabel=correct
                ?correctLabel
                :incorrectLabels.get(random.nextInt(incorrectLabels.size()));
        int points=correct?question.getPoints():0;
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .aiParticipantId(ai.getAiParticipantId()).matchId(match.getMatchId())
                .battleQuestionId(question.getBattleQuestionId()).answerLabel(answerLabel)
                .isCorrect(correct).pointsAwarded(points).responseTimeMs(responseMs)
                .submittedAt(now()).build());
        ai.setScore(ai.getScore()+points);
        if(correct) ai.setCorrectAnswers(ai.getCorrectAnswers()+1);
        else ai.setWrongAnswers(ai.getWrongAnswers()+1);
        ai.setUnansweredQuestions(Math.max(0,ai.getUnansweredQuestions()-1));
        ai.setUpdatedAt(now());
        aiParticipantRepository.save(ai);
    }

    @Transactional
    public void finalizeAiMatch(Long matchId){
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
        BattleAiParticipant ai=aiParticipantRepository.findByMatchId(matchId).orElse(null);
        if(ai==null) return;
        List<BattleMatchPlayer> humans=matchPlayerRepository.findByMatchId(matchId);
        OffsetDateTime ended=now();
        match.setMatchStatus(BattleStatus.Match.FINISHED);
        match.setEndedAt(ended);
        if(!humans.isEmpty()){
            BattleMatchPlayer human=humans.get(0);
            if(human.getUnansweredQuestions()!=null){
                human.setUnansweredQuestions(Math.max(0,human.getUnansweredQuestions()));
            }
            human.setPlayerStatus(BattleStatus.Player.FINISHED);
            human.setFinishedAt(ended);
            matchPlayerRepository.save(human);
            if(ai!=null){
                ai.setParticipantStatus(BattleStatus.Player.FINISHED);
                ai.setUpdatedAt(ended);
                CombatSummary combat=calculateCombat(match,human,ai,ended);
                if(combat.humanHealth()>combat.aiHealth()) {
                    match.setWinnerUserId(human.getUserId());
                    coinService.processVerifiedRewardByActivity(
                            human.getUserId(), "BATTLE", "BATTLE_WIN",
                            matchId + ":" + human.getUserId(),
                            java.math.BigDecimal.valueOf(human.getScore()));
                }
                aiParticipantRepository.save(ai);
            }
        }
        matchRepository.save(match);
    }

    private CombatSummary calculateCombat(BattleMatch match, BattleMatchPlayer human,
                                          BattleAiParticipant ai, OffsetDateTime now) {
        int humanHealth=MAX_HEALTH;
        int aiHealth=MAX_HEALTH;
        Map<String,Object> lastAttack=Map.of();
        if(ai==null || match.getStartedAt()==null || match.getQuestionCount()==null
                || match.getQuestionCount()<=0) {
            return new CombatSummary(MAX_HEALTH,humanHealth,aiHealth,false,lastAttack);
        }

        long questionSeconds=Math.max(1L,(long)match.getDurationSeconds()/match.getQuestionCount());
        OffsetDateTime matchDeadline=match.getStartedAt().plusSeconds(match.getDurationSeconds());
        List<BattleQuestion> questions=battleQuestionRepository
                .findByMatchIdOrderByQuestionOrderAsc(match.getMatchId());
        Map<Long,BattleAnswer> humanAnswers=new HashMap<>();
        answerRepository.findByMatchIdAndUserId(match.getMatchId(),human.getUserId())
                .forEach(answer->humanAnswers.put(answer.getBattleQuestionId(),answer));
        Map<Long,BattleAiAnswer> aiAnswers=new HashMap<>();
        aiAnswerRepository.findByMatchIdAndAiParticipantId(match.getMatchId(),ai.getAiParticipantId())
                .forEach(answer->aiAnswers.put(answer.getBattleQuestionId(),answer));
        for(BattleQuestion question:questions){
            if(question.getQuestionOrder()==null) continue;
            OffsetDateTime questionStarted=match.getStartedAt()
                    .plusSeconds((long)(question.getQuestionOrder()-1)*questionSeconds);
            OffsetDateTime questionDeadline=questionStarted.plusSeconds(questionSeconds);
            if(questionDeadline.isAfter(matchDeadline)) questionDeadline=matchDeadline;

            BattleAnswer humanAnswer=humanAnswers.get(question.getBattleQuestionId());
            BattleAiAnswer aiAnswer=aiAnswers.get(question.getBattleQuestionId());
            if((humanAnswer==null || aiAnswer==null) && now.isBefore(questionDeadline)){
                break;
            }

            boolean humanCorrect=humanAnswer!=null && Boolean.TRUE.equals(humanAnswer.getIsCorrect());
            boolean aiCorrect=aiAnswer!=null && Boolean.TRUE.equals(aiAnswer.getIsCorrect());
            String attacker="NONE";
            if(humanCorrect && aiCorrect){
                int humanTime=humanAnswer.getResponseTimeMs()==null
                        ?Integer.MAX_VALUE:humanAnswer.getResponseTimeMs();
                int aiTime=aiAnswer.getResponseTimeMs();
                if(humanTime<aiTime){
                    aiHealth=Math.max(0,aiHealth-DAMAGE_PER_CORRECT_ANSWER);
                    attacker="PLAYER";
                }else if(aiTime<humanTime){
                    humanHealth=Math.max(0,humanHealth-DAMAGE_PER_CORRECT_ANSWER);
                    attacker="AI";
                }else{
                    humanHealth=Math.max(0,humanHealth-DAMAGE_PER_CORRECT_ANSWER);
                    aiHealth=Math.max(0,aiHealth-DAMAGE_PER_CORRECT_ANSWER);
                    attacker="BOTH";
                }
            }else if(humanCorrect){
                aiHealth=Math.max(0,aiHealth-DAMAGE_PER_CORRECT_ANSWER);
                attacker="PLAYER";
            }else if(aiCorrect){
                humanHealth=Math.max(0,humanHealth-DAMAGE_PER_CORRECT_ANSWER);
                attacker="AI";
            }
            if(!"NONE".equals(attacker)){
                lastAttack=Map.of(
                        "questionOrder",question.getQuestionOrder(),
                        "attacker",attacker,
                        "message",attackMessage(attacker),
                        "humanHealth",humanHealth,
                        "aiHealth",aiHealth);
            }
            if(humanHealth==0 || aiHealth==0) break;
        }
        return new CombatSummary(MAX_HEALTH,humanHealth,aiHealth,
                humanHealth==0 || aiHealth==0,lastAttack);
    }

    private void addCombatState(Map<String,Object> state,CombatSummary combat){
        state.put("maxHealth",combat.maxHealth());
        state.put("humanHealth",combat.humanHealth());
        state.put("aiHealth",combat.aiHealth());
        state.put("damagePerCorrectAnswer",DAMAGE_PER_CORRECT_ANSWER);
        state.put("lastAttack",combat.lastAttack());
    }

    private String attackMessage(String attacker){
        return switch(attacker){
            case "PLAYER"->"Bạn ra đòn trước! Đối thủ mất 10 HP.";
            case "AI"->"Đối thủ ra đòn trước! Bạn mất 10 HP.";
            case "BOTH"->"Hai đòn trúng cùng lúc! Mỗi bên mất 10 HP.";
            default->"Chưa có đòn đánh.";
        };
    }

    private void createQuestionSnapshots(BattleMatch match,String level,int count){
        List<Question> candidates=questionRepository.findByStatusOrderByIdAsc("ACTIVE").stream()
                .filter(q->"ACTIVE".equalsIgnoreCase(q.getStatus()))
                .filter(q->q.getJlptLevel()==null||level.equalsIgnoreCase(q.getJlptLevel()))
                .filter(q->q.getParentId()==null && !"PASSAGE".equalsIgnoreCase(q.getQuestionType()))
                .filter(q->q.getContent()!=null && !q.getContent().isBlank())
                .filter(q->{
                    List<QuestionOption> options=optionRepository.findByQuestionIdOrderByLabelAsc(q.getId())
                            .stream()
                            .filter(option->option.getLabel()!=null && !option.getLabel().isBlank()
                                    && option.getOptionText()!=null && !option.getOptionText().isBlank())
                            .toList();
                    return options.size()>=2
                            && options.stream().anyMatch(option->Boolean.TRUE.equals(option.getIsCorrect()));
                })
                .limit(count).toList();
        int order=1;
        for(Question q:candidates){
            List<QuestionOption> opts=optionRepository.findByQuestionIdOrderByLabelAsc(q.getId());
            List<Map<String,Object>> safeOptions=new ArrayList<>();
            String correctLabel=null;
            for(QuestionOption opt:opts){
                if(opt.getLabel()==null || opt.getLabel().isBlank()
                        || opt.getOptionText()==null || opt.getOptionText().isBlank()) continue;
                safeOptions.add(Map.of("label",opt.getLabel(),"text",opt.getOptionText()));
                if(Boolean.TRUE.equals(opt.getIsCorrect())) correctLabel=opt.getLabel();
            }
            if(safeOptions.size()<2 || correctLabel==null) continue;
            battleQuestionRepository.save(BattleQuestion.builder()
                    .matchId(match.getMatchId()).questionId(q.getId()).questionOrder(order++)
                    .questionType(q.getQuestionType()).promptSnapshot(Map.of("content",q.getContent()))
                    .optionsSnapshot(safeOptions)
                    .correctAnswerSnapshot(correctLabel==null?Map.of():Map.of("label",correctLabel))
                    .explanationSnapshot(q.getExplanation()).points(1).createdAt(now()).build());
        }
        match.setQuestionCount(order-1);
        if(order==1){
            throw new ResponseStatusException(CONFLICT,
                    "Không có câu hỏi hợp lệ cho cấp JLPT này. Vui lòng liên hệ quản lý nội dung.");
        }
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
    private OffsetDateTime now(){return OffsetDateTime.now(ZoneOffset.UTC);}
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
                                 boolean knockout,Map<String,Object> lastAttack) {}
}
