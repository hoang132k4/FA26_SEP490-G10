package com.jeps.modules.battle.config;

import com.jeps.modules.auth.model.CustomUserDetails;
import com.jeps.modules.battle.entity.BattleMatchPlayer;
import com.jeps.modules.battle.repository.BattleMatchPlayerRepository;
import com.jeps.modules.battle.repository.BattleRoomPlayerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BattleWebSocketAuthorizationInterceptorTest {
    private static final long USER_ID=42L;
    private static final long MATCH_ID=101L;

    @Mock private BattleRoomPlayerRepository roomPlayerRepository;
    @Mock private BattleMatchPlayerRepository matchPlayerRepository;

    private BattleWebSocketAuthorizationInterceptor interceptor;
    private UsernamePasswordAuthenticationToken authentication;

    @BeforeEach
    void setUp() {
        CustomUserDetails principal=mock(CustomUserDetails.class);
        authentication=new UsernamePasswordAuthenticationToken(principal,null,List.of());
        interceptor=new BattleWebSocketAuthorizationInterceptor(roomPlayerRepository,matchPlayerRepository);
    }

    @Test
    void allowsAuthenticatedMatchMemberToSubscribe() {
        stubAuthenticatedUserId();
        when(matchPlayerRepository.findByMatchIdAndUserId(MATCH_ID,USER_ID))
                .thenReturn(Optional.of(mock(BattleMatchPlayer.class)));
        Message<byte[]> message=message(StompCommand.SUBSCRIBE,authentication,
                "/topic/battle/match."+MATCH_ID+".event");

        assertNotNull(interceptor.preSend(message,null));
        verify(matchPlayerRepository).findByMatchIdAndUserId(MATCH_ID,USER_ID);
    }

    @Test
    void rejectsNonMemberAndUnknownBattleDestinations() {
        stubAuthenticatedUserId();
        when(matchPlayerRepository.findByMatchIdAndUserId(MATCH_ID,USER_ID))
                .thenReturn(Optional.empty());

        assertThrows(AccessDeniedException.class,()->interceptor.preSend(
                message(StompCommand.SUBSCRIBE,authentication,
                        "/topic/battle/match."+MATCH_ID+".event"),null));
        assertThrows(AccessDeniedException.class,()->interceptor.preSend(
                message(StompCommand.SUBSCRIBE,authentication,"/topic/battle/other"),null));
    }

    @Test
    void rejectsAnonymousConnectAndClientSend() {
        assertThrows(AccessDeniedException.class,()->interceptor.preSend(
                message(StompCommand.CONNECT,null,null),null));
        assertThrows(AccessDeniedException.class,()->interceptor.preSend(
                message(StompCommand.SEND,authentication,"/app/battle/answer"),null));
    }

    private Message<byte[]> message(StompCommand command,java.security.Principal user,String destination) {
        StompHeaderAccessor accessor=StompHeaderAccessor.create(command);
        accessor.setUser(user);
        accessor.setDestination(destination);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0],accessor.getMessageHeaders());
    }

    private void stubAuthenticatedUserId() {
        when(((CustomUserDetails)authentication.getPrincipal()).getId()).thenReturn(USER_ID);
    }
}
