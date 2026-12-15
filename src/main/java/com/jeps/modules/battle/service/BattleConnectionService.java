package com.jeps.modules.battle.service;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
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
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class BattleConnectionService {
    private final BattleService battleService;
    private final TaskScheduler taskScheduler;

    @Value("${battle.reconnect-grace-ms:30000}")
    private long reconnectGraceMs;

    private final Map<ConnectionKey, ScheduledFuture<?>> graceTasks = new ConcurrentHashMap<>();
    private final Map<ConnectionKey, Object> graceTokens = new ConcurrentHashMap<>();
    private final Map<ConnectionKey, Set<String>> activeSessions = new ConcurrentHashMap<>();
    private final Map<String, Set<ConnectionKey>> subscriptionsBySession = new ConcurrentHashMap<>();
    private static final Pattern MATCH_PATTERN =
            Pattern.compile("^/topic/battle/match\\.(\\d+)\\.(event|scores)$");

    @EventListener
    public synchronized void onSubscribe(SessionSubscribeEvent event) {
        StompHeaderAccessor accessor=StompHeaderAccessor.wrap(event.getMessage());
        Matcher match=MATCH_PATTERN.matcher(accessor.getDestination()==null?"":accessor.getDestination());
        if(!match.matches()) return;
        String sessionId=accessor.getSessionId();
        if(sessionId==null || sessionId.isBlank()) return;
        Long userId=resolveUserId(accessor);
        if(userId==null) return;

        Long matchId=Long.valueOf(match.group(1));
        ConnectionKey key=new ConnectionKey(matchId,userId);
        Set<String> sessions=activeSessions.computeIfAbsent(
                key,ignored->ConcurrentHashMap.newKeySet());
        boolean firstSession=sessions.isEmpty();
        sessions.add(sessionId);
        if(firstSession) battleService.markPlayerConnected(matchId,userId);
        subscriptionsBySession.computeIfAbsent(sessionId,ignored->ConcurrentHashMap.newKeySet())
                .add(key);
        graceTokens.remove(key);
        ScheduledFuture<?> task=graceTasks.remove(key);
        if(task!=null) task.cancel(false);
    }

    @EventListener
    public synchronized void onDisconnect(SessionDisconnectEvent event) {
        StompHeaderAccessor accessor=StompHeaderAccessor.wrap(event.getMessage());
        String sessionId=accessor.getSessionId();
        if(sessionId==null) return;
        Set<ConnectionKey> subscriptions=subscriptionsBySession.remove(sessionId);
        if(subscriptions==null) return;

        for(ConnectionKey key:subscriptions){
            AtomicBoolean lastSession=new AtomicBoolean();
            activeSessions.computeIfPresent(key,(ignored,sessions)->{
                sessions.remove(sessionId);
                if(sessions.isEmpty()){
                    lastSession.set(true);
                    return null;
                }
                return sessions;
            });
            if(!lastSession.get()) continue;

            battleService.markPlayerDisconnected(key.matchId(),key.userId());
            Object token=new Object();
            graceTokens.put(key,token);
            ScheduledFuture<?> task=taskScheduler.schedule(
                    ()->applyForfeit(key,token),
                    Instant.now().plus(reconnectGraceMs,ChronoUnit.MILLIS));
            if(task==null) {
                graceTokens.remove(key,token);
                throw new IllegalStateException("Unable to schedule Battle reconnect grace period.");
            }
            if(graceTokens.get(key)==token) {
                ScheduledFuture<?> previous=graceTasks.put(key,task);
                if(previous!=null) previous.cancel(false);
            } else {
                task.cancel(false);
            }
        }
    }

    private synchronized void applyForfeit(ConnectionKey key,Object token){
        if(graceTokens.remove(key,token)){
            graceTasks.remove(key);
            battleService.forfeitDisconnectedPlayer(key.matchId(),key.userId());
        }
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

    private record ConnectionKey(Long matchId,Long userId) {}
}
