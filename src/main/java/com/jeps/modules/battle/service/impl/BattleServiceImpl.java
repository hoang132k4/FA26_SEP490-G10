package com.jeps.modules.battle.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.jeps.common.util.DefaultAvatarSupport;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.dto.BattleAnswerResult;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.battle.service.BattleService;
import com.jeps.modules.battle.service.BattleStatus;
import com.jeps.modules.battle.service.AiBattleService;
import com.jeps.modules.battle.service.BattleRoundState;
import com.jeps.modules.battle.domain.engine.BattleEngine;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.battle.service.BattleQuestionSelector;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.hibernate.Session;
import org.springframework.data.domain.PageRequest;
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
    private final BattleAiAnswerRepository aiAnswerRepository;
    private final AiBattleService aiBattleService;
    private final QuestionRepository questionRepository;
    private final QuestionOptionRepository optionRepository;
    private final UserRepository userRepository;
    private final CoinService coinService;
    private final ObjectMapper objectMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final EntityManager entityManager;
    private volatile Boolean postgresDatabase;

    @Override
    @Transactional
    public BattleRoom createRoom(Long userId, String battleMode, int maxPlayers,
                                 String jlptLevel) {
        validateUser(userId);
        String mode = normalizeMode(battleMode);
        String level=normalizeJlptLevel(jlptLevel);
        if (mode.equals("1V1") && maxPlayers != 2) maxPlayers = 2;
        if (mode.equals("TEAM") && (maxPlayers < 2 || maxPlayers > 8)) {
            throw new ResponseStatusException(BAD_REQUEST, "Team Battle cần tối thiểu 2 và tối đa 8 người.");
        }
        String code;
        do { code = randomCode(); } while (roomRepository.existsByRoomCode(code));
        OffsetDateTime now = now();
        BattleRoom room = BattleRoom.builder()
                .roomCode(code).hostUserId(userId).battleMode(mode).roomStatus(BattleStatus.Room.WAITING)
                .maxPlayers(maxPlayers).isPrivate(true).settings(Map.of("jlptLevel",level))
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
    public BattleRoom findMatch(Long userId, String battleMode, int maxPlayers,
                                String jlptLevel) {
        validateUser(userId);
        String mode = normalizeMode(battleMode);
        String level=normalizeJlptLevel(jlptLevel);
        if (mode.equals("1V1")) {
            maxPlayers = 2;
        } else if (maxPlayers < 2 || maxPlayers > 8 || maxPlayers % 2 != 0) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Ghép trận Team cần sức chứa chẵn từ 2 đến 8 người.");
        }

        roomRepository.lockMatchmakingQueue();
        List<BattleRoom> pending = new ArrayList<>();
        for (BattleRoomPlayer membership : roomPlayerRepository.findByUserIdAndLeftAtIsNull(userId)) {
            BattleRoom room = roomRepository.findById(membership.getRoomId()).orElse(null);
            if (room == null) continue;
            if (BattleStatus.Room.IN_PROGRESS.equals(room.getRoomStatus())) {
                if (resumeOrCloseMatch(room, userId)) return room;
            } else if (BattleStatus.Room.WAITING.equals(room.getRoomStatus())) {
                pending.add(room);
            }
        }
        BattleRoom sameQueue = null;
        for (BattleRoom room : pending) {
            entityManager.refresh(room, LockModeType.PESSIMISTIC_WRITE);
            if (!BattleStatus.Room.WAITING.equals(room.getRoomStatus())) {
                if (BattleStatus.Room.IN_PROGRESS.equals(room.getRoomStatus())) return room;
                continue;
            }
            Long id = room.getRoomId();
            var member = activeMember(id, userId);
            if (member.isEmpty()) continue;
            if (sameQueue == null && isMatchmakingRoom(room) && mode.equals(room.getBattleMode())
                    && Objects.equals(maxPlayers, room.getMaxPlayers()) && level.equals(roomJlptLevel(room))) {
                heartbeat(room, member.get(), now());
                sameQueue = room;
                continue;
            }
            if (!isMatchmakingRoom(room) && roomPlayerRepository.findByRoomIdAndLeftAtIsNull(id).size() > 1) {
                throw new ResponseStatusException(CONFLICT,
                        "Bạn đang ở trong một phòng chờ khác. Hãy rời phòng trước khi tìm trận.");
            }
            leaveRoom(userId, id);
        }
        if (sameQueue != null) return sameQueue;

        List<BattleRoom> waitingRooms = roomRepository
                .findWaitingPublicRoomsForMatchmaking(
                        BattleStatus.Room.WAITING, mode, maxPlayers, level);
        for (BattleRoom room : waitingRooms) {
            if (!isMatchmakingRoom(room) || !Objects.equals(room.getMaxPlayers(), maxPlayers)) continue;
            List<BattleRoomPlayer> players = roomPlayerRepository.findByRoomIdAndLeftAtIsNull(room.getRoomId());
            OffsetDateTime cutoff = now().minusSeconds(90);
            for (var it = players.iterator(); it.hasNext();) {
                BattleRoomPlayer waiting = it.next();
                OffsetDateTime lastSeen = waiting.getReadyAt() != null ? waiting.getReadyAt() : waiting.getJoinedAt();
                if (lastSeen != null && lastSeen.isBefore(cutoff)) {
                    leaveRoom(waiting.getUserId(), room.getRoomId());
                    it.remove();
                }
            }
            if (players.isEmpty() || players.size() >= maxPlayers) continue;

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
                .settings(Map.of("matchmaking", true,"jlptLevel",level))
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

    private boolean resumeOrCloseMatch(BattleRoom room, Long userId) {
        BattleMatch match = matchRepository.findFirstByRoomIdAndMatchStatusOrderByCreatedAtDesc(
                room.getRoomId(), BattleStatus.Match.IN_PROGRESS).orElse(null);
        OffsetDateTime time = now();
        if (match != null) {
            var player = matchPlayerRepository.findByMatchIdAndUserId(match.getMatchId(), userId);
            if (player.isEmpty() || BattleStatus.Player.FORFEIT.equals(player.get().getPlayerStatus())) return false;
            if (!expiredForMatchmaking(match, time)) return true;
            // Refresh bypasses the persistence context's earlier snapshot. Lock match before room.
            entityManager.refresh(match, LockModeType.PESSIMISTIC_WRITE);
            if (!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return false;
            if (!expiredForMatchmaking(match, time)) return true;
            match.setMatchStatus(BattleStatus.Match.ABORTED);
            match.setEndedAt(time);
        }
        entityManager.refresh(room, LockModeType.PESSIMISTIC_WRITE);
        if (BattleStatus.Room.IN_PROGRESS.equals(room.getRoomStatus())) {
            room.setRoomStatus(BattleStatus.Room.FINISHED);
            room.setClosedAt(time);
        }
        return false;
    }

    private boolean expiredForMatchmaking(BattleMatch match, OffsetDateTime time) {
        OffsetDateTime start = match.getStartedAt() != null ? match.getStartedAt() : match.getCreatedAt();
        return start != null && start.isBefore(time.minusMinutes(30));
    }

    private Optional<BattleRoomPlayer> activeMember(Long roomId, Long userId) {
        return roomPlayerRepository.findByRoomIdAndUserId(roomId, userId).filter(p -> p.getLeftAt() == null);
    }

    // In a WAITING matchmaking room only, readyAt also records the last queue heartbeat.
    private boolean heartbeatDue(BattleRoomPlayer player, OffsetDateTime time) {
        return player.getReadyAt() == null || player.getReadyAt().isBefore(time.minusSeconds(20));
    }

    private void heartbeat(BattleRoom room, BattleRoomPlayer player, OffsetDateTime time) {
        if (!heartbeatDue(player, time)) return;
        // Replace in place: the participant order determines team assignment.
        List<BattleRoomPlayer> participants = new ArrayList<>(room.getParticipantsData());
        int index = participants.indexOf(player);
        if (index < 0) return;
        participants.set(index, BattleRoomPlayer.builder()
                .roomId(player.getRoomId()).userId(player.getUserId()).playerStatus(player.getPlayerStatus())
                .joinedAt(player.getJoinedAt()).readyAt(time).leftAt(player.getLeftAt()).build());
        room.setParticipantsData(participants);
        roomRepository.save(room);
    }

    @Override @Transactional
    public Map<String,Object> getRoomState(Long userId, Long roomId) {
        BattleRoom room = getRoom(userId, roomId);
        if (BattleStatus.Room.WAITING.equals(room.getRoomStatus()) && isMatchmakingRoom(room)
                && activeMember(roomId, userId).filter(p -> heartbeatDue(p, now())).isPresent()) {
            entityManager.refresh(room, LockModeType.PESSIMISTIC_WRITE);
            if (BattleStatus.Room.WAITING.equals(room.getRoomStatus()) && isMatchmakingRoom(room)) {
                activeMember(roomId, userId).ifPresent(player -> heartbeat(room, player, now()));
            }
        }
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
        BattleMatch match=findMatchForUpdate(matchId)
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        entityManager.refresh(match);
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
                .questionCount(10).durationSeconds(300)
                .matchConfig(Map.of("jlptLevel",roomJlptLevel(room),"knockoutOnly",true))
                .createdAt(now).build();
        BattleMatch saved = matchRepository.save(match);
        createQuestionSnapshots(saved, players);
        List<BattleMatchPlayer> matchPlayers=new ArrayList<>();
        for (BattleRoomPlayer p : players) {
            matchPlayers.add(BattleMatchPlayer.builder()
                    .matchId(saved.getMatchId()).userId(p.getUserId()).score(0)
                    .correctAnswers(0).wrongAnswers(0).unansweredQuestions(saved.getQuestionCount())
                    .playerStatus(BattleStatus.Player.ACTIVE).joinedAt(now).build());
        }
        matchPlayerRepository.saveAll(matchPlayers);
        if ("TEAM".equals(saved.getBattleMode())) assignTeams(saved,players);
        OffsetDateTime startedAt=now();
        BattleRoundState.initialize(saved);
        saved.setMatchStatus(BattleStatus.Match.IN_PROGRESS);
        saved.setStartedAt(startedAt);
        room.setRoomStatus(BattleStatus.Room.IN_PROGRESS);
        room.setStartedAt(startedAt);
        roomRepository.save(room);
        publish("room."+roomId+".event",
                Map.of("type","MATCH_STARTED","roomId",roomId,"matchId",saved.getMatchId(),
                        "startedAt",saved.getStartedAt().toString(),
                        "deadline",saved.getStartedAt().plusSeconds(saved.getDurationSeconds()).toString()));
        publish("match."+saved.getMatchId()+".event",
                Map.of("type","QUESTION_STARTED","matchId",saved.getMatchId(),
                        "currentQuestionIndex",0,
                        "questionStartedAt",saved.getStartedAt().toString(),
                        "questionDeadline",matchDeadline(saved).toString(),
                        "stateVersion",BattleRoundState.stateVersion(saved)));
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
        List<BattleQuestion> questions=new ArrayList<>(
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId));
        List<BattleAnswer> matchAnswers=answerRepository.findByMatchId(matchId);
        List<BattleMatchPlayer> matchPlayers=matchPlayerRepository.findByMatchId(matchId);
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
                    Map.entry("stateVersion",BattleRoundState.stateVersion(match)),
                    Map.entry("matchDeadline",match.getStartedAt()==null?"":
                            matchDeadline(match).toString()),
                    Map.entry("matchRemainingMs",0L));
        }
        if(match.getStartedAt()==null){
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa có thời gian bắt đầu.");
        }
        boolean knockoutOnly=isKnockoutOnly(match);
        OffsetDateTime matchDeadline=matchDeadline(match);
        long matchRemainingMs=knockoutOnly?Long.MAX_VALUE:
                Math.max(0L,java.time.Duration.between(now,matchDeadline).toMillis());
        int questionCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        if(questionCount<=0){
            throw new ResponseStatusException(CONFLICT,"Trận đấu không có câu hỏi.");
        }
        if(questions.isEmpty()){
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa có câu hỏi.");
        }
        List<BattleQuestion> playerQuestions=questionsForPlayer(match,userId,questions);
        int currentIndex=currentQuestionIndexForPlayer(match,userId,questions,matchAnswers);
        OffsetDateTime questionStartedAt=questionStartedAtForPlayer(
                match,userId,questionsForPlayer(match,userId,questions),matchAnswers,currentIndex);
        boolean playerFinished=currentIndex>=questionCount || currentIndex>=playerQuestions.size();
        BattleQuestion current=playerFinished?null:playerQuestions.get(currentIndex);
        Map<String,Object> item=playerFinished?Map.of():questionPayload(current);
        Map<String,Object> state=new LinkedHashMap<>();
        state.put("matchId",matchId);
        state.put("matchStatus",match.getMatchStatus());
        state.put("battleMode",match.getBattleMode());
        state.put("jlptLevel",configuredJlptLevel(match.getMatchConfig()));
        state.put("knockoutOnly",knockoutOnly);
        state.put("questionCount",questionCount);
        state.put("durationSeconds",match.getDurationSeconds());
        state.put("currentQuestionIndex",currentIndex);
        state.put("stateVersion",BattleRoundState.stateVersion(match));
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
        state.put("questionDeadline",playerFinished||knockoutOnly?"":matchDeadline.toString());
        state.put("questionStartsInMs",playerFinished?0L:Math.max(0L,
                java.time.Duration.between(now,questionStartedAt).toMillis()));
        state.put("questionRemainingMs",matchRemainingMs);
        state.put("matchRemainingMs",matchRemainingMs);
        state.put("lastAnswer",lastAnswerPayload(matchAnswers,userId));
        state.put("scores",getMatchScores(matchId,match,now,matchAnswers,questions));
        state.put("matchDeadline",knockoutOnly?"":matchDeadline.toString());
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
                matchId,match,matchPlayers,matchAnswers,questions);
        Map<Long,BattleEngine.ScoreSummary> summariesByUser=new HashMap<>();
        for(BattleMatchPlayer player:matchPlayers) {
            summariesByUser.put(player.getUserId(),summarizePlayerAnswers(
                    match,player.getUserId(),matchAnswers,questions));
        }
        Map<Long,Integer> teamScoresById=new HashMap<>();
        for(BattleTeamMember member:teamMemberRepository.findByMatchId(matchId)) {
            BattleEngine.ScoreSummary summary=summariesByUser.get(member.getUserId());
            if(summary!=null) {
                teamScoresById.merge(member.getTeamId(),summary.score(),Integer::sum);
            }
        }
        Set<Long> userIds=new HashSet<>();
        matchPlayers.forEach(player->userIds.add(player.getUserId()));
        Map<Long,User> usersById=new HashMap<>();
        userRepository.findAllById(userIds).forEach(user->usersById.put(user.getUserId(),user));
        List<Map<String,Object>> scores = new ArrayList<>();
        for (BattleMatchPlayer player : matchPlayers) {
            BattleEngine.ScoreSummary summary=summariesByUser.get(player.getUserId());
            Map<String,Object> score = new LinkedHashMap<>();
            score.put("userId", player.getUserId());
            score.put("displayName",displayName(usersById.get(player.getUserId()),player.getUserId()));
            score.put("score",summary.score());
            score.put("correctAnswers",summary.correctAnswers());
            score.put("wrongAnswers",summary.wrongAnswers());
            score.put("playerStatus", player.getPlayerStatus());
            score.put("health",pvpHealthByUser.getOrDefault(player.getUserId(),BattleEngine.MAX_HEALTH));
            List<BattleQuestion> playerQuestions=questionsForPlayer(
                    match,player.getUserId(),questions);
            int playerQuestionIndex=currentQuestionIndexForPlayer(
                    match,player.getUserId(),questions,matchAnswers);
            score.put("currentQuestionIndex",playerQuestionIndex);
            boolean answeredCurrent=playerQuestionIndex<playerQuestions.size()
                    && answeredQuestionIdsByUser.getOrDefault(player.getUserId(),Set.of())
                    .contains(playerQuestions.get(playerQuestionIndex).getBattleQuestionId());
            score.put("answeredCurrentQuestion",answeredCurrent);
            score.put("playerFinished",match!=null && (playerQuestionIndex>=playerQuestions.size()
                    || match.getQuestionCount()!=null
                    && playerQuestionIndex>=match.getQuestionCount()));
            BattleTeamMember member = membersByUser.get(player.getUserId());
            BattleTeam team = member == null ? null : teamsById.get(member.getTeamId());
            if (team != null) {
                score.put("teamId", team.getTeamId());
                score.put("teamName", team.getTeamName());
                score.put("teamScore", teamScoresById.getOrDefault(team.getTeamId(),0));
            }
            scores.add(score);
        }
        return scores;
    }

    private BattleEngine.ScoreSummary summarizePlayerAnswers(
            BattleMatch match,Long userId,List<BattleAnswer> answers,
            List<BattleQuestion> questions) {
        List<BattleQuestion> assigned=questionsForPlayer(match,userId,questions);
        Set<Long> assignedIds=assigned.stream().map(BattleQuestion::getBattleQuestionId)
                .collect(java.util.stream.Collectors.toSet());
        List<BattleEngine.AnswerRecord> records=new ArrayList<>();
        for(BattleAnswer answer:answers) {
            if(answer==null || answer.getUserId()==null) {
                throw new IllegalStateException("Battle answer history has no player identity.");
            }
            if(!Objects.equals(answer.getUserId(),userId)) continue;
            if(!assignedIds.contains(answer.getBattleQuestionId())) {
                throw new IllegalStateException(
                        "Battle answer history contains a question outside the player's assignment.");
            }
            records.add(new BattleEngine.AnswerRecord(answer.getBattleQuestionId(),
                    answer.getIsCorrect(),answer.getPointsAwarded()));
        }
        return BattleEngine.summarizeAnswers(records,assigned.size());
    }

    private void warnScoreMismatch(Long matchId,Long userId,Integer storedScore,int derivedScore) {
        int stored=storedScore==null?0:storedScore;
        if(stored!=derivedScore) {
            log.warn("Reconciled Battle score from answer history: matchId={}, userId={}, storedScore={}, derivedScore={}",
                    matchId,userId,stored,derivedScore);
        }
    }

    private Map<Long,Integer> calculatePvpHealth(Long matchId,BattleMatch match,
                                                 List<BattleMatchPlayer> players,
                                                 List<BattleAnswer> answers,
                                                 List<BattleQuestion> questions) {
        Map<Long,Long> teamByUser=new HashMap<>();
        if("TEAM".equals(match.getBattleMode())) {
            teamMemberRepository.findByMatchId(matchId)
                    .forEach(member->teamByUser.put(member.getUserId(),member.getTeamId()));
        }
        List<BattleEngine.PvpPlayer> combatPlayers=players.stream()
                .map(player->new BattleEngine.PvpPlayer(
                        player.getUserId(),teamByUser.get(player.getUserId())))
                .toList();
        Map<Long,Set<Long>> assignedByUser=new HashMap<>();
        for(BattleMatchPlayer player:players) {
            assignedByUser.put(player.getUserId(),questionsForPlayer(
                    match,player.getUserId(),questions).stream()
                    .map(BattleQuestion::getBattleQuestionId)
                    .collect(java.util.stream.Collectors.toSet()));
        }
        List<BattleEngine.CorrectAnswer> correctAnswers=new ArrayList<>();
        for(BattleAnswer answer:answers) {
            Set<Long> assigned=assignedByUser.get(answer.getUserId());
            if(assigned==null || !assigned.contains(answer.getBattleQuestionId())
                    || answer.getIsCorrect()==null) {
                throw new IllegalStateException(
                        "Battle combat history contains an invalid player answer.");
            }
            if(Boolean.TRUE.equals(answer.getIsCorrect())) {
                correctAnswers.add(new BattleEngine.CorrectAnswer(
                        answer.getUserId(),answer.getBattleQuestionId()));
            }
        }
        return BattleEngine.calculatePvpHealth(combatPlayers,correctAnswers);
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
        return submitAnswer(userId,matchId,battleQuestionId,answerLabel,responseTimeMs,null);
    }

    @Override @Transactional
    public BattleAnswerResult submitAnswer(Long userId,Long matchId,Long battleQuestionId,
                                           String answerLabel,Integer responseTimeMs,
                                           String requestId) {
        String normalizedRequestId=requestId==null?null:requestId.trim();
        if(normalizedRequestId!=null
                &&(normalizedRequestId.isEmpty()||normalizedRequestId.length()>128)) {
            throw new ResponseStatusException(BAD_REQUEST,"Mã yêu cầu trả lời không hợp lệ.");
        }
        BattleMatch match = findMatchForUpdate(matchId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy trận."));
        entityManager.refresh(match);
        BattleMatchPlayer player = matchPlayerRepository.findByMatchIdAndUserId(matchId,userId)
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "Bạn không thuộc trận này."));
        Optional<BattleAnswer> existingAnswer=answerRepository
                .findByMatchIdAndBattleQuestionIdAndUserId(matchId,battleQuestionId,userId);
        if(existingAnswer.isPresent()) {
            Object storedRequestId=existingAnswer.get().getAnswerSnapshot()==null?null:
                    existingAnswer.get().getAnswerSnapshot().get("requestId");
            if(normalizedRequestId!=null && storedRequestId!=null
                    &&normalizedRequestId.equals(String.valueOf(storedRequestId))) {
                Object savedLabel=existingAnswer.get().getAnswerSnapshot()==null?null:
                        existingAnswer.get().getAnswerSnapshot().get("label");
                if(!Objects.equals(savedLabel,answerLabel)) {
                    throw new ResponseStatusException(CONFLICT,
                            "Mã yêu cầu đã được sử dụng với nội dung đáp án khác.");
                }
                return answerResultFromSnapshot(existingAnswer.get(),matchId,battleQuestionId);
            }
            throw new ResponseStatusException(CONFLICT,"Câu hỏi đã được trả lời.");
        }
        if (!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) {
            throw new ResponseStatusException(CONFLICT,"Trận đấu đã kết thúc.");
        }
        boolean reconnecting=BattleStatus.Player.DISCONNECTED.equals(player.getPlayerStatus());
        if (!BattleStatus.Player.ACTIVE.equals(player.getPlayerStatus()) && !reconnecting) {
            throw new ResponseStatusException(CONFLICT, "Người chơi không còn hoạt động trong trận.");
        }
        OffsetDateTime submittedAt = now();
        if (!isKnockoutOnly(match) && !submittedAt.isBefore(matchDeadline(match))) {
            throw new ResponseStatusException(CONFLICT,"Đã hết thời gian trả lời.");
        }
        BattleQuestion question = battleQuestionRepository.findByMatchIdAndBattleQuestionId(
                        matchId, battleQuestionId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Không tìm thấy câu hỏi."));
        if (!question.getMatchId().equals(matchId)) throw new ResponseStatusException(BAD_REQUEST,"Câu hỏi không thuộc trận.");
        int questionCount=match.getQuestionCount()==null||match.getQuestionCount()<=0
                ?1:match.getQuestionCount();
        List<BattleQuestion> questions=new ArrayList<>(
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId));
        List<BattleQuestion> playerQuestions=questionsForPlayer(match,userId,questions);
        List<BattleAnswer> matchAnswers=answerRepository.findByMatchId(matchId);
        int currentIndex=currentQuestionIndexForPlayer(match,userId,questions,matchAnswers);
        OffsetDateTime questionStartedAt=questionStartedAtForPlayer(
                match,userId,playerQuestions,matchAnswers,currentIndex);
        if(currentIndex>=questionCount || currentIndex>=playerQuestions.size()
                || !Objects.equals(playerQuestions.get(currentIndex).getBattleQuestionId(),battleQuestionId)){
            Long expectedQuestionId=currentIndex<playerQuestions.size()
                    ?playerQuestions.get(currentIndex).getBattleQuestionId():null;
            log.warn("Rejected out-of-sequence Battle answer: matchId={}, userId={}, submittedQuestionId={}, expectedQuestionId={}, currentIndex={}",
                    matchId,userId,battleQuestionId,expectedQuestionId,currentIndex);
            throw new ResponseStatusException(CONFLICT,"Câu hỏi không phải câu hiện tại.");
        }
        if(submittedAt.isBefore(questionStartedAt)) {
            throw new ResponseStatusException(CONFLICT,"Câu hỏi chưa bắt đầu.");
        }
        long serverResponseTimeMs=Math.max(0L,
                java.time.Duration.between(questionStartedAt,submittedAt).toMillis());
        if (!hasAnswerOption(question.getOptionsSnapshot(), answerLabel)) {
            throw new ResponseStatusException(BAD_REQUEST, "Đáp án không hợp lệ.");
        }
        Object correct = readJson(question.getCorrectAnswerSnapshot());
        String correctLabel = correct instanceof Map<?,?> map
                ? String.valueOf(map.get("label"))
                : String.valueOf(correct);
        BattleEngine.AnswerOutcome answerOutcome=BattleEngine.resolveAnswer(
                answerLabel,correctLabel,question.getPoints());
        boolean isCorrect=answerOutcome.correct();
        int points=answerOutcome.pointsAwarded();
        Map<String,Object> answerSnapshot=new LinkedHashMap<>();
        answerSnapshot.put("label",answerLabel==null?"":answerLabel);
        if(normalizedRequestId!=null) answerSnapshot.put("requestId",normalizedRequestId);
        BattleAnswer savedAnswer=answerRepository.save(BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(battleQuestionId).userId(userId)
                .answerSnapshot(answerSnapshot)
                .isCorrect(isCorrect).pointsAwarded(points).responseTimeMs((int)Math.min(Integer.MAX_VALUE,serverResponseTimeMs))
                .submittedAt(submittedAt).build(),match);
        player=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId)
                .orElseThrow(() -> new IllegalStateException("Battle player disappeared after answer write."));
        if(reconnecting) {
            player.setPlayerStatus(BattleStatus.Player.ACTIVE);
            player.setFinishedAt(null);
        }
        List<BattleAnswer> currentMatchAnswers=answerRepository.findByMatchId(matchId);
        BattleEngine.ScoreSummary playerSummary=summarizePlayerAnswers(
                match,userId,currentMatchAnswers,questions);
        warnScoreMismatch(matchId,userId,player.getScore(),playerSummary.score());
        player.setScore(playerSummary.score());
        player.setCorrectAnswers(playerSummary.correctAnswers());
        player.setWrongAnswers(playerSummary.wrongAnswers());
        player.setUnansweredQuestions(playerSummary.unansweredQuestions());
        matchPlayerRepository.saveAnswerStats(player);
        List<BattleMatchPlayer> playersInMatch=matchPlayerRepository.findByMatchId(matchId);
        Integer teamScore=updateTeamScore(
                match,player,playersInMatch,currentMatchAnswers,questions);
        boolean aiMatch=isAiMatch(match);
        Integer humanHealth=null;
        Integer opponentHealth=null;
        Map<Long,Integer> healthByUser=new HashMap<>();
        if(!aiMatch) {
            healthByUser=calculatePvpHealth(
                    matchId,match,playersInMatch,currentMatchAnswers,questions);
            humanHealth=healthByUser.get(userId);
            Long opponentUserId=findPvpOpponentUserId(matchId,match,userId,playersInMatch);
            opponentHealth=opponentUserId==null?null:healthByUser.get(opponentUserId);
        }
        boolean knockedOut=!aiMatch && healthByUser.values().stream().anyMatch(health->health<=0);
        if(!knockedOut && isKnockoutOnly(match)
                && currentQuestionIndexForPlayer(match,userId,questions,currentMatchAnswers)
                >=playerQuestions.size()) {
            List<BattleQuestion> addedQuestions=appendRandomQuestionBatch(
                    match,playersInMatch,questions);
            questions.addAll(addedQuestions);
            matchRepository.saveAndFlush(match);
            for(BattleMatchPlayer matchPlayer:playersInMatch) {
                BattleEngine.ScoreSummary updatedSummary=summarizePlayerAnswers(
                        match,matchPlayer.getUserId(),currentMatchAnswers,questions);
                matchPlayer.setScore(updatedSummary.score());
                matchPlayer.setCorrectAnswers(updatedSummary.correctAnswers());
                matchPlayer.setWrongAnswers(updatedSummary.wrongAnswers());
                matchPlayer.setUnansweredQuestions(updatedSummary.unansweredQuestions());
                matchPlayerRepository.saveAnswerStats(matchPlayer);
                if(Objects.equals(matchPlayer.getUserId(),userId)) {
                    playerSummary=updatedSummary;
                    player=matchPlayer;
                }
            }
        }
        Map<String,Object> scoreUpdate = new LinkedHashMap<>();
        scoreUpdate.put("type","SCORE_UPDATE");
        scoreUpdate.put("matchId",matchId);
        scoreUpdate.put("userId",userId);
        scoreUpdate.put("score",player.getScore());
        scoreUpdate.put("correctAnswers",player.getCorrectAnswers());
        scoreUpdate.put("wrongAnswers",player.getWrongAnswers());
        scoreUpdate.put("unansweredQuestions",player.getUnansweredQuestions());
        scoreUpdate.put("healthByUser",healthByUser);
        scoreUpdate.put("battleQuestionId",battleQuestionId);
        scoreUpdate.put("questionOrder",question.getQuestionOrder());
        int nextIndex=currentQuestionIndexForPlayer(
                match,userId,questions,currentMatchAnswers);
        scoreUpdate.put("currentQuestionIndex",nextIndex);
        String answerEventId=matchId+":answer:"+userId+":"+battleQuestionId+":"+savedAnswer.getId();
        scoreUpdate.put("eventId",answerEventId);
        if ("TEAM".equals(match.getBattleMode())) {
            Optional<BattleTeamMember> teamMember=teamMemberRepository.findByMatchId(matchId).stream()
                    .filter(member -> member.getUserId().equals(userId))
                    .findFirst();
            if(teamMember.isPresent()) {
                Optional<BattleTeam> team=teamRepository.findByMatchIdAndTeamId(
                        matchId,teamMember.get().getTeamId());
                if(team.isPresent()) {
                    teamScore=teamScore==null?0:teamScore;
                    scoreUpdate.put("teamId",team.get().getTeamId());
                    scoreUpdate.put("teamName",team.get().getTeamName());
                    scoreUpdate.put("teamScore",teamScore);
                }
            }
        }
        long answerStateVersion=BattleRoundState.incrementVersion(match);
        matchRepository.saveAndFlush(match);
        publish("match."+matchId+".event",
                Map.of("type","ANSWER_RESULT","eventId",answerEventId,
                        "matchId",matchId,"userId",userId,
                        "battleQuestionId",battleQuestionId,"questionOrder",question.getQuestionOrder(),
                        "isCorrect",isCorrect,"points",points,
                        "currentQuestionIndex",nextIndex,
                        "stateVersion",answerStateVersion));
        scoreUpdate.put("stateVersion",answerStateVersion);
        publish("match."+matchId+".scores", scoreUpdate);
        boolean everyoneCompleted=playersInMatch.stream()
                .filter(p->BattleStatus.Player.ACTIVE.equals(p.getPlayerStatus()))
                .allMatch(p->summarizePlayerAnswers(
                        match,p.getUserId(),currentMatchAnswers,questions)
                        .unansweredQuestions()==0);
        if((knockedOut || !isKnockoutOnly(match) && everyoneCompleted) && !aiMatch) {
            matchRepository.flush();
            finishMatch(userId,matchId);
        }
        if(aiMatch) {
            aiBattleService.finalizeIfRequired(matchId);
        }
        if("TEAM".equals(match.getBattleMode())) {
            teamScore=teamMemberRepository.findByMatchId(matchId).stream()
                    .filter(member->Objects.equals(member.getUserId(),userId))
                    .findFirst()
                    .flatMap(member->teamRepository.findByMatchIdAndTeamId(
                            matchId,member.getTeamId()))
                    .map(BattleTeam::getTotalScore)
                    .orElse(teamScore);
        }
        player=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).orElse(player);
        BattleAnswerResult result=new BattleAnswerResult(
                matchId,battleQuestionId,isCorrect,points,playerSummary.score(),
                playerSummary.correctAnswers(),teamScore,humanHealth,opponentHealth,
                BattleRoundState.stateVersion(match));
        if(normalizedRequestId!=null) {
            answerSnapshot.put("requestResult",answerResultSnapshot(result));
            savedAnswer.setAnswerSnapshot(answerSnapshot);
            answerRepository.save(savedAnswer,match);
        }
        return result;
    }

    private Map<String,Object> answerResultSnapshot(BattleAnswerResult result) {
        Map<String,Object> snapshot=new LinkedHashMap<>();
        snapshot.put("isCorrect",result.isCorrect());
        snapshot.put("points",result.points());
        snapshot.put("score",result.score());
        snapshot.put("correctAnswers",result.correctAnswers());
        snapshot.put("teamScore",result.teamScore());
        snapshot.put("humanHealth",result.humanHealth());
        snapshot.put("aiHealth",result.aiHealth());
        snapshot.put("stateVersion",result.stateVersion());
        return snapshot;
    }

    private BattleAnswerResult answerResultFromSnapshot(
            BattleAnswer answer,Long matchId,Long questionId) {
        Map<String,Object> answerSnapshot=answer.getAnswerSnapshot();
        Object rawResult=answerSnapshot==null?null:answerSnapshot.get("requestResult");
        if(!(rawResult instanceof Map<?,?> values)
                || !(values.get("isCorrect") instanceof Boolean correct)
                || !(values.get("points") instanceof Number points)
                || !(values.get("score") instanceof Number score)
                || !(values.get("correctAnswers") instanceof Number correctAnswers)
                || !(values.get("stateVersion") instanceof Number stateVersion)) {
            throw new ResponseStatusException(CONFLICT,
                    "Không thể khôi phục kết quả gốc của yêu cầu trả lời này.");
        }
        return new BattleAnswerResult(matchId,questionId,correct,points.intValue(),
                score.intValue(),correctAnswers.intValue(),nullableInteger(values.get("teamScore")),
                nullableInteger(values.get("humanHealth")),nullableInteger(values.get("aiHealth")),
                stateVersion.longValue());
    }

    private Integer nullableInteger(Object value) {
        return value instanceof Number number?number.intValue():null;
    }

    @Override
    public boolean isMatchTimedOut(BattleMatch match) {
        return match!=null && BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())
                && !isKnockoutOnly(match)
                && isMatchTimedOut(match.getStartedAt(),match.getDurationSeconds());
    }

    @Override
    public boolean isMatchTimedOut(OffsetDateTime startedAt,Integer durationSeconds) {
        return startedAt!=null && durationSeconds!=null
                && !now().isBefore(startedAt.plusSeconds(durationSeconds));
    }

    @Override @Transactional
    public void finalizeTimedOutMatch(Long matchId) {
        BattleMatch match=findMatchForUpdate(matchId).orElse(null);
        if(match==null) return;
        entityManager.refresh(match);
        if(!isMatchTimedOut(match)) return;
        if(isAiMatch(match)) {
            aiBattleService.finalizeIfRequired(matchId);
            return;
        }
        finalizeExpiredMatch(matchId);
    }

    private OffsetDateTime matchDeadline(BattleMatch match) {
        return match.getStartedAt().plusSeconds(match.getDurationSeconds());
    }

    private int currentQuestionIndexForPlayer(BattleMatch match,Long userId,
                                              List<BattleQuestion> questions,
                                              List<BattleAnswer> answers) {
        int questionCount=match.getQuestionCount()==null?questions.size():match.getQuestionCount();
        int index=currentQuestionIndex(questionsForPlayer(match,userId,questions),userId,answers);
        return Math.max(0,Math.min(questionCount,index));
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

    private List<BattleQuestion> questionsForPlayer(BattleMatch match,Long userId,
                                                    List<BattleQuestion> questions) {
        return questionsForPlayer(match,String.valueOf(userId),questions);
    }

    private List<BattleQuestion> questionsForPlayer(BattleMatch match,String playerKey,
                                                    List<BattleQuestion> questions) {
        Object rawAssignments=matchConfigMap(match).get("playerQuestionIds");
        if(rawAssignments==null && !"TEAM".equals(match.getBattleMode())
                && !isAiMatch(match)) {
            int expectedCount=match.getQuestionCount()==null
                    ?questions.size():match.getQuestionCount();
            if(questions.size()!=expectedCount) {
                throw new ResponseStatusException(CONFLICT,
                        "Số câu hỏi trong bản chụp không khớp với cấu hình trận đấu.");
            }
            return questions;
        }
        if(!(rawAssignments instanceof Map<?,?> assignments)
                || !(assignments.get(playerKey) instanceof List<?> ids)) {
            throw new ResponseStatusException(CONFLICT,
                    "Không thể xác định danh sách câu hỏi được giao cho người chơi.");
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
                        "Danh sách câu hỏi được giao không hợp lệ.");
            }
            assigned.add(question);
        }
        int expectedCount=match.getQuestionCount()==null?assigned.size():match.getQuestionCount();
        if(assigned.size()!=expectedCount) {
            throw new ResponseStatusException(CONFLICT,
                    "Số câu hỏi được giao không khớp với cấu hình trận đấu.");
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

    private int currentQuestionIndex(List<BattleQuestion> playerQuestions,Long userId,
                                     List<BattleAnswer> answers) {
        Set<Long> answeredQuestionIds=new HashSet<>();
        for(BattleAnswer answer:answers) {
            if(Objects.equals(answer.getUserId(),userId) && answer.getBattleQuestionId()!=null) {
                answeredQuestionIds.add(answer.getBattleQuestionId());
            }
        }
        List<Long> stableQuestionIds=playerQuestions.stream()
                .map(BattleQuestion::getBattleQuestionId)
                .filter(Objects::nonNull)
                .toList();
        return BattleEngine.resolveQuestionProgress(
                stableQuestionIds,answeredQuestionIds).index();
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

    @Override @Transactional
    public BattleMatch finishMatch(Long userId,Long matchId) {
        BattleMatch match = findMatchForUpdate(matchId).orElseThrow();
        entityManager.refresh(match);
        requireMatchMember(matchId,userId);
        if (isAiMatch(match)) {
            throw new ResponseStatusException(CONFLICT, "Trận AI được kết thúc tự động bởi hệ thống.");
        }
        if (!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return match;
        OffsetDateTime now=now();
        boolean knockoutOnly=isKnockoutOnly(match);
        boolean expired=!knockoutOnly && match.getStartedAt()!=null
                && !now.isBefore(matchDeadline(match));
        List<BattleQuestion> questions=
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        int questionCount=questions.size();
        List<BattleAnswer> matchAnswers=answerRepository.findByMatchId(matchId);
        List<BattleMatchPlayer> healthPlayers=matchPlayerRepository.findByMatchId(matchId);
        Map<Long,BattleEngine.ScoreSummary> summariesByUser=new HashMap<>();
        for(BattleMatchPlayer player:healthPlayers) {
            summariesByUser.put(player.getUserId(),summarizePlayerAnswers(
                    match,player.getUserId(),matchAnswers,questions));
        }
        Map<Long,Integer> healthByUser=calculatePvpHealth(
                matchId,match,healthPlayers,matchAnswers,questions);
        boolean knockedOut=healthByUser.values().stream().anyMatch(health->health<=0);
        boolean everyoneCompleted=healthPlayers.stream()
                .filter(player->BattleStatus.Player.ACTIVE.equals(player.getPlayerStatus()))
                .allMatch(player->summariesByUser.get(player.getUserId())
                        .unansweredQuestions()==0);
        if(!knockedOut && (knockoutOnly
                || !expired && (!everyoneCompleted || questionCount<=0))){
            throw new ResponseStatusException(CONFLICT,"Trận đấu chưa thể kết thúc.");
        }
        match.setMatchStatus(BattleStatus.Match.FINISHED);
        match.setEndedAt(now());
        List<BattleMatchPlayer> players = new ArrayList<>(healthPlayers);
        synchronizeFinalScores(match,players,matchAnswers,questions);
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
        determineWinnerAndRankTeams(match,players,healthByUser);
        updateLeaderboards(match,players);
        long stateVersion=BattleRoundState.incrementVersion(match);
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
                Map.of("type","MATCH_FINISHED","eventId",matchId+":finished:"+stateVersion,
                        "matchId",matchId,
                        "winnerUserId",match.getWinnerUserId() == null ? "" : match.getWinnerUserId(),
                        "winnerTeamId",match.getWinnerTeamId() == null ? "" : match.getWinnerTeamId(),
                        "endedAt",match.getEndedAt().toString(),
                        "stateVersion",stateVersion));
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
        List<BattleLeaderboard> oneVsOneRows=leaderboardRepository
                .findAllByUserIdAndBattleModeAndPeriodType(userId,"1V1","ALL_TIME");
        List<BattleLeaderboard> teamRows=leaderboardRepository
                .findAllByUserIdAndBattleModeAndPeriodType(userId,"TEAM","ALL_TIME");
        summaryRows.addAll(oneVsOneRows);
        summaryRows.addAll(teamRows);
        BattleLeaderboard oneVsOneSummary=aggregateLeaderboardRows(userId,"1V1",oneVsOneRows);
        BattleLeaderboard teamSummary=aggregateLeaderboardRows(userId,"TEAM",teamRows);

        long matchesPlayed=summaryRows.stream().mapToLong(row->row.getMatchesPlayed()).sum();
        long wins=summaryRows.stream().mapToLong(row->row.getWins()).sum();
        long losses=summaryRows.stream().mapToLong(row->row.getLosses()).sum();
        long draws=summaryRows.stream().mapToLong(row->row.getDraws()).sum();
        long totalScore=summaryRows.stream().mapToLong(row->row.getTotalScore()).sum();
        List<BattleLeaderboard> oneVsOneRanking=
                leaderboardRepository.findRanking("1V1","ALL_TIME",PageRequest.of(0,5));
        Integer rank1v1=rankOf(oneVsOneSummary);
        Integer rankTeam=rankOf(teamSummary);

        List<BattleMatchPlayer> recentPlayers=matchPlayerRepository.findRecentFinishedByUserId(
                userId,PageRequest.of(0,5));
        Set<Long> recentMatchIds=new LinkedHashSet<>();
        recentPlayers.forEach(player->recentMatchIds.add(player.getMatchId()));
        Map<Long,BattleMatch> matchesById=new HashMap<>();
        matchRepository.findAllById(recentMatchIds).forEach(match->matchesById.put(match.getMatchId(),match));
        Map<Long,BattleAiParticipant> aiByMatch=new HashMap<>();
        aiParticipantRepository.findAllByMatchIdIn(recentMatchIds).forEach(ai->
                aiByMatch.putIfAbsent(ai.getMatchId(),ai));
        Map<Long,List<BattleQuestion>> questionsByMatch=battleQuestionRepository
                .findByMatchIdIn(recentMatchIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        BattleQuestion::getMatchId,LinkedHashMap::new,java.util.stream.Collectors.toList()));
        Map<Long,List<BattleAnswer>> answersByMatch=answerRepository.findByMatchIdIn(recentMatchIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        BattleAnswer::getMatchId,LinkedHashMap::new,java.util.stream.Collectors.toList()));
        Map<Long,List<BattleAiAnswer>> aiAnswersByMatch=aiAnswerRepository.findByMatchIdIn(recentMatchIds)
                .stream().collect(java.util.stream.Collectors.groupingBy(
                        BattleAiAnswer::getMatchId,LinkedHashMap::new,java.util.stream.Collectors.toList()));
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
            BattleAiParticipant ai=aiByMatch.get(match.getMatchId());
            List<BattleQuestion> recentQuestions=questionsByMatch.getOrDefault(match.getMatchId(),List.of());
            List<BattleAnswer> matchAnswers=answersByMatch.getOrDefault(match.getMatchId(),List.of());
            Integer recentScore=summarizePlayerAnswers(
                    match,userId,matchAnswers,recentQuestions).score();
            String result;
            String opponentName;
            if(ai!=null) {
                result=recentAiResult(match,userId,ai,matchAnswers,
                        aiAnswersByMatch.getOrDefault(match.getMatchId(),List.of()),recentQuestions);
                opponentName=ai.getAiName();
            } else if("TEAM".equals(match.getBattleMode())) {
                List<BattleTeamMember> members=match.getTeamMembersData()==null
                        ?List.of():match.getTeamMembersData();
                BattleTeamMember ownTeam=members.stream()
                        .filter(member->member.getUserId().equals(userId)).findFirst().orElse(null);
                List<BattleTeam> teams=match.getTeamsData()==null?List.of():match.getTeamsData().stream()
                        .sorted(Comparator.comparing(BattleTeam::getTeamNumber)).toList();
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
            row.put("score",recentScore);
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
        overview.put("leaderboardPreview",leaderboardPayload(oneVsOneRanking));
        return overview;
    }

    private String recentAiResult(BattleMatch match,Long userId,BattleAiParticipant ai,
                                  List<BattleAnswer> humanAnswers,List<BattleAiAnswer> aiAnswers,
                                  List<BattleQuestion> questions) {
        Map<Long,BattleQuestion> questionsById=new HashMap<>();
        questions.forEach(question->questionsById.put(question.getBattleQuestionId(),question));
        List<BattleEngine.AiAttack> attacks=new ArrayList<>();
        for(BattleAnswer answer:humanAnswers) {
            if(!Objects.equals(answer.getUserId(),userId) || !Boolean.TRUE.equals(answer.getIsCorrect())) {
                continue;
            }
            BattleQuestion question=questionsById.get(answer.getBattleQuestionId());
            if(question==null) {
                throw new IllegalStateException("Human combat answer has no question snapshot.");
            }
            attacks.add(new BattleEngine.AiAttack(answer.getId(),answer.getBattleQuestionId(),
                    question.getQuestionOrder(),BattleEngine.Combatant.PLAYER,answer.getSubmittedAt()));
        }
        for(BattleAiAnswer answer:aiAnswers) {
            if(!Objects.equals(answer.getAiParticipantId(),ai.getAiParticipantId())
                    || !Boolean.TRUE.equals(answer.getIsCorrect())) {
                continue;
            }
            BattleQuestion question=questionsById.get(answer.getBattleQuestionId());
            if(question==null) {
                throw new IllegalStateException("AI combat answer has no question snapshot.");
            }
            attacks.add(new BattleEngine.AiAttack(answer.getId(),answer.getBattleQuestionId(),
                    question.getQuestionOrder(),BattleEngine.Combatant.AI,answer.getSubmittedAt()));
        }
        Object rawSelectedQuestionCount=matchConfigMap(match).get("selectedQuestionCount");
        int damageQuestionCount=rawSelectedQuestionCount instanceof Number number
                && number.intValue()>0?number.intValue():match.getQuestionCount();
        BattleEngine.AiCombatOutcome combat=BattleEngine.calculateAiCombat(
                attacks, BattleEngine.MAX_HEALTH,
                BattleEngine.aiDamagePerCorrectAnswer(damageQuestionCount));
        int humanScore=humanAnswers.stream()
                .filter(answer->Objects.equals(answer.getUserId(),userId))
                .mapToInt(answer->answer.getPointsAwarded()==null?0:answer.getPointsAwarded())
                .sum();
        int aiScore=aiAnswers.stream()
                .filter(answer->Objects.equals(
                        answer.getAiParticipantId(),ai.getAiParticipantId()))
                .mapToInt(answer->answer.getPointsAwarded()==null?0:answer.getPointsAwarded())
                .sum();
        return BattleEngine.aiMatchResult(
                Boolean.TRUE.equals(matchConfigMap(match).get("scoreTiebreak")),
                humanScore,aiScore,combat.humanHealth(),combat.aiHealth());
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

    private Integer rankOf(BattleLeaderboard player) {
        if(player==null) return null;
        long playersAhead=leaderboardRepository.countHigherRanked(
                player.getBattleMode(),player.getPeriodType(),player.getUserId(),player.getWins(),
                player.getTotalScore(),player.getTotalCorrectAnswers());
        return Math.toIntExact(playersAhead+1);
    }

    private BattleLeaderboard aggregateLeaderboardRows(
            Long userId,String battleMode,List<BattleLeaderboard> rows) {
        if(rows.isEmpty()) return null;
        if(rows.size()==1) return rows.get(0);
        return BattleLeaderboard.builder()
                .userId(userId).battleMode(battleMode).periodType("ALL_TIME")
                .matchesPlayed(rows.stream().mapToInt(BattleLeaderboard::getMatchesPlayed).sum())
                .wins(rows.stream().mapToInt(BattleLeaderboard::getWins).sum())
                .losses(rows.stream().mapToInt(BattleLeaderboard::getLosses).sum())
                .draws(rows.stream().mapToInt(BattleLeaderboard::getDraws).sum())
                .totalScore(rows.stream().mapToLong(BattleLeaderboard::getTotalScore).sum())
                .totalCorrectAnswers(rows.stream()
                        .mapToLong(BattleLeaderboard::getTotalCorrectAnswers).sum())
                .build();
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
        if(match==null) return;
        entityManager.refresh(match);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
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
        if(match==null) return;
        entityManager.refresh(match);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus()) || isAiMatch(match)) return;
        matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).ifPresent(player->{
            if(!BattleStatus.Player.ACTIVE.equals(player.getPlayerStatus())) return;
            player.setPlayerStatus(BattleStatus.Player.DISCONNECTED);
            player.setFinishedAt(now());
            matchPlayerRepository.save(player);
        });
    }

    @Override @Transactional
    public void forfeitDisconnectedPlayer(Long matchId,Long userId) {
        BattleMatch match=findMatchForUpdate(matchId).orElse(null);
        if(match==null) return;
        entityManager.refresh(match);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus()) || isAiMatch(match)) return;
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
        List<BattleMatchPlayer> players=new ArrayList<>(matchPlayerRepository.findByMatchId(matchId));
        List<BattleQuestion> questions=
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        List<BattleAnswer> answers=answerRepository.findByMatchId(matchId);
        Map<Long,BattleEngine.ScoreSummary> summariesByUser=new HashMap<>();
        for(BattleMatchPlayer player:players) {
            summariesByUser.put(player.getUserId(),summarizePlayerAnswers(
                    match,player.getUserId(),answers,questions));
        }
        players.sort(Comparator.comparingInt(
                (BattleMatchPlayer player)->summariesByUser.get(player.getUserId()).score())
                .reversed().thenComparing(BattleMatchPlayer::getUserId));
        Map<Long,Integer> teamScoresById=new HashMap<>();
        for(BattleTeamMember member:teamMemberRepository.findByMatchId(matchId)) {
            BattleEngine.ScoreSummary summary=summariesByUser.get(member.getUserId());
            if(summary!=null) {
                teamScoresById.merge(member.getTeamId(),summary.score(),Math::addExact);
            }
        }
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
            BattleEngine.ScoreSummary summary=summariesByUser.get(player.getUserId());
            Map<String,Object> playerResult=new LinkedHashMap<>();
            playerResult.put("userId",player.getUserId());
            playerResult.put("displayName",displayName(usersById.get(player.getUserId()),player.getUserId()));
            playerResult.put("score",summary.score());
            playerResult.put("correctAnswers",summary.correctAnswers());
            playerResult.put("wrongAnswers",summary.wrongAnswers());
            playerResult.put("unansweredQuestions",summary.unansweredQuestions());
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
                        "totalScore",teamScoresById.getOrDefault(team.getTeamId(),0),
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
        BattleMatch match=findMatchForUpdate(matchId).orElse(null);
        if(match==null) return;
        entityManager.refresh(match);
        if(!BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) return;
        match.setMatchStatus("FINISHED");
        match.setEndedAt(now());
        List<BattleMatchPlayer> players=new ArrayList<>(matchPlayerRepository.findByMatchId(matchId));
        List<BattleQuestion> questions=
                battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId);
        List<BattleAnswer> answers=answerRepository.findByMatchId(matchId);
        synchronizeFinalScores(match,players,answers,questions);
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
        Map<Long,Integer> healthByUser="1V1".equals(match.getBattleMode())
                ?calculatePvpHealth(matchId,match,players,answers,questions)
                :Map.of();
        determineWinnerAndRankTeams(match,players,healthByUser);
        if (match.getRoomId() != null) {
            roomRepository.findById(match.getRoomId()).ifPresent(room -> {
                room.setRoomStatus(BattleStatus.Room.FINISHED);
                room.setClosedAt(match.getEndedAt());
                roomRepository.save(room);
            });
        }
        updateLeaderboards(match,players);
        rewardBattleWinners(match, players);
        long stateVersion=BattleRoundState.incrementVersion(match);
        publish("match."+matchId+".event",
                Map.of("type","MATCH_FINISHED","eventId",matchId+":finished:"+stateVersion,
                        "matchId",matchId,
                        "winnerUserId",match.getWinnerUserId()==null?"":match.getWinnerUserId(),
                        "winnerTeamId",match.getWinnerTeamId()==null?"":match.getWinnerTeamId(),
                        "endedAt",match.getEndedAt().toString(),
                        "stateVersion",stateVersion));
    }

    private void determineWinnerAndRankTeams(BattleMatch match,List<BattleMatchPlayer> players,
                                             Map<Long,Integer> healthByUser) {
        if("1V1".equals(match.getBattleMode())) {
            List<BattleEngine.PlayerStanding> standings=players.stream()
                    .map(player->new BattleEngine.PlayerStanding(
                            player.getUserId(),player.getScore()==null?0:player.getScore(),
                            BattleStatus.Player.FINISHED.equals(player.getPlayerStatus())))
                    .toList();
            match.setWinnerUserId(BattleEngine.determineOneOnOneWinner(standings,healthByUser));
            return;
        }
        if(!"TEAM".equals(match.getBattleMode())) {
            return;
        }
        List<BattleTeam> teams=new ArrayList<>(
                teamRepository.findByMatchIdOrderByTeamNumberAsc(match.getMatchId()));
        Long forfeitWinnerId=forfeitWinnerTeamId(match.getMatchId(),players);
        List<BattleEngine.TeamStanding> standings=teams.stream()
                .map(team->new BattleEngine.TeamStanding(
                        team.getTeamId(),team.getTotalScore()==null?0:team.getTotalScore()))
                .toList();
        match.setWinnerTeamId(BattleEngine.determineTeamWinner(forfeitWinnerId,standings));
        teams.sort((first,second)->{
            boolean firstWon=Objects.equals(first.getTeamId(),match.getWinnerTeamId());
            boolean secondWon=Objects.equals(second.getTeamId(),match.getWinnerTeamId());
            if(firstWon!=secondWon) return firstWon?-1:1;
            return Integer.compare(
                    second.getTotalScore()==null?0:second.getTotalScore(),
                    first.getTotalScore()==null?0:first.getTotalScore());
        });
        short teamRank=1;
        for(BattleTeam team:teams) {
            team.setRankPosition(teamRank++);
            teamRepository.save(team);
        }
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

    private void synchronizeFinalScores(BattleMatch match,List<BattleMatchPlayer> players,
                                        List<BattleAnswer> answers,
                                        List<BattleQuestion> questions) {
        Map<Long,BattleEngine.ScoreSummary> summariesByUser=new HashMap<>();
        for(BattleMatchPlayer player:players) {
            BattleEngine.ScoreSummary summary=summarizePlayerAnswers(
                    match,player.getUserId(),answers,questions);
            warnScoreMismatch(match.getMatchId(),player.getUserId(),
                    player.getScore(),summary.score());
            if(!Objects.equals(player.getCorrectAnswers(),summary.correctAnswers())
                    || !Objects.equals(player.getWrongAnswers(),summary.wrongAnswers())
                    || !Objects.equals(player.getUnansweredQuestions(),summary.unansweredQuestions())) {
                log.warn("Reconciled Battle answer counters from answer history: matchId={}, userId={}, correct={}, wrong={}, unanswered={}",
                        match.getMatchId(),player.getUserId(),summary.correctAnswers(),
                        summary.wrongAnswers(),summary.unansweredQuestions());
            }
            player.setScore(summary.score());
            player.setCorrectAnswers(summary.correctAnswers());
            player.setWrongAnswers(summary.wrongAnswers());
            player.setUnansweredQuestions(summary.unansweredQuestions());
            summariesByUser.put(player.getUserId(),summary);
            matchPlayerRepository.save(player);
        }
        if(!"TEAM".equals(match.getBattleMode())) return;
        Map<Long,Integer> totalsByTeam=new HashMap<>();
        for(BattleTeamMember member:teamMemberRepository.findByMatchId(match.getMatchId())) {
            BattleEngine.ScoreSummary summary=summariesByUser.get(member.getUserId());
            if(summary==null) {
                throw new IllegalStateException("Battle Team member has no answer summary.");
            }
            totalsByTeam.merge(member.getTeamId(),summary.score(),Math::addExact);
        }
        for(BattleTeam team:teamRepository.findByMatchIdOrderByTeamNumberAsc(match.getMatchId())) {
            team.setTotalScore(totalsByTeam.getOrDefault(team.getTeamId(),0));
            teamRepository.save(team);
        }
    }

    private void createQuestionSnapshots(BattleMatch match,List<BattleRoomPlayer> players) {
        String level=configuredJlptLevel(match.getMatchConfig());
        int configuredCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        boolean teamMatch="TEAM".equals(match.getBattleMode());
        int playerCount=teamMatch?players.size():1;
        var questions=BattleQuestionSelector.select(questionRepository,optionRepository,level,
                configuredCount*playerCount,Set.of());
        if (questions.isEmpty()) {
            throw new ResponseStatusException(CONFLICT,
                    "Không có câu hỏi trắc nghiệm hợp lệ ở cấp "+level+". Vui lòng liên hệ quản lý nội dung.");
        }
        int questionCount=Math.min(configuredCount,questions.size()/Math.max(1,playerCount));
        if(questionCount<=0) {
            throw new ResponseStatusException(CONFLICT,
                    "Không đủ câu hỏi riêng cùng cấp "+level+" cho tất cả người chơi trong Team Battle.");
        }
        match.setQuestionCount(questionCount);
        Map<String,Object> assignments=new LinkedHashMap<>();
        long snapshotId=1L;
        int nextCandidate=0;
        List<Long> sharedQuestionIds=null;
        List<BattleQuestion> snapshots=new ArrayList<>();
        for(BattleRoomPlayer player:players) {
            if(sharedQuestionIds!=null) {
                assignments.put(String.valueOf(player.getUserId()),sharedQuestionIds);
                continue;
            }
            List<Long> assignedIds=new ArrayList<>();
            for(int index=0;index<questionCount;index++) {
                var selected=questions.get(nextCandidate++);
                Question source=selected.question();
                var options=selected.options();
                long id=snapshotId++;
                assignedIds.add(id);
                snapshots.add(BattleQuestion.builder()
                        .matchId(match.getMatchId()).battleQuestionId(id).questionId(source.getId())
                        .legacyQuestionId(source.getId())
                        .questionOrder(index+1).questionType(source.getQuestionType())
                        .promptSnapshot(Map.of("content",source.getContent()))
                        .optionsSnapshot(options.options())
                        .correctAnswerSnapshot(Map.of("label",options.correctLabel()))
                        .explanationSnapshot(objectMapper.valueToTree(source.getExplanation()))
                        .points(1).createdAt(now()).build());
            }
            assignments.put(String.valueOf(player.getUserId()),assignedIds);
            if(!teamMatch) sharedQuestionIds=assignedIds;
        }
        Map<String,Object> config=matchConfigMap(match);
        config.put("playerQuestionIds",assignments);
        match.setMatchConfig(config);
        battleQuestionRepository.saveAll(snapshots);
    }

    private List<BattleQuestion> appendRandomQuestionBatch(
            BattleMatch match,List<BattleMatchPlayer> players,List<BattleQuestion> questions) {
        int currentCount=match.getQuestionCount()==null?0:match.getQuestionCount();
        int batchSize=Math.min(10,currentCount);
        if(batchSize<=0 || players.isEmpty()) {
            throw new IllegalStateException("Cannot extend a PvP match without assigned questions.");
        }

        Map<String,Object> config=matchConfigMap(match);
        Object rawAssignments=config.get("playerQuestionIds");
        if(!(rawAssignments instanceof Map<?,?> rawMap)) {
            throw new IllegalStateException("PvP match is missing player question assignments.");
        }
        Map<String,List<Object>> assignments=new LinkedHashMap<>();
        rawMap.forEach((key,value)->{
            if(!(key instanceof String playerKey) || !(value instanceof List<?> ids)) {
                throw new IllegalStateException("PvP player question assignments are invalid.");
            }
            List<Object> copiedIds=new ArrayList<>();
            copiedIds.addAll(ids);
            assignments.put(playerKey,copiedIds);
        });

        long nextQuestionId=questions.stream()
                .map(BattleQuestion::getBattleQuestionId)
                .filter(Objects::nonNull)
                .mapToLong(Long::longValue)
                .max().orElse(0L)+1L;
        List<BattleQuestion> additions=new ArrayList<>();
        boolean sharedQuestions=!"TEAM".equals(match.getBattleMode());
        List<Long> sharedIds=new ArrayList<>();
        List<BattleQuestion> sharedSources=sharedQuestions
                ?questionsForPlayer(match,players.get(0).getUserId(),questions):List.of();
        if(sharedQuestions) {
            Collections.shuffle(sharedSources,new SecureRandom());
            appendQuestionCopies(sharedSources,batchSize,currentCount,nextQuestionId,
                    sharedIds,additions);
            nextQuestionId+=batchSize;
        }

        for(BattleMatchPlayer player:players) {
            String playerKey=String.valueOf(player.getUserId());
            List<Object> playerIds=assignments.get(playerKey);
            if(playerIds==null) {
                throw new IllegalStateException("PvP player has no question assignment.");
            }
            if(sharedQuestions) {
                playerIds.addAll(sharedIds);
                continue;
            }
            List<BattleQuestion> sources=questionsForPlayer(match,player.getUserId(),questions);
            Collections.shuffle(sources,new SecureRandom());
            List<Long> newIds=new ArrayList<>();
            appendQuestionCopies(sources,batchSize,currentCount,nextQuestionId,
                    newIds,additions);
            nextQuestionId+=batchSize;
            playerIds.addAll(newIds);
        }

        config.put("playerQuestionIds",assignments);
        match.setMatchConfig(config);
        match.setQuestionCount(currentCount+batchSize);
        return battleQuestionRepository.saveAll(additions);
    }

    private void appendQuestionCopies(List<BattleQuestion> sources,int count,int currentCount,
                                      long firstQuestionId,List<Long> questionIds,
                                      List<BattleQuestion> additions) {
        if(sources.isEmpty()) {
            throw new IllegalStateException("PvP match has no questions available to extend.");
        }
        for(int index=0;index<count;index++) {
            BattleQuestion source=sources.get(index%sources.size());
            long questionId=firstQuestionId+index;
            questionIds.add(questionId);
            additions.add(BattleQuestion.builder()
                    .matchId(source.getMatchId())
                    .battleQuestionId(questionId)
                    .questionId(source.getQuestionId())
                    .legacyQuestionId(source.getLegacyQuestionId())
                    .questionOrder(currentCount+index+1)
                    .questionType(source.getQuestionType())
                    .promptSnapshot(source.getPromptSnapshot())
                    .optionsSnapshot(source.getOptionsSnapshot())
                    .correctAnswerSnapshot(source.getCorrectAnswerSnapshot())
                    .explanationSnapshot(source.getExplanationSnapshot())
                    .points(source.getPoints())
                    .createdAt(now())
                    .build());
        }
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

    private Integer updateTeamScore(BattleMatch match,BattleMatchPlayer player,
                                    List<BattleMatchPlayer> players,List<BattleAnswer> answers,
                                    List<BattleQuestion> questions) {
        if(!"TEAM".equals(match.getBattleMode())) return null;
        BattleTeamMember ownMember=teamMemberRepository.findByMatchId(match.getMatchId()).stream()
                .filter(member->Objects.equals(member.getUserId(),player.getUserId()))
                .findFirst()
                .orElseThrow(()->new IllegalStateException(
                        "Battle Team player has no team assignment."));
        BattleTeam team=teamRepository.findByMatchIdAndTeamId(
                        match.getMatchId(),ownMember.getTeamId())
                .orElseThrow(()->new IllegalStateException(
                        "Battle Team assignment references a missing team."));
        Map<Long,BattleMatchPlayer> playersByUser=new HashMap<>();
        players.forEach(matchPlayer->playersByUser.put(matchPlayer.getUserId(),matchPlayer));
        int total=0;
        for(BattleTeamMember member:teamMemberRepository.findByMatchId(match.getMatchId())) {
            if(!Objects.equals(member.getTeamId(),team.getTeamId())) continue;
            BattleMatchPlayer teammate=playersByUser.get(member.getUserId());
            if(teammate==null) {
                throw new IllegalStateException("Battle Team member has no match player.");
            }
            total=Math.addExact(total,summarizePlayerAnswers(
                    match,teammate.getUserId(),answers,questions).score());
        }
        team.setTotalScore(total);
        teamRepository.save(team);
        return total;
    }

    private void updateLeaderboards(BattleMatch match,List<BattleMatchPlayer> players) {
        if(isAiMatch(match)) return;
        LocalDate today=LocalDate.now(BUSINESS_ZONE);
        List<BattleTeamMember> teamMembers="TEAM".equals(match.getBattleMode())
                ?teamMemberRepository.findByMatchId(match.getMatchId()):List.of();
        List<BattleMatchPlayer> orderedPlayers=players.stream()
                .sorted(Comparator.comparing(BattleMatchPlayer::getUserId)).toList();
        if(isPostgresDatabase()) {
            orderedPlayers.stream().map(BattleMatchPlayer::getUserId).distinct()
                    .forEach(this::lockLeaderboardUser);
        }
        for(BattleMatchPlayer p:orderedPlayers){
            List<LeaderboardPeriod> periods=List.of(
                    new LeaderboardPeriod("ALL_TIME",null,null),
                    new LeaderboardPeriod("DAILY",today,today),
                    new LeaderboardPeriod("WEEKLY",today.minusDays(today.getDayOfWeek().getValue()-1L),
                            today.plusDays(7L-today.getDayOfWeek().getValue())),
                    new LeaderboardPeriod("MONTHLY",today.withDayOfMonth(1),
                            today.withDayOfMonth(today.lengthOfMonth()))
            );
            for(LeaderboardPeriod period:periods){
                List<BattleLeaderboard> rows=period.periodStart==null
                        ?leaderboardRepository.findAllByUserIdAndBattleModeAndPeriodType(
                                p.getUserId(),match.getBattleMode(),period.periodType)
                        :leaderboardRepository.findAllByUserIdAndBattleModeAndPeriodTypeAndPeriodStart(
                                p.getUserId(),match.getBattleMode(),period.periodType,period.periodStart);
                if(rows.size()>1) {
                    throw new IllegalStateException("Duplicate Battle leaderboard rows found for user "
                            +p.getUserId()+", mode "+match.getBattleMode()+", period "
                            +period.periodType+", start "+period.periodStart+".");
                }
                BattleLeaderboard row=rows.isEmpty()
                        ?newLeaderboardRow(p.getUserId(),match.getBattleMode(),period)
                        :rows.get(0);
                row.setMatchesPlayed(increment(row.getMatchesPlayed()));
                row.setTotalScore((row.getTotalScore()==null?0L:row.getTotalScore())
                        +(p.getScore()==null?0:p.getScore()));
                row.setTotalCorrectAnswers((row.getTotalCorrectAnswers()==null?0L:row.getTotalCorrectAnswers())
                        +(p.getCorrectAnswers()==null?0:p.getCorrectAnswers()));
                int[] outcome=leaderboardOutcome(match,p,teamMembers);
                row.setWins(incrementBy(row.getWins(),outcome[0]));
                row.setLosses(incrementBy(row.getLosses(),outcome[1]));
                row.setDraws(incrementBy(row.getDraws(),outcome[2]));
                row.setUpdatedAt(now());
                leaderboardRepository.save(row);
            }
        }
    }

    private void lockLeaderboardUser(Long userId) {
        if(!Integer.valueOf(1).equals(leaderboardRepository.lockLeaderboardUser(userId))) {
            throw new IllegalStateException("Could not acquire Battle leaderboard transaction lock for user "
                    +userId+".");
        }
    }

    private Optional<BattleMatch> findMatchForUpdate(Long matchId) {
        Optional<BattleMatch> current=matchRepository.findById(matchId);
        if(current.isEmpty()) return Optional.empty();
        Long roomId=current.get().getRoomId();
        if(roomId!=null) {
            roomRepository.findByRoomIdForUpdate(roomId);
        }
        return matchRepository.findForUpdateByMatchId(matchId);
    }

    private boolean isPostgresDatabase() {
        Boolean cached=postgresDatabase;
        if(cached!=null) return cached;
        synchronized(this) {
            if(postgresDatabase==null) {
                postgresDatabase=entityManager.unwrap(Session.class).doReturningWork(connection->
                        "PostgreSQL".equalsIgnoreCase(
                                connection.getMetaData().getDatabaseProductName()));
            }
            return postgresDatabase;
        }
    }

    private BattleLeaderboard newLeaderboardRow(
            Long userId,String battleMode,LeaderboardPeriod period) {
        return BattleLeaderboard.builder().userId(userId).battleMode(battleMode)
                .periodType(period.periodType).periodStart(period.periodStart)
                .periodEnd(period.periodEnd).matchesPlayed(0).wins(0).losses(0).draws(0)
                .totalScore(0L).totalCorrectAnswers(0L).updatedAt(now()).build();
    }

    private int[] leaderboardOutcome(
            BattleMatch match,BattleMatchPlayer player,List<BattleTeamMember> teamMembers) {
        if(match.getWinnerUserId()!=null) {
            return match.getWinnerUserId().equals(player.getUserId())
                    ?new int[]{1,0,0}:new int[]{0,1,0};
        }
        if(match.getWinnerTeamId()!=null && "TEAM".equals(match.getBattleMode())) {
            BattleTeamMember member=teamMembers.stream()
                    .filter(teamMember->teamMember.getUserId().equals(player.getUserId()))
                    .findFirst().orElse(null);
            if(member==null) return new int[]{0,0,1};
            return member.getTeamId().equals(match.getWinnerTeamId())
                    ?new int[]{1,0,0}:new int[]{0,1,0};
        }
        return new int[]{0,0,1};
    }

    private int increment(Integer value) {
        return (value==null?0:value)+1;
    }

    private int incrementBy(Integer value,int amount) {
        return (value==null?0:value)+amount;
    }

    private void requireRoomMember(Long roomId,Long userId){
        if(activeMember(roomId,userId).isEmpty()){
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
    private String normalizeJlptLevel(String jlptLevel) {
        String level=jlptLevel==null?"N5":jlptLevel.trim().toUpperCase(Locale.ROOT);
        if(!Set.of("N5","N4","N3","N2","N1").contains(level)) {
            throw new ResponseStatusException(BAD_REQUEST,"JLPT level không hợp lệ.");
        }
        return level;
    }
    private String roomJlptLevel(BattleRoom room) {
        Object settings=readJson(room.getSettings());
        if(settings instanceof Map<?,?> map && map.get("jlptLevel")!=null) {
            return normalizeJlptLevel(String.valueOf(map.get("jlptLevel")));
        }
        return "N5";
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
    private boolean isKnockoutOnly(BattleMatch match) {
        if(match==null || match.getMatchConfig()==null) return false;
        Object config=readJson(match.getMatchConfig());
        return config instanceof Map<?,?> map && Boolean.TRUE.equals(map.get("knockoutOnly"));
    }
    private Integer numberValue(Map<String,Object> values,String key) {
        Object value=values==null?null:values.get(key);
        return value instanceof Number number?number.intValue():null;
    }
    private String randomCode(){
        String chars="ABCDEFGHJKLMNPQRSTUVWXYZ123456789";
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
}
