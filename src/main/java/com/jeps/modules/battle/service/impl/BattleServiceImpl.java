package com.jeps.modules.battle.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.util.DefaultAvatarSupport;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.dto.BattleAnswerResult;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.battle.service.BattleService;
import com.jeps.modules.battle.service.BattleStatus;
import com.jeps.modules.battle.service.AiBattleService;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class BattleServiceImpl implements BattleService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final long ANSWER_TRANSITION_MILLIS=1500L;
    private static final int PVP_MAX_HEALTH=100;
    private static final int DAMAGE_PER_CORRECT_ANSWER=10;

    private final BattleRoomRepository roomRepository;
    private final BattleRoomPlayerRepository roomPlayerRepository;
    private final BattleMatchRepository matchRepository;
    private final BattleMatchPlayerRepository matchPlayerRepository;
    private final BattleQuestionRepository battleQuestionRepository;
    private final BattleAnswerRepository answerRepository;
    private final BattleTeamRepository teamRepository;
    private final BattleTeamMemberRepository teamMemberRepository;
    private final BattleLeaderboardRepository leaderboardRepository;
    private final BattleAiParticipantRepository aiParticipantRepository;
    private final AiBattleService aiBattleService;
    private final QuestionRepository questionRepository;
    private final QuestionOptionRepository optionRepository;
    private final UserRepository userRepository;
    private final CoinService coinService;
    private final ObjectMapper objectMapper;
    private final SimpMessagingTemplate messagingTemplate;

    @Override
    @Transactional
    public BattleRoom createRoom(Long userId, String battleMode, int maxPlayers) {
        validateUser(userId);
        String mode = normalizeMode(battleMode);
        if (mode.equals("1V1") && maxPlayers != 2) maxPlayers = 2;
        if (mode.equals("TEAM") && (maxPlayers < 2 || maxPlayers > 8)) {
            throw new ResponseStatusException(BAD_REQUEST, "Team Battle cần tối thiểu 2 và tối đa 8 người.");
        }
        String code;
        do { code = randomCode(); } while (roomRepository.existsByRoomCode(code));
        OffsetDateTime now = now();
        BattleRoom room = BattleRoom.builder()
                .roomCode(code).hostUserId(userId).battleMode(mode).roomStatus(BattleStatus.Room.WAITING)
                .maxPlayers(maxPlayers).isPrivate(true).settings(Map.of())
                .createdAt(now).build();
        BattleRoom saved = roomRepository.save(room);
        roomPlayerRepository.save(BattleRoomPlayer.builder()
                .roomId(saved.getRoomId()).userId(userId).playerStatus("JOINED")
                .joinedAt(now).build());
        publish("room."+saved.getRoomId()+".event",
                Map.of("type","ROOM_PLAYER_JOINED","roomId",saved.getRoomId(),"userId",userId));
        return saved;
    }

    @Override
    @Transactional
    public BattleRoom findMatch(Long userId, String battleMode, int maxPlayers) {
        validateUser(userId);
        String mode = normalizeMode(battleMode);
        if (mode.equals("1V1")) {
            maxPlayers = 2;
        } else if (maxPlayers < 2 || maxPlayers > 8 || maxPlayers % 2 != 0) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Ghép trận Team cần sức chứa chẵn từ 2 đến 8 người.");
        }

        roomRepository.lockMatchmakingQueue();
        for (BattleRoomPlayer membership : roomPlayerRepository.findByUserIdAndLeftAtIsNull(userId)) {
            BattleRoom currentRoom = roomRepository.findById(membership.getRoomId()).orElse(null);
            if (currentRoom == null) continue;
            if (BattleStatus.Room.WAITING.equals(currentRoom.getRoomStatus())) {
                if (isMatchmakingRoom(currentRoom)
                        && mode.equals(currentRoom.getBattleMode())
                        && maxPlayers == currentRoom.getMaxPlayers()) {
                    return currentRoom;
                }
                throw new ResponseStatusException(CONFLICT,
                        "Bạn đang ở trong một phòng chờ khác. Hãy rời phòng trước khi tìm trận.");
            }
            if (BattleStatus.Room.IN_PROGRESS.equals(currentRoom.getRoomStatus())) {
                throw new ResponseStatusException(CONFLICT,
                        "Bạn đang ở trong một trận đấu. Hãy kết thúc trận trước khi tìm trận mới.");
            }
        }

        List<BattleRoom> waitingRooms = roomRepository
                .findWaitingPublicRoomsForMatchmaking(
                        BattleStatus.Room.WAITING, mode);
        for (BattleRoom room : waitingRooms) {
            if (!isMatchmakingRoom(room) || !Objects.equals(room.getMaxPlayers(), maxPlayers)) continue;
            List<BattleRoomPlayer> players = roomPlayerRepository.findByRoomIdAndLeftAtIsNull(room.getRoomId());
            if (players.size() >= maxPlayers) continue;

            BattleRoomPlayer player = roomPlayerRepository.findByRoomIdAndUserId(room.getRoomId(), userId)
                    .orElseGet(() -> BattleRoomPlayer.builder()
                            .roomId(room.getRoomId()).userId(userId).build());
            OffsetDateTime joinedAt = now();
            player.setPlayerStatus(BattleStatus.RoomPlayer.READY);
            player.setJoinedAt(joinedAt);
            player.setReadyAt(joinedAt);
            player.setLeftAt(null);
            roomPlayerRepository.save(player);
            players.add(player);
            publish("room." + room.getRoomId() + ".event",
                    Map.of("type", "ROOM_PLAYER_JOINED", "roomId", room.getRoomId(), "userId", userId));

            if (players.size() == maxPlayers) {
                startMatchForRoom(room, players);
            }
            return room;
        }

        String code;
        do {
            code = randomCode();
        } while (roomRepository.existsByRoomCode(code));
        OffsetDateTime createdAt = now();
        BattleRoom room = roomRepository.save(BattleRoom.builder()
                .roomCode(code)
                .hostUserId(userId)
                .battleMode(mode)
                .roomStatus(BattleStatus.Room.WAITING)
                .maxPlayers(maxPlayers)
                .isPrivate(false)
                .settings(Map.of("matchmaking", true))
                .createdAt(createdAt)
                .build());
        roomPlayerRepository.save(BattleRoomPlayer.builder()
                .roomId(room.getRoomId())
                .userId(userId)
                .playerStatus(BattleStatus.RoomPlayer.READY)
                .joinedAt(createdAt)
                .readyAt(createdAt)
                .build());
        publish("room." + room.getRoomId() + ".event",
                Map.of("type", "ROOM_PLAYER_JOINED", "roomId", room.getRoomId(), "userId", userId));
        return room;
    }

    @Override
    @Transactional
    public BattleRoom joinRoom(Long userId, String roomCode) {
        validateUser(userId);
        BattleRoom room = roomRepository.findByRoomCodeForUpdate(roomCode == null ? "" : roomCode.trim().toUpperCase())
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Không tìm thấy phòng."));
        if (!BattleStatus.Room.WAITING.equals(room.getRoomStatus())) {
            throw new ResponseStatusException(CONFLICT, "Phòng không còn nhận người chơi.");
        }
        if (isMatchmakingRoom(room)) {
            throw new ResponseStatusException(CONFLICT, "Phòng ghép trận không thể tham gia bằng mã.");
        }
        long joined = roomPlayerRepository.findByRoomIdAndLeftAtIsNull(room.getRoomId()).size();
        Optional<BattleRoomPlayer> existing = roomPlayerRepository.findByRoomIdAndUserId(room.getRoomId(), userId);
        if (existing.isPresent() && existing.get().getLeftAt() == null) return room;
        if (joined >= room.getMaxPlayers()) {
            throw new ResponseStatusException(CONFLICT, "Phòng đã đầy.");
        }
        BattleRoomPlayer player = existing.orElseGet(() -> BattleRoomPlayer.builder()
                .roomId(room.getRoomId()).userId(userId).build());
        player.setPlayerStatus(BattleStatus.RoomPlayer.JOINED);
        player.setJoinedAt(now());
        player.setReadyAt(null);
        player.setLeftAt(null);
        roomPlayerRepository.save(player);
        publish("room."+room.getRoomId()+".event",
                Map.of("type","ROOM_PLAYER_JOINED","roomId",room.getRoomId(),"userId",userId));
        return room;
    }

    @Override @Transactional(readOnly=true)
    public BattleRoom getRoom(Long userId, Long roomId) {
        validateUser(userId);
        BattleRoom room = roomRepository.findById(roomId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Không tìm thấy phòng."));
        requireRoomMember(roomId,userId);
        return room;
    }

    @Override @Transactional(readOnly=true)
    public Map<String,Object> getRoomState(Long userId, Long roomId) {
        BattleRoom room = getRoom(userId, roomId);
        Map<String,Object> state = new LinkedHashMap<>();
        state.put("roomId", room.getRoomId());
        state.put("roomCode", room.getRoomCode());
        state.put("hostUserId", room.getHostUserId());
        state.put("battleMode", room.getBattleMode());
        state.put("roomStatus", room.getRoomStatus());
        state.put("maxPlayers", room.getMaxPlayers());
        state.put("isPrivate", room.getIsPrivate());
        state.put("matchmaking", isMatchmakingRoom(room));
        state.put("players", getRoomPlayers(userId, roomId));
        matchRepository.findFirstByRoomIdAndMatchStatusOrderByCreatedAtDesc(
                roomId, BattleStatus.Match.IN_PROGRESS)
                .ifPresent(match -> state.put("matchId", match.getMatchId()));
        return state;
    }

    @Override @Transactional
    public BattleRoom leaveRoom(Long userId, Long roomId) {
        BattleRoom room = roomRepository.findByRoomIdForUpdate(roomId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Không tìm thấy phòng."));
        BattleRoomPlayer player = roomPlayerRepository.findByRoomIdAndUserId(roomId,userId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy người chơi."));
        if (player.getLeftAt() != null) {
            throw new ResponseStatusException(CONFLICT, "Bạn đã rời phòng.");
        }
        player.setLeftAt(now());
        player.setPlayerStatus("LEFT");
        roomPlayerRepository.save(player);
        if (BattleStatus.Room.WAITING.equals(room.getRoomStatus())) {
            List<BattleRoomPlayer> remainingPlayers = roomPlayerRepository
                    .findByRoomIdAndLeftAtIsNull(roomId);
            if (isMatchmakingRoom(room)) {
                if (remainingPlayers.isEmpty()) {
                    room.setRoomStatus(BattleStatus.Room.CANCELLED);
                    room.setClosedAt(now());
                } else if (room.getHostUserId().equals(userId)) {
                    room.setHostUserId(remainingPlayers.get(0).getUserId());
                }
                roomRepository.save(room);
            } else if (room.getHostUserId().equals(userId)) {
                room.setRoomStatus(BattleStatus.Room.CANCELLED);
                room.setClosedAt(now());
                roomRepository.save(room);
            }
        }
        matchRepository.findFirstByRoomIdAndMatchStatusOrderByCreatedAtDesc(roomId,BattleStatus.Match.IN_PROGRESS)
                .ifPresent(match -> matchPlayerRepository.findByMatchIdAndUserId(match.getMatchId(),userId)
                        .ifPresent(matchPlayer -> {
                            matchPlayer.setPlayerStatus(BattleStatus.Player.FORFEIT);
                            matchPlayer.setFinishedAt(now());
                            matchPlayerRepository.save(matchPlayer);
                            finalizeIfForfeitDecidesMatch(match, userId);
                        }));
        publish("room."+roomId+".event",
                Map.of("type","ROOM_PLAYER_LEFT","roomId",roomId,"userId",userId));
        return room;
    }

    @Override @Transactional
    public Map<String,Object> leaveMatch(Long userId,Long matchId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId)
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        BattleMatchPlayer player=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId)
                .orElseThrow(()->new ResponseStatusException(FORBIDDEN,"Bạn không thuộc trận đấu."));
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())
                || BattleStatus.Player.FORFEIT.equals(player.getPlayerStatus())) {
            return Map.of("matchId",matchId,"matchStatus",match.getMatchStatus());
        }
        player.setPlayerStatus(BattleStatus.Player.FORFEIT);
        player.setFinishedAt(now());
        matchPlayerRepository.save(player);
        finalizeIfForfeitDecidesMatch(match,userId);
        String matchStatus=matchRepository.findById(matchId)
                .map(BattleMatch::getMatchStatus).orElse(match.getMatchStatus());
        return Map.of("matchId",matchId,"matchStatus",matchStatus);
    }

    @Override @Transactional
    public BattleRoom setReady(Long userId, Long roomId, boolean ready) {
        BattleRoom room = roomRepository.findByRoomIdForUpdate(roomId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Không tìm thấy phòng."));
        if (!BattleStatus.Room.WAITING.equals(room.getRoomStatus())) {
            throw new ResponseStatusException(CONFLICT, "Phòng không còn ở trạng thái chờ.");
        }
        if (isMatchmakingRoom(room)) {
            throw new ResponseStatusException(CONFLICT,
                    "Trạng thái sẵn sàng được tự động quản lý khi ghép trận.");
        }
        requireRoomMember(roomId,userId);
        BattleRoomPlayer player = roomPlayerRepository.findByRoomIdAndUserId(roomId,userId).orElseThrow();
        player.setPlayerStatus(ready ? BattleStatus.RoomPlayer.READY : BattleStatus.RoomPlayer.JOINED);
        player.setReadyAt(ready ? now() : null);
        roomPlayerRepository.save(player);
        publish("room."+roomId+".event",
                Map.of("type","ROOM_READY_CHANGED","roomId",roomId,"userId",userId,"ready",ready));
        return roomRepository.findById(roomId).orElseThrow();
    }

    @Override @Transactional
    public BattleMatch startMatch(Long userId, Long roomId) {
        BattleRoom room = roomRepository.findByRoomIdForUpdate(roomId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy phòng."));
        if (!room.getHostUserId().equals(userId)) throw new ResponseStatusException(FORBIDDEN,"Chỉ host mới bắt đầu trận.");
        if (!BattleStatus.Room.WAITING.equals(room.getRoomStatus())) throw new ResponseStatusException(CONFLICT,"Phòng không ở trạng thái chờ.");
        List<BattleRoomPlayer> players = roomPlayerRepository.findByRoomIdAndLeftAtIsNull(roomId);
        if (players.size() < 2) throw new ResponseStatusException(CONFLICT,"Cần ít nhất 2 người.");
        if (players.stream().anyMatch(p -> !BattleStatus.RoomPlayer.READY.equals(p.getPlayerStatus()))) {
            throw new ResponseStatusException(CONFLICT,"Tất cả người chơi phải READY.");
        }
        return startMatchForRoom(room, players);
    }

    private BattleMatch startMatchForRoom(BattleRoom room, List<BattleRoomPlayer> players) {
        Long roomId = room.getRoomId();
        OffsetDateTime now = now();
        BattleMatch match = BattleMatch.builder()
                .roomId(roomId).battleMode(room.getBattleMode()).matchStatus("PREPARING")
                .questionCount(10).durationSeconds(180).matchConfig(Map.of("jlptLevel", "N5"))
                .createdAt(now).build();
        BattleMatch saved = matchRepository.save(match);
        createQuestionSnapshots(saved, players);
        for (BattleRoomPlayer p : players) {
            matchPlayerRepository.save(BattleMatchPlayer.builder()
                    .matchId(saved.getMatchId()).userId(p.getUserId()).score(0)
                    .correctAnswers(0).wrongAnswers(0).unansweredQuestions(saved.getQuestionCount())
                    .playerStatus(BattleStatus.Player.ACTIVE).joinedAt(now).build());
        }
        if ("TEAM".equals(saved.getBattleMode())) assignTeams(saved,players);
        OffsetDateTime startedAt=now();
        setQuestionProgress(saved,0,startedAt);
        initializePlayerQuestionProgress(saved, players, startedAt);
        saved.setMatchStatus(BattleStatus.Match.IN_PROGRESS);
        saved.setStartedAt(startedAt);
        matchRepository.save(saved);
        room.setRoomStatus(BattleStatus.Room.IN_PROGRESS);
        room.setStartedAt(startedAt);
        roomRepository.save(room);
        publish("room."+roomId+".event",
                Map.of("type","MATCH_STARTED","roomId",roomId,"matchId",saved.getMatchId(),
                        "startedAt",saved.getStartedAt().toString(),
                        "deadline",saved.getStartedAt().plusSeconds(saved.getDurationSeconds()).toString()));
        int questionCount=saved.getQuestionCount()==null?0:saved.getQuestionCount();
        long questionSeconds=questionCount>0
                ?Math.max(1L,(long)saved.getDurationSeconds()/questionCount):0L;
        publish("match."+saved.getMatchId()+".event",
                Map.of("type","QUESTION_STARTED","matchId",saved.getMatchId(),
                        "currentQuestionIndex",0,
                        "questionStartedAt",saved.getStartedAt().toString(),
                        "questionDeadline",saved.getStartedAt().plusSeconds(questionSeconds).toString()));
        return saved;
    }

    @Override @Transactional(readOnly=true)
    public BattleMatch getMatch(Long userId,Long matchId) {
        requireMatchMember(matchId,userId);
        return matchRepository.findById(matchId).orElseThrow();
    }

    @Override @Transactional(readOnly=true)
    public Map<String,Object> getActiveQuestions(Long userId,Long matchId) {
        return getMatchState(userId, matchId);
    }

    @Override @Transactional(readOnly=true)
    public Map<String,Object> getMatchState(Long userId,Long matchId) {
        requireMatchMember(matchId,userId);
        BattleMatch match=matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        OffsetDateTime now=now();
        List<BattleQuestion> questions=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        List<BattleAnswer> matchAnswers=answerRepository.findByMatchId(matchId);
        if (!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) {
            return Map.ofEntries(
                    Map.entry("matchId",matchId),
                    Map.entry("matchStatus",match.getMatchStatus()),
                    Map.entry("currentQuestionIndex",-1),
                    Map.entry("question",Map.of()),
                    Map.entry("questionStartedAt",""),
                    Map.entry("questionDeadline",""),
                    Map.entry("questionCount",match.getQuestionCount()==null?0:match.getQuestionCount()),
                    Map.entry("playerFinished",true),
                    Map.entry("lastAnswer",lastAnswerPayload(matchAnswers,userId)),
                    Map.entry("scores",getMatchScores(matchId,match,now,matchAnswers,questions)),
                    Map.entry("matchDeadline",match.getStartedAt()==null?"":
                            matchDeadline(match).toString()));
        }
        if(match.getStartedAt()==null){
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa có thời gian bắt đầu.");
        }
        OffsetDateTime matchDeadline=matchDeadline(match);
        if(!now.isBefore(matchDeadline)){
            throw new ResponseStatusException(CONFLICT,"Trận đấu đã hết thời gian.");
        }
        int questionCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        if(questionCount<=0){
            throw new ResponseStatusException(CONFLICT,"Trận đấu không có câu hỏi.");
        }
        long questionSeconds=Math.max(1L,(long)match.getDurationSeconds()/questionCount);
        if(questions.isEmpty()){
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa có câu hỏi.");
        }
        QuestionProgress progress=currentPlayerQuestionProgress(match,userId,now,questionSeconds);
        List<BattleQuestion> playerQuestions=questionsForPlayer(match,userId,questions);
        int currentIndex=Math.min(questionCount,progress.index());
        boolean playerFinished=currentIndex>=questionCount || currentIndex>=playerQuestions.size();
        BattleQuestion current=playerFinished?null:playerQuestions.get(currentIndex);
        OffsetDateTime questionStartedAt=progress.startedAt();
        OffsetDateTime questionDeadline=questionStartedAt.plusSeconds(questionSeconds);
        if(questionDeadline.isAfter(matchDeadline)) questionDeadline=matchDeadline;
        long questionRemainingMs=Math.max(0L,
                java.time.Duration.between(now,questionDeadline).toMillis());
        questionRemainingMs=Math.min(questionSeconds*1000L,questionRemainingMs);
        Map<String,Object> item=playerFinished?Map.of():questionPayload(current);
        Map<String,Object> state=new LinkedHashMap<>();
        state.put("matchId",matchId);
        state.put("matchStatus",match.getMatchStatus());
        state.put("battleMode",match.getBattleMode());
        state.put("jlptLevel",configuredJlptLevel(match.getMatchConfig()));
        state.put("questionCount",questionCount);
        state.put("durationSeconds",match.getDurationSeconds());
        state.put("currentQuestionIndex",currentIndex);
        state.put("playerFinished",playerFinished);
        state.put("question",item);
        Optional<BattleAnswer> currentAnswer=current==null?Optional.empty():matchAnswers.stream()
                .filter(answer->Objects.equals(answer.getBattleQuestionId(),current.getBattleQuestionId())
                        && Objects.equals(answer.getUserId(),userId))
                .findFirst();
        state.put("answeredCurrentQuestion",currentAnswer.isPresent());
        currentAnswer.ifPresent(answer -> state.put("myAnswer",Map.of(
                "isCorrect",Boolean.TRUE.equals(answer.getIsCorrect()),
                "pointsAwarded",answer.getPointsAwarded()==null?0:answer.getPointsAwarded())));
        state.put("questionStartedAt",questionStartedAt.toString());
        state.put("questionDeadline",playerFinished?"":questionDeadline.toString());
        state.put("questionRemainingMs",playerFinished?0L:questionRemainingMs);
        state.put("lastAnswer",lastAnswerPayload(matchAnswers,userId));
        state.put("scores",getMatchScores(matchId,match,now,matchAnswers,questions));
        state.put("matchDeadline",matchDeadline.toString());
        return state;
    }

    private List<Map<String,Object>> getMatchScores(Long matchId,BattleMatch match,OffsetDateTime now,
                                                    List<BattleAnswer> matchAnswers,
                                                    List<BattleQuestion> questions) {
        Map<Long,Set<Long>> answeredQuestionIdsByUser=new HashMap<>();
        for(BattleAnswer answer:matchAnswers) {
            if(answer.getUserId()!=null && answer.getBattleQuestionId()!=null) {
                answeredQuestionIdsByUser.computeIfAbsent(answer.getUserId(),ignored->new HashSet<>())
                        .add(answer.getBattleQuestionId());
            }
        }
        Map<Long,BattleTeamMember> membersByUser = new HashMap<>();
        Map<Long,BattleTeam> teamsById = new HashMap<>();
        for (BattleTeamMember member : teamMemberRepository.findByMatchId(matchId)) {
            membersByUser.put(member.getUserId(), member);
        }
        for (BattleTeam team : teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId)) {
            teamsById.put(team.getTeamId(), team);
        }
        List<BattleMatchPlayer> matchPlayers=matchPlayerRepository.findByMatchId(matchId);
        Map<Long,Integer> pvpHealthByUser=calculatePvpHealth(
                matchId,match,matchPlayers,matchAnswers);
        Set<Long> userIds=new HashSet<>();
        matchPlayers.forEach(player->userIds.add(player.getUserId()));
        Map<Long,User> usersById=new HashMap<>();
        userRepository.findAllById(userIds).forEach(user->usersById.put(user.getUserId(),user));
        List<Map<String,Object>> scores = new ArrayList<>();
        long questionSeconds=match==null || match.getQuestionCount()==null || match.getQuestionCount()<=0
                ?1L:Math.max(1L,(long)match.getDurationSeconds()/match.getQuestionCount());
        for (BattleMatchPlayer player : matchPlayers) {
            Map<String,Object> score = new LinkedHashMap<>();
            score.put("userId", player.getUserId());
            score.put("displayName",displayName(usersById.get(player.getUserId()),player.getUserId()));
            score.put("score", player.getScore());
            score.put("correctAnswers", player.getCorrectAnswers());
            score.put("wrongAnswers", player.getWrongAnswers());
            score.put("playerStatus", player.getPlayerStatus());
            score.put("health",pvpHealthByUser.getOrDefault(player.getUserId(),PVP_MAX_HEALTH));
            QuestionProgress progress=match==null?null:
                    currentPlayerQuestionProgress(match,player.getUserId(),now,questionSeconds);
            List<BattleQuestion> playerQuestions=match==null?List.of():
                    questionsForPlayer(match,player.getUserId(),questions);
            boolean answeredCurrent=progress!=null && progress.index()<playerQuestions.size()
                    && answeredQuestionIdsByUser.getOrDefault(player.getUserId(),Set.of())
                    .contains(playerQuestions.get(progress.index()).getBattleQuestionId());
            score.put("answeredCurrentQuestion",answeredCurrent);
            score.put("playerFinished",progress!=null && (progress.index()>=playerQuestions.size()
                    || match.getQuestionCount()!=null && progress.index()>=match.getQuestionCount()));
            BattleTeamMember member = membersByUser.get(player.getUserId());
            BattleTeam team = member == null ? null : teamsById.get(member.getTeamId());
            if (team != null) {
                score.put("teamId", team.getTeamId());
                score.put("teamName", team.getTeamName());
                score.put("teamScore", team.getTotalScore());
            }
            scores.add(score);
        }
        return scores;
    }

    private Map<Long,Integer> calculatePvpHealth(Long matchId,BattleMatch match,
                                                 List<BattleMatchPlayer> players,
                                                 List<BattleAnswer> answers) {
        Map<Long,Set<Long>> correctQuestionIdsByUser=new HashMap<>();
        for(BattleAnswer answer:answers) {
            if(Boolean.TRUE.equals(answer.getIsCorrect()) && answer.getUserId()!=null
                    && answer.getBattleQuestionId()!=null) {
                correctQuestionIdsByUser.computeIfAbsent(answer.getUserId(),ignored->new HashSet<>())
                        .add(answer.getBattleQuestionId());
            }
        }
        Map<Long,BattleTeamMember> membersByUser=new HashMap<>();
        if("TEAM".equals(match.getBattleMode())) {
            teamMemberRepository.findByMatchId(matchId)
                    .forEach(member->membersByUser.put(member.getUserId(),member));
        }
        Map<Long,Integer> healthByUser=new HashMap<>();
        for(BattleMatchPlayer player:players) {
            BattleTeamMember member=membersByUser.get(player.getUserId());
            int incomingHits=0;
            for(BattleMatchPlayer attacker:players) {
                if(Objects.equals(player.getUserId(),attacker.getUserId())) continue;
                if(member!=null) {
                    BattleTeamMember attackerMember=membersByUser.get(attacker.getUserId());
                    if(attackerMember==null || Objects.equals(member.getTeamId(),attackerMember.getTeamId())) {
                        continue;
                    }
                }
                incomingHits+=correctQuestionIdsByUser.getOrDefault(attacker.getUserId(),Set.of()).size();
            }
            healthByUser.put(player.getUserId(),
                    Math.max(0,PVP_MAX_HEALTH-incomingHits*DAMAGE_PER_CORRECT_ANSWER));
        }
        return healthByUser;
    }

    private Long findPvpOpponentUserId(Long matchId,BattleMatch match,Long userId,
                                       List<BattleMatchPlayer> players) {
        Map<Long,Long> teamByUser=new HashMap<>();
        if("TEAM".equals(match.getBattleMode())) {
            teamMemberRepository.findByMatchId(matchId)
                    .forEach(member->teamByUser.put(member.getUserId(),member.getTeamId()));
        }
        Long ownTeamId=teamByUser.get(userId);
        for(BattleMatchPlayer player:players) {
            if(Objects.equals(player.getUserId(),userId)) continue;
            if(ownTeamId!=null) {
                Long playerTeamId=teamByUser.get(player.getUserId());
                if(playerTeamId==null || Objects.equals(ownTeamId,playerTeamId)) continue;
            }
            return player.getUserId();
        }
        return null;
    }

    @Override @Transactional
    public BattleAnswerResult submitAnswer(Long userId,Long matchId,Long battleQuestionId,
                                           String answerLabel,Integer responseTimeMs) {
        BattleMatch match = matchRepository.findForUpdateByMatchId(matchId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        if (!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) throw new ResponseStatusException(CONFLICT,"Trận đấu đã kết thúc.");
        BattleMatchPlayer player = matchPlayerRepository.findByMatchIdAndUserId(matchId,userId)
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "Bạn không thuộc trận này."));
        if (!BattleStatus.Player.ACTIVE.equals(player.getPlayerStatus())) {
            throw new ResponseStatusException(CONFLICT, "Người chơi không còn hoạt động trong trận.");
        }
        OffsetDateTime submittedAt = now();
        if (!submittedAt.isBefore(matchDeadline(match))) {
            throw new ResponseStatusException(CONFLICT,"Đã hết thời gian trả lời.");
        }
        if (answerRepository.findByMatchIdAndBattleQuestionIdAndUserId(matchId,battleQuestionId,userId).isPresent()) {
            throw new ResponseStatusException(CONFLICT,"Câu hỏi đã được trả lời.");
        }
        BattleQuestion question = battleQuestionRepository.findByMatchIdAndBattleQuestionId(
                        matchId, battleQuestionId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy câu hỏi."));
        if (!question.getMatchId().equals(matchId)) throw new ResponseStatusException(BAD_REQUEST,"Câu hỏi không thuộc trận.");
        int questionCount=match.getQuestionCount()==null||match.getQuestionCount()<=0
                ?1:match.getQuestionCount();
        long questionSeconds=Math.max(1L,(long)match.getDurationSeconds()/questionCount);
        List<BattleQuestion> questions=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        List<BattleQuestion> playerQuestions=questionsForPlayer(match,userId,questions);
        QuestionProgress progress=currentPlayerQuestionProgress(match,userId,submittedAt,questionSeconds);
        int currentIndex=progress.index();
        if(currentIndex>=questionCount || currentIndex>=playerQuestions.size()
                || !Objects.equals(playerQuestions.get(currentIndex).getBattleQuestionId(),battleQuestionId)){
            throw new ResponseStatusException(CONFLICT,"Câu hỏi không phải câu hiện tại.");
        }
        if(submittedAt.isBefore(progress.startedAt())) {
            throw new ResponseStatusException(CONFLICT,"Câu hỏi chưa bắt đầu.");
        }
        OffsetDateTime questionDeadline=progress.startedAt().plusSeconds(questionSeconds);
        if (!submittedAt.isBefore(questionDeadline)) {
            throw new ResponseStatusException(CONFLICT,"Đã hết thời gian cho câu hỏi này.");
        }
        long serverResponseTimeMs=Math.max(0L,
                java.time.Duration.between(progress.startedAt(),submittedAt).toMillis());
        if (!hasAnswerOption(question.getOptionsSnapshot(), answerLabel)) {
            throw new ResponseStatusException(BAD_REQUEST, "Đáp án không hợp lệ.");
        }
        Object correct = readJson(question.getCorrectAnswerSnapshot());
        String correctLabel = correct instanceof Map<?,?> map
                ? String.valueOf(map.get("label"))
                : String.valueOf(correct);
        boolean isCorrect = answerLabel != null && answerLabel.equalsIgnoreCase(correctLabel);
        int points = isCorrect ? question.getPoints() : 0;
        answerRepository.save(BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(battleQuestionId).userId(userId)
                .answerSnapshot(Map.of("label",answerLabel == null ? "" : answerLabel))
                .isCorrect(isCorrect).pointsAwarded(points).responseTimeMs((int)Math.min(Integer.MAX_VALUE,serverResponseTimeMs))
                .submittedAt(submittedAt).build());
        synchronizePlayerAnswerStats(player,points,isCorrect);
        player.setUnansweredQuestions(Math.max(0,player.getUnansweredQuestions()-1));
        matchPlayerRepository.save(player);
        updateTeamScore(match,player);
        Map<String,Object> aiState=null;
        if(isAiMatch(match)) {
            aiBattleService.resolveHumanAnswer(userId,matchId,battleQuestionId);
            aiState=aiBattleService.getAiMatchState(userId,matchId);
        }
        Integer humanHealth=numberValue(aiState,"humanHealth");
        Integer opponentHealth=numberValue(aiState,"aiHealth");
        Map<Long,Integer> healthByUser=new HashMap<>();
        if(aiState==null) {
            List<BattleMatchPlayer> playersForHealth=matchPlayerRepository.findByMatchId(matchId);
            healthByUser=calculatePvpHealth(
                    matchId,match,playersForHealth,answerRepository.findByMatchId(matchId));
            humanHealth=healthByUser.get(userId);
            Long opponentUserId=findPvpOpponentUserId(matchId,match,userId,playersForHealth);
            opponentHealth=opponentUserId==null?null:healthByUser.get(opponentUserId);
        } else if(humanHealth!=null) {
            healthByUser.put(userId,humanHealth);
        }
        Map<String,Object> scoreUpdate = new LinkedHashMap<>();
        scoreUpdate.put("type","SCORE_UPDATE");
        scoreUpdate.put("matchId",matchId);
        scoreUpdate.put("userId",userId);
        scoreUpdate.put("score",player.getScore());
        scoreUpdate.put("correctAnswers",player.getCorrectAnswers());
        scoreUpdate.put("wrongAnswers",player.getWrongAnswers());
        scoreUpdate.put("healthByUser",healthByUser);
        Integer teamScore=null;
        if ("TEAM".equals(match.getBattleMode())) {
            Optional<BattleTeamMember> teamMember=teamMemberRepository.findByMatchId(matchId).stream()
                    .filter(member -> member.getUserId().equals(userId))
                    .findFirst();
            if(teamMember.isPresent()) {
                Optional<BattleTeam> team=teamRepository.findByMatchIdAndTeamId(
                        matchId,teamMember.get().getTeamId());
                if(team.isPresent()) {
                    teamScore=team.get().getTotalScore();
                    scoreUpdate.put("teamId",team.get().getTeamId());
                    scoreUpdate.put("teamName",team.get().getTeamName());
                    scoreUpdate.put("teamScore",teamScore);
                }
            }
        }
        publish("match."+matchId+".event",
                Map.of("type","ANSWER_RESULT","matchId",matchId,"userId",userId,
                        "battleQuestionId",battleQuestionId,"questionOrder",question.getQuestionOrder(),
                        "isCorrect",isCorrect,"points",points));
        publish("match."+matchId+".scores", scoreUpdate);
        List<BattleMatchPlayer> activePlayers=matchPlayerRepository.findByMatchId(matchId).stream()
                .filter(matchPlayer -> BattleStatus.Player.ACTIVE.equals(matchPlayer.getPlayerStatus()))
                .toList();
        boolean everyoneAnswered = activePlayers.stream()
                .allMatch(matchPlayer -> matchPlayer.getUnansweredQuestions() != null
                        && matchPlayer.getUnansweredQuestions() == 0);
        advancePlayerQuestion(match,userId,currentIndex,
                now().plusNanos(ANSWER_TRANSITION_MILLIS*1_000_000L));
        if (everyoneAnswered && !isAiMatch(match)) {
            finalizeExpiredMatch(matchId);
        }
        matchRepository.save(match);
        matchRepository.flush();
        return new BattleAnswerResult(matchId,battleQuestionId,isCorrect,points,player.getScore(),
                player.getCorrectAnswers(),teamScore,humanHealth,opponentHealth);
    }

    private void synchronizePlayerAnswerStats(BattleMatchPlayer player,int points,boolean isCorrect) {
        Map<Long,BattleAnswer> answersByQuestion=new LinkedHashMap<>();
        answerRepository.findByMatchIdAndUserId(player.getMatchId(),player.getUserId())
                .forEach(answer->{
                    if(answer.getBattleQuestionId()!=null) {
                        answersByQuestion.put(answer.getBattleQuestionId(),answer);
                    }
                });
        int answerScore=0;
        int correctAnswers=0;
        int wrongAnswers=0;
        for(BattleAnswer answer:answersByQuestion.values()) {
            answerScore+=answer.getPointsAwarded()==null?0:answer.getPointsAwarded();
            if(Boolean.TRUE.equals(answer.getIsCorrect())) correctAnswers++;
            else if(Boolean.FALSE.equals(answer.getIsCorrect())) wrongAnswers++;
        }
        player.setScore(answerScore);
        player.setCorrectAnswers(correctAnswers);
        player.setWrongAnswers(wrongAnswers);
    }

    @Override @Transactional
    public void advanceTimedOutQuestion(Long matchId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())
                || match.getStartedAt()==null) return;
        OffsetDateTime currentTime=now();
        if(!currentTime.isBefore(matchDeadline(match))) {
            if(isAiMatch(match)) return;
            finalizeExpiredMatch(matchId);
            return;
        }
        int questionCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        if(questionCount<=0) return;
        long questionSeconds=Math.max(1L,(long)match.getDurationSeconds()/questionCount);
        List<BattleQuestion> questions=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        List<BattleMatchPlayer> activePlayers=matchPlayerRepository.findByMatchId(matchId).stream()
                .filter(player->BattleStatus.Player.ACTIVE.equals(player.getPlayerStatus())).toList();
        if(activePlayers.isEmpty()) return;
        for(BattleMatchPlayer player:activePlayers) {
            QuestionProgress progress=currentPlayerQuestionProgress(match,player.getUserId(),currentTime,questionSeconds);
            List<BattleQuestion> playerQuestions=questionsForPlayer(match,player.getUserId(),questions);
            if(progress.index()>=questionCount || progress.index()>=playerQuestions.size()
                    || currentTime.isBefore(progress.startedAt().plusSeconds(questionSeconds))) continue;
            OffsetDateTime questionDeadline=progress.startedAt().plusSeconds(questionSeconds);
            player.setUnansweredQuestions(Math.max(0,(player.getUnansweredQuestions()==null
                    ?questionCount:player.getUnansweredQuestions())-1));
            matchPlayerRepository.save(player);
            advancePlayerQuestion(match,player.getUserId(),progress.index(),currentTime);
        }
        if(!isAiMatch(match) && activePlayers.stream().allMatch(player->player.getUnansweredQuestions()!=null
                && player.getUnansweredQuestions()==0)) {
            finalizeExpiredMatch(matchId);
        }
    }

    private void advancePlayerQuestion(BattleMatch match,Long userId,int currentIndex,OffsetDateTime startedAt) {
        int nextIndex=currentIndex+1;
        setPlayerQuestionProgress(match,userId,nextIndex,startedAt);
        matchRepository.save(match);
        publish("match."+match.getMatchId()+".event",
                Map.of("type","QUESTION_CHANGED","matchId",match.getMatchId(),
                        "userId",userId,"currentQuestionIndex",nextIndex,
                        "playerFinished",match.getQuestionCount()!=null
                                && nextIndex>=match.getQuestionCount(),
                        "questionStartedAt",startedAt.toString(),
                        "questionDeadline",startedAt.plusSeconds(Math.max(1L,
                                (long)match.getDurationSeconds()/match.getQuestionCount())).toString()));
    }

    private void initializePlayerQuestionProgress(BattleMatch match,List<BattleRoomPlayer> players,
                                                 OffsetDateTime startedAt) {
        Map<String,Object> progress=new LinkedHashMap<>();
        for(BattleRoomPlayer player:players) {
            progress.put(String.valueOf(player.getUserId()),Map.of(
                    "index",0,"startedAt",startedAt.toString()));
        }
        Map<String,Object> config=matchConfigMap(match);
        config.put("playerQuestionProgress",progress);
        match.setMatchConfig(config);
    }

    private OffsetDateTime matchDeadline(BattleMatch match) {
        OffsetDateTime deadline=match.getStartedAt().plusSeconds(match.getDurationSeconds());
        if(isAiMatch(match)) return deadline;
        int transitionCount=Math.max(0,(match.getQuestionCount()==null?0:match.getQuestionCount())-1);
        long transitionMillis=transitionCount*ANSWER_TRANSITION_MILLIS;
        return deadline.plusNanos(transitionMillis*1_000_000L);
    }

    private QuestionProgress currentPlayerQuestionProgress(BattleMatch match,Long userId,
                                                            OffsetDateTime currentTime,long questionSeconds) {
        Map<String,Object> config=matchConfigMap(match);
        Object rawProgress=config.get("playerQuestionProgress");
        if(rawProgress instanceof Map<?,?> progressByUser) {
            Object raw=progressByUser.get(String.valueOf(userId));
            if(raw instanceof Map<?,?> progress
                    && progress.get("index") instanceof Number index
                    && progress.get("startedAt") instanceof String startedAt) {
                return new QuestionProgress(Math.max(0,index.intValue()),OffsetDateTime.parse(startedAt));
            }
        }
        return currentQuestionProgress(match,currentTime,questionSeconds);
    }

    private void setPlayerQuestionProgress(BattleMatch match,Long userId,int index,
                                           OffsetDateTime startedAt) {
        Map<String,Object> config=matchConfigMap(match);
        Map<String,Object> progressByUser=new LinkedHashMap<>();
        Object current= config.get("playerQuestionProgress");
        if(current instanceof Map<?,?> values) {
            values.forEach((key,value)->{
                if(key instanceof String name) progressByUser.put(name,value);
            });
        }
        progressByUser.put(String.valueOf(userId),Map.of("index",index,"startedAt",startedAt.toString()));
        config.put("playerQuestionProgress",progressByUser);
        match.setMatchConfig(config);
    }

    private List<BattleQuestion> questionsForPlayer(BattleMatch match,Long userId,
                                                    List<BattleQuestion> questions) {
        Object rawAssignments=matchConfigMap(match).get("playerQuestionIds");
        if(rawAssignments instanceof Map<?,?> assignments
                && assignments.get(String.valueOf(userId)) instanceof List<?> ids) {
            Map<Long,BattleQuestion> byId=new HashMap<>();
            questions.forEach(question->byId.put(question.getBattleQuestionId(),question));
            List<BattleQuestion> assigned=new ArrayList<>();
            for(Object rawId:ids) {
                if(rawId instanceof Number number) {
                    BattleQuestion question=byId.get(number.longValue());
                    if(question!=null) assigned.add(question);
                }
            }
            return assigned;
        }
        return questions;
    }

    private Map<String,Object> questionPayload(BattleQuestion question) {
        Map<String,Object> item=new LinkedHashMap<>();
        item.put("battleQuestionId",question.getBattleQuestionId());
        item.put("questionId",question.getQuestionId());
        item.put("questionOrder",question.getQuestionOrder());
        item.put("questionType",question.getQuestionType());
        item.put("prompt",readJson(question.getPromptSnapshot()));
        item.put("options",readJson(question.getOptionsSnapshot()));
        item.put("explanation",null);
        return item;
    }

    private Object lastAnswerPayload(List<BattleAnswer> matchAnswers,Long userId) {
        return matchAnswers.stream()
                .filter(answer->Objects.equals(answer.getUserId(),userId))
                .max(Comparator.comparing(BattleAnswer::getSubmittedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .<Object>map(answer->{
                    Map<String,Object> result=new LinkedHashMap<>();
                    result.put("battleQuestionId",answer.getBattleQuestionId());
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

    private QuestionProgress currentQuestionProgress(BattleMatch match,OffsetDateTime currentTime,
                                                     long questionSeconds) {
        Object config=readJson(match.getMatchConfig());
        if(config instanceof Map<?,?> values
                && values.get("currentQuestionIndex") instanceof Number index
                && values.get("questionStartedAt") instanceof String startedAt) {
            return new QuestionProgress(Math.max(0,index.intValue()),OffsetDateTime.parse(startedAt));
        }
        long elapsed=Math.max(0L,java.time.Duration.between(match.getStartedAt(),currentTime).getSeconds());
        int questionCount=Math.max(1,match.getQuestionCount()==null?1:match.getQuestionCount());
        int index=(int)Math.min(questionCount-1L,elapsed/questionSeconds);
        return new QuestionProgress(index,match.getStartedAt().plusSeconds((long)index*questionSeconds));
    }

    private void setQuestionProgress(BattleMatch match,int index,OffsetDateTime startedAt) {
        Map<String,Object> config=new LinkedHashMap<>();
        Object currentConfig=readJson(match.getMatchConfig());
        if(currentConfig instanceof Map<?,?> values) {
            values.forEach((key,value)->{
                if(key instanceof String name) config.put(name,value);
            });
        }
        config.put("currentQuestionIndex",index);
        config.put("questionStartedAt",startedAt.toString());
        match.setMatchConfig(config);
    }

    @Override @Transactional
    public BattleMatch finishMatch(Long userId,Long matchId) {
        BattleMatch match = matchRepository.findForUpdateByMatchId(matchId).orElseThrow();
        requireMatchMember(matchId,userId);
        if (isAiMatch(match)) {
            throw new ResponseStatusException(CONFLICT, "Trận AI được kết thúc tự động bởi hệ thống.");
        }
        if (!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return match;
        OffsetDateTime now=now();
        boolean expired=match.getStartedAt()!=null
                && !now.isBefore(matchDeadline(match));
        int questionCount=battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId).size();
        boolean everyoneCompleted=true;
        for(BattleMatchPlayer player:matchPlayerRepository.findByMatchId(matchId)){
            if(BattleStatus.Player.ACTIVE.equals(player.getPlayerStatus())
                    && player.getUnansweredQuestions()!=null
                    && player.getUnansweredQuestions()>0){
                everyoneCompleted=false;
                break;
            }
        }
        if(!expired && (!everyoneCompleted || questionCount<=0)){
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa thể kết thúc.");
        }
        match.setMatchStatus(BattleStatus.Match.FINISHED);
        match.setEndedAt(now());
        List<BattleMatchPlayer> players = matchPlayerRepository.findByMatchId(matchId);
        players.sort((a,b)->Integer.compare(b.getScore(),a.getScore()));
        int rank=1;
        for (BattleMatchPlayer p:players) {
            p.setRankPosition(rank++);
            if (BattleStatus.Player.ACTIVE.equals(p.getPlayerStatus())
                    || BattleStatus.Player.FINISHED.equals(p.getPlayerStatus())) {
                p.setPlayerStatus(BattleStatus.Player.FINISHED);
            }
            p.setFinishedAt(match.getEndedAt());
            matchPlayerRepository.save(p);
        }
        if ("1V1".equals(match.getBattleMode())) {
            List<BattleMatchPlayer> eligible=players.stream()
                    .filter(p -> BattleStatus.Player.FINISHED.equals(p.getPlayerStatus()))
                    .toList();
            if (eligible.size()>=2
                    && !eligible.get(0).getScore().equals(eligible.get(1).getScore())) {
                match.setWinnerUserId(eligible.get(0).getUserId());
            } else if (eligible.size()==1) {
                match.setWinnerUserId(eligible.get(0).getUserId());
            }
        }
        if ("TEAM".equals(match.getBattleMode())) {
            BattleTeam winner = teamRepository.findByMatchIdOrderByTeamNumberAsc(match.getMatchId()).stream()
                    .max(Comparator.comparing(BattleTeam::getTotalScore))
                    .orElse(null);
            if (winner != null) {
                List<BattleTeam> teams = teamRepository.findByMatchIdOrderByTeamNumberAsc(match.getMatchId());
                boolean tie = teams.size() == 2
                        && teams.get(0).getTotalScore().equals(teams.get(1).getTotalScore());
                if (!tie) match.setWinnerTeamId(winner.getTeamId());
            }
            List<BattleTeam> teams=teamRepository.findByMatchIdOrderByTeamNumberAsc(match.getMatchId());
            teams.sort((a,b)->{
                boolean firstWon=Objects.equals(a.getTeamId(),match.getWinnerTeamId());
                boolean secondWon=Objects.equals(b.getTeamId(),match.getWinnerTeamId());
                if(firstWon!=secondWon) return firstWon?-1:1;
                return Integer.compare(b.getTotalScore(),a.getTotalScore());
            });
            short teamRank=1;
            for(BattleTeam team:teams){
                team.setRankPosition(teamRank++);
                teamRepository.save(team);
            }
        }
        matchRepository.save(match);
        updateLeaderboards(match,players);
        boolean aiMatch = isAiMatch(match);
        if (match.getRoomId() != null) {
            roomRepository.findById(match.getRoomId()).ifPresent(room -> {
                room.setRoomStatus(BattleStatus.Room.FINISHED);
                room.setClosedAt(match.getEndedAt());
                roomRepository.save(room);
            });
        }
        rewardBattleWinners(match, players);
        publish("match."+matchId+".event",
                Map.of("type","MATCH_FINISHED","matchId",matchId,
                        "winnerUserId",match.getWinnerUserId() == null ? "" : match.getWinnerUserId(),
                        "winnerTeamId",match.getWinnerTeamId() == null ? "" : match.getWinnerTeamId(),
                        "endedAt",match.getEndedAt().toString()));
        return match;
    }

    @Override @Transactional(readOnly=true)
    public List<Map<String,Object>> getRoomPlayers(Long userId,Long roomId) {
        requireRoomMember(roomId,userId);
        Long hostUserId=roomRepository.findById(roomId).map(BattleRoom::getHostUserId).orElse(null);
        List<BattleRoomPlayer> roomPlayers=roomPlayerRepository.findByRoomIdAndLeftAtIsNull(roomId);
        Set<Long> userIds=new HashSet<>();
        roomPlayers.forEach(player->userIds.add(player.getUserId()));
        Map<Long,User> usersById=new HashMap<>();
        userRepository.findAllById(userIds).forEach(user->usersById.put(user.getUserId(),user));
        List<Map<String,Object>> players=new ArrayList<>();
        for(BattleRoomPlayer player:roomPlayers){
            User user=usersById.get(player.getUserId());
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("userId",player.getUserId());
            item.put("displayName",displayName(user,player.getUserId()));
            item.put("avatarUrl",DefaultAvatarSupport.resolveAvatarUrl(user==null?null:user.getAvatarUrl()));
            item.put("playerStatus",player.getPlayerStatus());
            item.put("ready","READY".equals(player.getPlayerStatus()));
            item.put("host",Objects.equals(hostUserId,player.getUserId()));
            item.put("joinedAt",player.getJoinedAt().toString());
            players.add(item);
        }
        return players;
    }

    @Override @Transactional(readOnly=true)
    public Object getLeaderboard(String battleMode,String periodType) {
        String mode=normalizeMode(battleMode);
        String period=periodType == null ? "ALL_TIME" : periodType.trim().toUpperCase();
        if (!Set.of("ALL_TIME","DAILY","WEEKLY","MONTHLY").contains(period)) {
            throw new ResponseStatusException(BAD_REQUEST,"Period leaderboard không hợp lệ.");
        }
        LocalDate today=LocalDate.now(BUSINESS_ZONE);
        LocalDate periodStart=switch(period){
            case "DAILY" -> today;
            case "WEEKLY" -> today.minusDays(today.getDayOfWeek().getValue()-1L);
            case "MONTHLY" -> today.withDayOfMonth(1);
            default -> null;
        };
        List<BattleLeaderboard> ranking="ALL_TIME".equals(period)
                ?leaderboardRepository.findRanking(mode,period)
                :leaderboardRepository.findRankingForPeriod(mode,period,periodStart);
        return leaderboardPayload(ranking);
    }

    @Override @Transactional(readOnly=true)
    public Map<String,Object> getPlayerOverview(Long userId) {
        List<BattleLeaderboard> summaryRows=new ArrayList<>();
        leaderboardRepository.findByUserIdAndBattleModeAndPeriodType(userId,"1V1","ALL_TIME")
                .ifPresent(summaryRows::add);
        leaderboardRepository.findByUserIdAndBattleModeAndPeriodType(userId,"TEAM","ALL_TIME")
                .ifPresent(summaryRows::add);

        long matchesPlayed=summaryRows.stream().mapToLong(row->row.getMatchesPlayed()).sum();
        long wins=summaryRows.stream().mapToLong(row->row.getWins()).sum();
        long losses=summaryRows.stream().mapToLong(row->row.getLosses()).sum();
        long draws=summaryRows.stream().mapToLong(row->row.getDraws()).sum();
        long totalScore=summaryRows.stream().mapToLong(row->row.getTotalScore()).sum();
        List<BattleLeaderboard> oneVsOneRanking=leaderboardRepository.findRanking("1V1","ALL_TIME");
        List<BattleLeaderboard> teamRanking=leaderboardRepository.findRanking("TEAM","ALL_TIME");
        Integer rank1v1=rankOf(oneVsOneRanking,userId);
        Integer rankTeam=rankOf(teamRanking,userId);

        List<BattleMatchPlayer> userMatchPlayers=matchPlayerRepository.findByUserId(userId);
        Set<Long> matchIds=new HashSet<>();
        userMatchPlayers.forEach(player->matchIds.add(player.getMatchId()));
        Map<Long,BattleMatch> matchesById=new HashMap<>();
        matchRepository.findAllById(matchIds).forEach(match->matchesById.put(match.getMatchId(),match));
        List<BattleMatchPlayer> recentPlayers=userMatchPlayers.stream()
                .filter(player->{
                    BattleMatch match=matchesById.get(player.getMatchId());
                    return match!=null && BattleStatus.Match.FINISHED.equals(match.getMatchStatus());
                })
                .sorted(Comparator.comparing(
                        (BattleMatchPlayer player)->matchesById.get(player.getMatchId()).getEndedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(5).toList();

        Set<Long> recentMatchIds=new LinkedHashSet<>();
        recentPlayers.forEach(player->recentMatchIds.add(player.getMatchId()));
        Map<Long,List<BattleMatchPlayer>> playersByMatch=new HashMap<>();
        Set<Long> relatedUserIds=new HashSet<>();
        relatedUserIds.add(userId);
        if(!recentMatchIds.isEmpty()) {
            matchPlayerRepository.findByMatchIdIn(recentMatchIds).forEach(player->{
                playersByMatch.computeIfAbsent(player.getMatchId(),key->new ArrayList<>()).add(player);
                relatedUserIds.add(player.getUserId());
            });
        }
        Map<Long,User> usersById=new HashMap<>();
        userRepository.findAllById(relatedUserIds)
                .forEach(user->usersById.put(user.getUserId(),user));

        List<Map<String,Object>> recentBattles=new ArrayList<>();
        for(BattleMatchPlayer player:recentPlayers) {
            BattleMatch match=matchesById.get(player.getMatchId());
            BattleAiParticipant ai=aiParticipantRepository.findByMatchId(match.getMatchId()).orElse(null);
            String result;
            String opponentName;
            if(ai!=null) {
                Map<String,Object> aiResult=aiBattleService.getAiMatchResult(userId,match.getMatchId());
                result=String.valueOf(aiResult.get("result"));
                opponentName=ai.getAiName();
            } else if("TEAM".equals(match.getBattleMode())) {
                List<BattleTeamMember> members=teamMemberRepository.findByMatchId(match.getMatchId());
                BattleTeamMember ownTeam=members.stream()
                        .filter(member->member.getUserId().equals(userId)).findFirst().orElse(null);
                List<BattleTeam> teams=teamRepository.findByMatchIdOrderByTeamNumberAsc(match.getMatchId());
                BattleTeam opposingTeam=teams.stream()
                        .filter(team->ownTeam==null || !team.getTeamId().equals(ownTeam.getTeamId()))
                        .findFirst().orElse(null);
                opponentName=opposingTeam==null?"Đội đối thủ":
                        (opposingTeam.getTeamName()==null?"Đội đối thủ":opposingTeam.getTeamName());
                result=match.getWinnerTeamId()==null || ownTeam==null?"DRAW":
                        match.getWinnerTeamId().equals(ownTeam.getTeamId())?"WIN":"LOSE";
            } else {
                List<BattleMatchPlayer> participants=playersByMatch.getOrDefault(match.getMatchId(),List.of());
                BattleMatchPlayer opponent=participants.stream()
                        .filter(other->!other.getUserId().equals(userId)).findFirst().orElse(null);
                opponentName=opponent==null?"Đối thủ":
                        displayName(usersById.get(opponent.getUserId()),opponent.getUserId());
                result=match.getWinnerUserId()==null?"DRAW":
                        match.getWinnerUserId().equals(userId)?"WIN":"LOSE";
            }
            String jlptLevel=ai==null?configuredJlptLevel(match.getMatchConfig()):ai.getJlptLevel();
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("matchId",match.getMatchId());
            row.put("gameType",ai==null?match.getBattleMode():"AI");
            row.put("battleMode",match.getBattleMode());
            row.put("jlptLevel",jlptLevel);
            row.put("opponentName",opponentName);
            row.put("result",result);
            row.put("score",player.getScore());
            row.put("playedAt",match.getEndedAt()==null?"":match.getEndedAt().toString());
            row.put("durationSeconds",match.getStartedAt()==null || match.getEndedAt()==null?0:
                    Math.max(0,(int)java.time.Duration.between(match.getStartedAt(),match.getEndedAt()).getSeconds()));
            row.put("difficulty",ai==null?"":ai.getDifficulty());
            recentBattles.add(row);
        }

        Map<String,Object> statistics=new LinkedHashMap<>();
        statistics.put("matchesPlayed",matchesPlayed);
        statistics.put("wins",wins);
        statistics.put("losses",losses);
        statistics.put("draws",draws);
        statistics.put("totalScore",totalScore);
        statistics.put("winRate",matchesPlayed==0?0:Math.round(wins*10000.0/matchesPlayed)/100.0);
        statistics.put("rank1v1",rank1v1);
        statistics.put("rankTeam",rankTeam);
        statistics.put("rankedModes","PvP");

        Map<String,Object> overview=new LinkedHashMap<>();
        overview.put("statistics",statistics);
        overview.put("recentBattles",recentBattles);
        overview.put("leaderboardPreview",leaderboardPayload(oneVsOneRanking.stream().limit(5).toList()));
        return overview;
    }

    private List<Map<String,Object>> leaderboardPayload(List<BattleLeaderboard> rows) {
        Set<Long> userIds=new HashSet<>();
        rows.forEach(row->userIds.add(row.getUserId()));
        Map<Long,User> usersById=new HashMap<>();
        userRepository.findAllById(userIds).forEach(user->usersById.put(user.getUserId(),user));
        List<Map<String,Object>> payload=new ArrayList<>();
        for(int index=0;index<rows.size();index++) {
            BattleLeaderboard row=rows.get(index);
            User user=usersById.get(row.getUserId());
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("rank",index+1);
            item.put("userId",row.getUserId());
            item.put("username",user==null?"":user.getUsername()==null?"":user.getUsername());
            item.put("displayName",displayName(user,row.getUserId()));
            item.put("avatarUrl",DefaultAvatarSupport.resolveAvatarUrl(user==null?null:user.getAvatarUrl()));
            item.put("battleMode",row.getBattleMode());
            item.put("periodType",row.getPeriodType());
            item.put("matchesPlayed",row.getMatchesPlayed());
            item.put("wins",row.getWins());
            item.put("losses",row.getLosses());
            item.put("draws",row.getDraws());
            item.put("totalScore",row.getTotalScore());
            item.put("totalCorrectAnswers",row.getTotalCorrectAnswers());
            item.put("winRate",row.getMatchesPlayed()==0?0:
                    Math.round(row.getWins()*10000.0/row.getMatchesPlayed())/100.0);
            payload.add(item);
        }
        return payload;
    }

    private Integer rankOf(List<BattleLeaderboard> rows,Long userId) {
        for(int index=0;index<rows.size();index++) {
            if(rows.get(index).getUserId().equals(userId)) return index+1;
        }
        return null;
    }

    private String displayName(User user,Long userId) {
        if(user!=null) {
            if(user.getUsername()!=null && !user.getUsername().isBlank()) return user.getUsername();
            if(user.getFullName()!=null && !user.getFullName().isBlank()) return user.getFullName();
        }
        return "Người chơi #"+userId;
    }

    private String configuredJlptLevel(Object matchConfig) {
        Object config=readJson(matchConfig);
        if(config instanceof Map<?,?> map) {
            Object level=map.get("jlptLevel");
            if(level!=null && !String.valueOf(level).isBlank()) return String.valueOf(level);
        }
        return "—";
    }

    @Override @Transactional
    public void markPlayerConnected(Long matchId,Long userId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
        matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).ifPresent(player->{
            if(BattleStatus.Player.DISCONNECTED.equals(player.getPlayerStatus())){
                player.setPlayerStatus(BattleStatus.Player.ACTIVE);
                player.setFinishedAt(null);
                matchPlayerRepository.save(player);
            }
        });
    }

    @Override @Transactional
    public void markPlayerDisconnected(Long matchId,Long userId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
        matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).ifPresent(player->{
            if(!BattleStatus.Player.ACTIVE.equals(player.getPlayerStatus())) return;
            player.setPlayerStatus(BattleStatus.Player.DISCONNECTED);
            player.setFinishedAt(now());
            matchPlayerRepository.save(player);
        });
    }

    @Override @Transactional
    public void forfeitDisconnectedPlayer(Long matchId,Long userId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
        BattleMatchPlayer player=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).orElse(null);
        if(player==null || !BattleStatus.Player.DISCONNECTED.equals(player.getPlayerStatus())) return;
        player.setPlayerStatus(BattleStatus.Player.FORFEIT);
        player.setFinishedAt(now());
        matchPlayerRepository.save(player);
        finalizeIfForfeitDecidesMatch(match,userId);
    }

    private void finalizeIfForfeitDecidesMatch(BattleMatch match,Long forfeitingUserId) {
        if("1V1".equals(match.getBattleMode())) {
            finalizeExpiredMatch(match.getMatchId());
            return;
        }
        if(!"TEAM".equals(match.getBattleMode())) return;
        List<BattleTeamMember> members=teamMemberRepository.findByMatchId(match.getMatchId());
        BattleTeamMember forfeitingMember=members.stream()
                .filter(member->member.getUserId().equals(forfeitingUserId))
                .findFirst().orElse(null);
        if(forfeitingMember==null) return;
        Map<Long,String> statuses=new HashMap<>();
        matchPlayerRepository.findByMatchId(match.getMatchId()).forEach(player->
                statuses.put(player.getUserId(),player.getPlayerStatus()));
        boolean entireTeamForfeited=members.stream()
                .filter(member->member.getTeamId().equals(forfeitingMember.getTeamId()))
                .allMatch(member->BattleStatus.Player.FORFEIT.equals(statuses.get(member.getUserId())));
        boolean anotherTeamRemains=members.stream()
                .anyMatch(member->!member.getTeamId().equals(forfeitingMember.getTeamId())
                        && !BattleStatus.Player.FORFEIT.equals(statuses.get(member.getUserId())));
        if(entireTeamForfeited && anotherTeamRemains) {
            finalizeExpiredMatch(match.getMatchId());
        }
    }

    private Long forfeitWinnerTeamId(Long matchId,List<BattleMatchPlayer> players) {
        List<BattleTeamMember> members=teamMemberRepository.findByMatchId(matchId);
        Map<Long,String> statuses=new HashMap<>();
        players.forEach(player->statuses.put(player.getUserId(),player.getPlayerStatus()));
        Set<Long> forfeitedTeams=new HashSet<>();
        Set<Long> remainingTeams=new HashSet<>();
        for(BattleTeamMember member:members) {
            if(BattleStatus.Player.FORFEIT.equals(statuses.get(member.getUserId()))) {
                forfeitedTeams.add(member.getTeamId());
            } else {
                remainingTeams.add(member.getTeamId());
            }
        }
        if(forfeitedTeams.size()==1 && remainingTeams.size()==1) {
            return remainingTeams.iterator().next();
        }
        return null;
    }

    @Override @Transactional(readOnly=true)
    public Object getMatchResult(Long userId,Long matchId) {
        requireMatchMember(matchId,userId);
        BattleMatch match=matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        if(BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) {
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa kết thúc.");
        }
        List<BattleMatchPlayer> players=matchPlayerRepository.findByMatchId(matchId);
        players.sort((a,b)->Integer.compare(b.getScore(),a.getScore()));
        Set<Long> userIds=new HashSet<>();
        players.forEach(player->userIds.add(player.getUserId()));
        Map<Long,User> usersById=new HashMap<>();
        userRepository.findAllById(userIds).forEach(user->usersById.put(user.getUserId(),user));
        List<Map<String,Object>> playerResults=new ArrayList<>();
        Map<Long,BattleTeamMember> membersByUser = new HashMap<>();
        Map<Long,BattleTeam> teamsById = new HashMap<>();
        for (BattleTeamMember member : teamMemberRepository.findByMatchId(matchId)) {
            membersByUser.put(member.getUserId(), member);
        }
        for (BattleTeam team : teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId)) {
            teamsById.put(team.getTeamId(), team);
        }
        for(BattleMatchPlayer player:players){
            Map<String,Object> playerResult=new LinkedHashMap<>();
            playerResult.put("userId",player.getUserId());
            playerResult.put("displayName",displayName(usersById.get(player.getUserId()),player.getUserId()));
            playerResult.put("score",player.getScore());
            playerResult.put("correctAnswers",player.getCorrectAnswers());
            playerResult.put("wrongAnswers",player.getWrongAnswers());
            int answeredQuestions=(player.getCorrectAnswers()==null?0:player.getCorrectAnswers())
                    +(player.getWrongAnswers()==null?0:player.getWrongAnswers());
            int questionCount=match.getQuestionCount()==null?0:match.getQuestionCount();
            playerResult.put("unansweredQuestions",Math.max(0,questionCount-answeredQuestions));
            playerResult.put("rankPosition",player.getRankPosition()==null?0:player.getRankPosition());
            playerResult.put("playerStatus",player.getPlayerStatus());
            BattleTeamMember member=membersByUser.get(player.getUserId());
            BattleTeam team=member==null?null:teamsById.get(member.getTeamId());
            if(team!=null){
                playerResult.put("teamId",team.getTeamId());
                playerResult.put("teamName",team.getTeamName());
            }
            playerResults.add(playerResult);
        }
        List<Map<String,Object>> teamResults=new ArrayList<>();
        if("TEAM".equals(match.getBattleMode())){
            for(BattleTeam team:teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId)){
                teamResults.add(Map.of("teamId",team.getTeamId(),"teamNumber",team.getTeamNumber(),
                        "teamName",team.getTeamName()==null?"":team.getTeamName(),
                        "totalScore",team.getTotalScore(),
                        "rankPosition",team.getRankPosition()==null?0:team.getRankPosition()));
            }
        }
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("matchId",matchId);
        result.put("matchStatus",match.getMatchStatus());
        result.put("battleMode",match.getBattleMode());
        result.put("questionCount",match.getQuestionCount()==null?0:match.getQuestionCount());
        result.put("durationSeconds",match.getDurationSeconds()==null?0:match.getDurationSeconds());
        result.put("actualDurationSeconds",match.getStartedAt()==null||match.getEndedAt()==null?0:
                Math.max(0,(int)java.time.Duration.between(match.getStartedAt(),match.getEndedAt()).getSeconds()));
        result.put("winnerUserId",match.getWinnerUserId()==null?"":match.getWinnerUserId());
        result.put("winnerTeamId",match.getWinnerTeamId()==null?"":match.getWinnerTeamId());
        result.put("startedAt",match.getStartedAt()==null?"":match.getStartedAt().toString());
        result.put("endedAt",match.getEndedAt()==null?"":match.getEndedAt().toString());
        result.put("players",playerResults);
        result.put("teams",teamResults);
        return result;
    }

    @Override @Transactional
    public void finalizeExpiredMatch(Long matchId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElse(null);
        if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
        match.setMatchStatus("FINISHED");
        match.setEndedAt(now());
        List<BattleMatchPlayer> players=matchPlayerRepository.findByMatchId(matchId);
        players.sort((a,b)->Integer.compare(b.getScore(),a.getScore()));
        int rank=1;
        for(BattleMatchPlayer player:players){
            if(BattleStatus.Player.ACTIVE.equals(player.getPlayerStatus())) {
                player.setPlayerStatus(BattleStatus.Player.FINISHED);
            }
            player.setRankPosition(rank++);
            player.setFinishedAt(match.getEndedAt());
            matchPlayerRepository.save(player);
        }
        if("1V1".equals(match.getBattleMode())){
            List<BattleMatchPlayer> eligible=players.stream()
                    .filter(p->BattleStatus.Player.FINISHED.equals(p.getPlayerStatus()))
                    .toList();
            if(eligible.size()>=2
                    && !eligible.get(0).getScore().equals(eligible.get(1).getScore())){
                match.setWinnerUserId(eligible.get(0).getUserId());
            }else if(eligible.size()==1){
                match.setWinnerUserId(eligible.get(0).getUserId());
            }
        }
        if("TEAM".equals(match.getBattleMode())){
            List<BattleTeam> teams=teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId);
            Long forfeitWinnerId=forfeitWinnerTeamId(matchId,players);
            if(forfeitWinnerId!=null) {
                match.setWinnerTeamId(forfeitWinnerId);
            } else if(teams.size()==2 && !teams.get(0).getTotalScore().equals(teams.get(1).getTotalScore())){
                BattleTeam winner=teams.get(0).getTotalScore()>teams.get(1).getTotalScore()
                        ?teams.get(0):teams.get(1);
                match.setWinnerTeamId(winner.getTeamId());
            }
            teams.sort((a,b)->{
                boolean firstWon=Objects.equals(a.getTeamId(),match.getWinnerTeamId());
                boolean secondWon=Objects.equals(b.getTeamId(),match.getWinnerTeamId());
                if(firstWon!=secondWon) return firstWon?-1:1;
                return Integer.compare(b.getTotalScore(),a.getTotalScore());
            });
            short teamRank=1;
            for(BattleTeam team:teams){
                team.setRankPosition(teamRank++);
                teamRepository.save(team);
            }
        }
        matchRepository.save(match);
        if (match.getRoomId() != null) {
            roomRepository.findById(match.getRoomId()).ifPresent(room -> {
                room.setRoomStatus(BattleStatus.Room.FINISHED);
                room.setClosedAt(match.getEndedAt());
                roomRepository.save(room);
            });
        }
        updateLeaderboards(match,players);
        rewardBattleWinners(match, players);
        publish("match."+matchId+".event",
                Map.of("type","MATCH_FINISHED","matchId",matchId,
                        "winnerUserId",match.getWinnerUserId()==null?"":match.getWinnerUserId(),
                        "winnerTeamId",match.getWinnerTeamId()==null?"":match.getWinnerTeamId(),
                        "endedAt",match.getEndedAt().toString()));
    }

    private void assignTeams(BattleMatch match,List<BattleRoomPlayer> players) {
        BattleTeam team1=teamRepository.save(BattleTeam.builder().matchId(match.getMatchId()).teamNumber((short)1)
                .teamName("Team 1").totalScore(0).createdAt(now()).build());
        BattleTeam team2=teamRepository.save(BattleTeam.builder().matchId(match.getMatchId()).teamNumber((short)2)
                .teamName("Team 2").totalScore(0).createdAt(now()).build());
        int i=0;
        for(BattleRoomPlayer p:players){
            BattleTeam team=i++%2==0?team1:team2;
            teamMemberRepository.save(BattleTeamMember.builder().matchId(match.getMatchId())
                    .teamId(team.getTeamId()).userId(p.getUserId()).joinedAt(now()).build());
        }
    }

    private void rewardBattleWinners(BattleMatch match, List<BattleMatchPlayer> players) {
        if (isAiMatch(match)) {
            return;
        }
        Set<Long> winningUserIds = new HashSet<>();
        if ("1V1".equals(match.getBattleMode()) && match.getWinnerUserId() != null) {
            winningUserIds.add(match.getWinnerUserId());
        } else if ("TEAM".equals(match.getBattleMode()) && match.getWinnerTeamId() != null) {
            teamMemberRepository.findByMatchId(match.getMatchId()).stream()
                    .filter(member -> match.getWinnerTeamId().equals(member.getTeamId()))
                    .map(BattleTeamMember::getUserId)
                    .forEach(winningUserIds::add);
        }
        for (BattleMatchPlayer player : players) {
            if (winningUserIds.contains(player.getUserId())
                    && BattleStatus.Player.FINISHED.equals(player.getPlayerStatus())) {
                coinService.processVerifiedRewardByActivity(
                        player.getUserId(), "BATTLE", "BATTLE_WIN",
                        match.getMatchId() + ":" + player.getUserId(),
                        java.math.BigDecimal.valueOf(player.getScore()));
            }
        }
    }

    private void createQuestionSnapshots(BattleMatch match,List<BattleRoomPlayer> players) {
        String level=configuredJlptLevel(match.getMatchConfig());
        List<Question> questions = questionRepository.findByStatusOrderByIdAsc("ACTIVE").stream()
                .filter(q -> q.getParentId() == null)
                .filter(q -> !"PASSAGE".equalsIgnoreCase(q.getQuestionType()))
                .filter(q -> q.getContent() != null && !q.getContent().isBlank())
                .filter(q -> q.getJlptLevel()!=null && level.equalsIgnoreCase(q.getJlptLevel()))
                .filter(q -> {
                    List<QuestionOption> options = optionRepository.findByQuestionIdOrderByLabelAsc(q.getId());
                    List<QuestionOption> usableOptions = options.stream()
                            .filter(option -> option.getLabel() != null && !option.getLabel().isBlank()
                                    && option.getOptionText() != null && !option.getOptionText().isBlank())
                            .toList();
                    return usableOptions.size() >= 2 && usableOptions.stream()
                            .anyMatch(option -> Boolean.TRUE.equals(option.getIsCorrect()));
                })
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        Collections.shuffle(questions,new SecureRandom());
        if (questions.isEmpty()) {
            throw new ResponseStatusException(CONFLICT,
                    "Không có câu hỏi trắc nghiệm hợp lệ ở cấp "+level+". Vui lòng liên hệ quản lý nội dung.");
        }
        int configuredCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        boolean teamMatch="TEAM".equals(match.getBattleMode());
        int playerCount=teamMatch?players.size():1;
        int questionCount=Math.min(configuredCount,questions.size()/Math.max(1,playerCount));
        if(questionCount<=0) {
            throw new ResponseStatusException(CONFLICT,
                    "Không đủ câu hỏi riêng cùng cấp "+level+" cho tất cả người chơi trong Team Battle.");
        }
        match.setQuestionCount(questionCount);
        Map<String,Object> assignments=new LinkedHashMap<>();
        long snapshotId=1L;
        int nextCandidate=0;
        List<Long> sharedQuestionIds=new ArrayList<>();
        if(!teamMatch) {
            for(int index=0;index<questionCount;index++) {
                sharedQuestionIds.add(snapshotId++);
            }
        }
        for(BattleRoomPlayer player:players) {
            List<Long> assignedIds=new ArrayList<>();
            for(int index=0;index<questionCount;index++) {
                Question source=teamMatch?questions.get(nextCandidate++):questions.get(index);
                List<QuestionOption> options=optionRepository.findByQuestionIdOrderByLabelAsc(source.getId())
                        .stream()
                        .filter(option->option.getLabel()!=null && !option.getLabel().isBlank()
                        && option.getOptionText()!=null && !option.getOptionText().isBlank())
                        .toList();
                List<Map<String,Object>> safeOptions=new ArrayList<>();
                String correctLabel=null;
                for(QuestionOption option:options) {
                    safeOptions.add(Map.of("label",option.getLabel(),"text",option.getOptionText()));
                    if(Boolean.TRUE.equals(option.getIsCorrect())) correctLabel=option.getLabel();
                }
                long id=teamMatch?snapshotId++:sharedQuestionIds.get(index);
                assignedIds.add(id);
                battleQuestionRepository.save(BattleQuestion.builder()
                        .matchId(match.getMatchId()).battleQuestionId(id).questionId(source.getId())
                        .questionOrder(index+1).questionType(source.getQuestionType())
                        .promptSnapshot(Map.of("content",source.getContent()))
                        .optionsSnapshot(safeOptions)
                        .correctAnswerSnapshot(Map.of("label",correctLabel))
                        .explanationSnapshot(source.getExplanation()).points(1).createdAt(now()).build());
            }
            assignments.put(String.valueOf(player.getUserId()),assignedIds);
        }
        Map<String,Object> config=matchConfigMap(match);
        config.put("playerQuestionIds",assignments);
        match.setMatchConfig(config);
    }

    private boolean hasAnswerOption(Object optionsSnapshot, String answerLabel) {
        if (answerLabel == null || answerLabel.isBlank()) {
            return false;
        }
        Object options = readJson(optionsSnapshot);
        if (!(options instanceof List<?> optionList)) {
            return false;
        }
        return optionList.stream().anyMatch(option -> option instanceof Map<?, ?> map
                && answerLabel.equalsIgnoreCase(String.valueOf(map.get("label"))));
    }

    private void updateTeamScore(BattleMatch match,BattleMatchPlayer player) {
        if (!"TEAM".equals(match.getBattleMode())) return;
        for(BattleTeamMember member:teamMemberRepository.findByMatchId(match.getMatchId())){
            if(member.getUserId().equals(player.getUserId())){
                BattleTeam team=teamRepository.findByMatchIdAndTeamId(
                        match.getMatchId(), member.getTeamId()).orElse(null);
                if(team!=null){
                    int total=0;
                    for(BattleTeamMember tm:teamMemberRepository.findByMatchId(match.getMatchId())){
                        if(tm.getTeamId().equals(team.getTeamId())){
                            BattleMatchPlayer mp=matchPlayerRepository
                                    .findByMatchIdAndUserId(match.getMatchId(),tm.getUserId()).orElse(null);
                            if(mp!=null) total+=mp.getScore();
                        }
                    }
                    team.setTotalScore(total);
                    teamRepository.save(team);
                }
                break;
            }
        }
    }

    private void updateLeaderboards(BattleMatch match,List<BattleMatchPlayer> players) {
        if(isAiMatch(match)) return;
        LocalDate today=LocalDate.now(BUSINESS_ZONE);
        for(BattleMatchPlayer p:players){
            List<LeaderboardPeriod> periods=List.of(
                    new LeaderboardPeriod("ALL_TIME",null,null),
                    new LeaderboardPeriod("DAILY",today,today),
                    new LeaderboardPeriod("WEEKLY",today.minusDays(today.getDayOfWeek().getValue()-1L),
                            today.plusDays(7L-today.getDayOfWeek().getValue())),
                    new LeaderboardPeriod("MONTHLY",today.withDayOfMonth(1),
                            today.withDayOfMonth(today.lengthOfMonth()))
            );
            for(LeaderboardPeriod period:periods){
            BattleLeaderboard row=period.periodStart==null
                    ? leaderboardRepository.findByUserIdAndBattleModeAndPeriodType(
                            p.getUserId(),match.getBattleMode(),period.periodType)
                            .orElseGet(() -> BattleLeaderboard.builder().userId(p.getUserId())
                                    .battleMode(match.getBattleMode()).periodType(period.periodType)
                                    .matchesPlayed(0).wins(0).losses(0).draws(0)
                                    .totalScore(0L).totalCorrectAnswers(0L).updatedAt(now()).build())
                    : leaderboardRepository.findByUserIdAndBattleModeAndPeriodTypeAndPeriodStart(
                            p.getUserId(),match.getBattleMode(),period.periodType,period.periodStart)
                            .orElseGet(() -> BattleLeaderboard.builder().userId(p.getUserId())
                                    .battleMode(match.getBattleMode()).periodType(period.periodType)
                                    .periodStart(period.periodStart).periodEnd(period.periodEnd)
                                    .matchesPlayed(0).wins(0).losses(0).draws(0)
                                    .totalScore(0L).totalCorrectAnswers(0L).updatedAt(now()).build());
            row.setMatchesPlayed(row.getMatchesPlayed()+1);
            row.setTotalScore(row.getTotalScore()+p.getScore());
            row.setTotalCorrectAnswers(row.getTotalCorrectAnswers()+p.getCorrectAnswers());
            if(match.getWinnerUserId()!=null){
                if(match.getWinnerUserId().equals(p.getUserId()))row.setWins(row.getWins()+1);else row.setLosses(row.getLosses()+1);
            }else if(match.getWinnerTeamId()!=null && "TEAM".equals(match.getBattleMode())){
                BattleTeamMember member=teamMemberRepository.findByMatchId(match.getMatchId()).stream()
                        .filter(tm->tm.getUserId().equals(p.getUserId())).findFirst().orElse(null);
                if(member!=null){
                    if(member.getTeamId().equals(match.getWinnerTeamId()))row.setWins(row.getWins()+1);
                    else row.setLosses(row.getLosses()+1);
                }else row.setDraws(row.getDraws()+1);
            }else row.setDraws(row.getDraws()+1);
            row.setUpdatedAt(now());
            leaderboardRepository.save(row);
            }
        }
    }

    private void requireRoomMember(Long roomId,Long userId){
        if(roomPlayerRepository.findByRoomIdAndUserId(roomId,userId).isEmpty()
                || roomPlayerRepository.findByRoomIdAndUserId(roomId,userId).get().getLeftAt()!=null){
            throw new ResponseStatusException(FORBIDDEN,"Bạn không thuộc phòng này.");
        }
    }
    private void requireMatchMember(Long matchId,Long userId){
        if(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).isEmpty()){
            throw new ResponseStatusException(FORBIDDEN,"Bạn không thuộc trận này.");
        }
    }
    private void validateUser(Long userId){
        if(userId==null) throw new ResponseStatusException(UNAUTHORIZED,"Bạn cần đăng nhập.");
    }
    private String normalizeMode(String battleMode){
        String mode=battleMode==null?"":battleMode.trim().toUpperCase();
        if(!Set.of("1V1","TEAM").contains(mode)) throw new ResponseStatusException(BAD_REQUEST,"Battle mode không hợp lệ.");
        return mode;
    }
    private boolean isMatchmakingRoom(BattleRoom room) {
        Object settings = readJson(room.getSettings());
        return settings instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("matchmaking"));
    }
    private boolean isAiMatch(BattleMatch match){
        if(match==null||match.getMatchConfig()==null) return false;
        Object mode=readJson(match.getMatchConfig());
        return mode instanceof Map<?,?> map && "AI".equals(String.valueOf(map.get("mode")));
    }
    private Integer numberValue(Map<String,Object> values,String key) {
        Object value=values==null?null:values.get(key);
        return value instanceof Number number?number.intValue():null;
    }
    private String randomCode(){
        String chars="ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom random=new SecureRandom();StringBuilder sb=new StringBuilder();
        for(int i=0;i<6;i++)sb.append(chars.charAt(random.nextInt(chars.length())));
        return sb.toString();
    }
    private OffsetDateTime now(){return OffsetDateTime.now(ZoneOffset.UTC);}
    private Object readJson(Object value){
        if (!(value instanceof String json)) {
            return value;
        }
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Invalid Battle JSON payload.", exception);
        }
    }
    private void publish(String channel,Object payload){
        String destination="/topic/battle/"+channel;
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

    private record LeaderboardPeriod(String periodType, LocalDate periodStart, LocalDate periodEnd) {}
    private record QuestionProgress(int index,OffsetDateTime startedAt) {}
}
