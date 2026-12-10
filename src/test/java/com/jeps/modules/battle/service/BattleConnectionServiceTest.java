package com.jeps.modules.battle.service;

import com.jeps.modules.auth.model.CustomUserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ScheduledFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BattleConnectionServiceTest {
    private static final long USER_ID = 42L;
    private static final long MATCH_ID = 101L;

    @Mock
    private BattleService battleService;
    @Mock
    private TaskScheduler taskScheduler;
    @InjectMocks
    private BattleConnectionService connectionService;

    private UsernamePasswordAuthenticationToken authentication;

    @BeforeEach
    void setUp() {
        CustomUserDetails principal = mock(CustomUserDetails.class);
        when(principal.getId()).thenReturn(USER_ID);
        authentication = new UsernamePasswordAuthenticationToken(principal, null, List.of());
        ReflectionTestUtils.setField(connectionService, "reconnectGraceMs", 30_000L);
    }

    @Test
    void disconnectOnlyAffectsMatchesSubscribedByThatSession() {
        when(taskScheduler.schedule(any(Runnable.class), any(Instant.class)))
                .thenReturn(mock(ScheduledFuture.class));
        subscribe("session-one", MATCH_ID, "event");
        disconnect("session-one");

        verify(battleService).markPlayerConnected(MATCH_ID, USER_ID);
        verify(battleService).markPlayerDisconnected(MATCH_ID, USER_ID);
        verify(battleService, never()).markPlayerDisconnected(202L, USER_ID);
        verify(taskScheduler).schedule(any(Runnable.class), any(Instant.class));
    }

    @Test
    void keepsPlayerConnectedWhileAnotherSessionStillSubscribesToTheMatch() {
        when(taskScheduler.schedule(any(Runnable.class), any(Instant.class)))
                .thenReturn(mock(ScheduledFuture.class));
        subscribe("session-one", MATCH_ID, "event");
        subscribe("session-two", MATCH_ID, "scores");

        disconnect("session-one");
        verify(battleService, never()).markPlayerDisconnected(MATCH_ID, USER_ID);
        verify(taskScheduler, never()).schedule(any(Runnable.class), any(Instant.class));

        disconnect("session-two");
        verify(battleService).markPlayerDisconnected(MATCH_ID, USER_ID);
        verify(taskScheduler).schedule(any(Runnable.class), any(Instant.class));
    }

    @Test
    void reconnectCancelsPendingForfeitForTheMatch() {
        ScheduledFuture<?> future = mock(ScheduledFuture.class);
        doReturn(future).when(taskScheduler).schedule(any(Runnable.class), any(Instant.class));
        subscribe("session-one", MATCH_ID, "event");
        disconnect("session-one");

        ArgumentCaptor<Runnable> scheduled = ArgumentCaptor.forClass(Runnable.class);
        verify(taskScheduler).schedule(scheduled.capture(), any(Instant.class));
        subscribe("session-two", MATCH_ID, "event");
        scheduled.getValue().run();

        verify(future).cancel(false);
        verify(battleService, times(2)).markPlayerConnected(MATCH_ID, USER_ID);
        verify(battleService, never()).forfeitDisconnectedPlayer(MATCH_ID, USER_ID);
    }

    private void subscribe(String sessionId, long matchId, String channel) {
        String destination = "/topic/battle/match." + matchId + "." + channel;
        Message<byte[]> message = message(StompCommand.SUBSCRIBE, sessionId, destination);
        connectionService.onSubscribe(new SessionSubscribeEvent(this, message, authentication));
    }

    private void disconnect(String sessionId) {
        Message<byte[]> message = message(StompCommand.DISCONNECT, sessionId, null);
        connectionService.onDisconnect(
                new SessionDisconnectEvent(this, message, sessionId, CloseStatus.NORMAL));
    }

    private Message<byte[]> message(StompCommand command, String sessionId, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setSessionId(sessionId);
        accessor.setDestination(destination);
        accessor.setUser(authentication);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
