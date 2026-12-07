package com.jeps.modules.battle.service;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleMatchPlayer;
import com.jeps.modules.battle.repository.BattleMatchPlayerRepository;
import com.jeps.modules.battle.repository.BattleMatchRepository;
import com.jeps.modules.battle.service.BattleStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class BattleConnectionService {
    private final BattleMatchRepository matchRepository;
    private final BattleMatchPlayerRepository matchPlayerRepository;
    private final BattleService battleService;
    private final TaskScheduler taskScheduler;

    @Value("${battle.reconnect-grace-ms:30000}")
    private long reconnectGraceMs;

    private final Map<String, java.util.concurrent.ScheduledFuture<?>> graceTasks =
            new ConcurrentHashMap<>();
    private final Map<String, Set<String>> activeSessions = new ConcurrentHashMap<>();
    private static final Pattern MATCH_PATTERN =
            Pattern.compile("^/topic/battle/match\\.(\\d+)\\.(event|scores)$");

    @EventListener
    public void onSubscribe(SessionSubscribeEvent event) {
        StompHeaderAccessor accessor=StompHeaderAccessor.wrap(event.getMessage());
        Long userId=resolveUserId(accessor);
        if(userId==null) return;
        Matcher match=MATCH_PATTERN.matcher(accessor.getDestination()==null?"":accessor.getDestination());
        if(match.matches()){
            Long matchId=Long.valueOf(match.group(1));
            battleService.markPlayerConnected(matchId,userId);
            String key=matchId+":"+userId;
            activeSessions.computeIfAbsent(key,k->ConcurrentHashMap.newKeySet())
                    .add(accessor.getSessionId());
            java.util.concurrent.ScheduledFuture<?> task=graceTasks.remove(key);
            if(task!=null) task.cancel(false);
        }
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        StompHeaderAccessor accessor=StompHeaderAccessor.wrap(event.getMessage());
        Long userId=resolveUserId(accessor);
        if(userId==null) return;
        String sessionId=accessor.getSessionId();
        for(BattleMatchPlayer membership:matchPlayerRepository.findByUserId(userId)){
            BattleMatch match=matchRepository.findById(membership.getMatchId()).orElse(null);
            if(match==null || !BattleStatus.Match.IN_PROGRESS.equals(match.getMatchStatus())) continue;
            String key=match.getMatchId()+":"+userId;
            Set<String> sessions=activeSessions.computeIfAbsent(key,k->ConcurrentHashMap.newKeySet());
            if(sessionId!=null) sessions.remove(sessionId);
            if(!sessions.isEmpty()) continue;
            activeSessions.remove(key);
            battleService.markPlayerDisconnected(match.getMatchId(),userId);
            java.util.concurrent.ScheduledFuture<?> task=taskScheduler.schedule(
                    () -> applyForfeit(match.getMatchId(),userId),
                    Instant.now().plus(reconnectGraceMs, ChronoUnit.MILLIS));
            graceTasks.put(key,task);
        }
    }

    private void applyForfeit(Long matchId,Long userId){
        matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).ifPresent(player->{
            if(BattleStatus.Player.DISCONNECTED.equals(player.getPlayerStatus())){
                player.setPlayerStatus(BattleStatus.Player.FORFEIT);
                player.setFinishedAt(java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
                matchPlayerRepository.save(player);
            }
        });
        BattleMatch match=matchRepository.findById(matchId).orElse(null);
        if(match!=null && "1V1".equals(match.getBattleMode())){
            battleService.finalizeExpiredMatch(matchId);
        }
        graceTasks.remove(matchId+":"+userId);
    }

    private Long resolveUserId(StompHeaderAccessor accessor){
        if(accessor.getUser()==null) return null;
        Object identity = accessor.getUser() instanceof Authentication authentication
                ? authentication.getPrincipal()
                : accessor.getUser();
        try {
            return AuthenticatedUserIdResolver.requireId(identity);
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
