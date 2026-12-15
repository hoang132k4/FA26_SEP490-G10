package com.jeps.modules.battle.config;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
import com.jeps.modules.battle.entity.BattleRoomPlayer;
import com.jeps.modules.battle.repository.BattleMatchPlayerRepository;
import com.jeps.modules.battle.repository.BattleRoomPlayerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class BattleWebSocketAuthorizationInterceptor implements ChannelInterceptor {
    private static final Pattern ROOM_DESTINATION =
            Pattern.compile("^/topic/battle/room\\.(\\d+)\\.event$");
    private static final Pattern MATCH_DESTINATION =
            Pattern.compile("^/topic/battle/match\\.(\\d+)\\.(event|scores)$");

    private final BattleRoomPlayerRepository roomPlayerRepository;
    private final BattleMatchPlayerRepository matchPlayerRepository;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        SimpMessageType messageType=accessor.getMessageType();
        if(StompCommand.SEND.equals(accessor.getCommand())) {
            throw new AccessDeniedException("Client-to-server Battle STOMP messages are disabled.");
        }
        if((SimpMessageType.CONNECT.equals(messageType)||SimpMessageType.SUBSCRIBE.equals(messageType))
                && accessor.getUser()==null) {
            throw new AccessDeniedException("Cần đăng nhập để kết nối Battle WebSocket.");
        }
        if(messageType!=SimpMessageType.SUBSCRIBE) {
            return message;
        }

        String destination = accessor.getDestination();
        if(destination==null) {
            throw new AccessDeniedException("Battle subscription destination is required.");
        }
        Long userId = authenticatedUserId(accessor.getUser());
        Matcher roomMatcher = ROOM_DESTINATION.matcher(destination);
        if (roomMatcher.matches()) {
            BattleRoomPlayer membership = roomPlayerRepository
                    .findByRoomIdAndUserId(Long.valueOf(roomMatcher.group(1)), userId)
                    .orElseThrow(() -> new AccessDeniedException("Bạn không thuộc phòng này."));
            if (membership.getLeftAt() != null) {
                throw new AccessDeniedException("Bạn đã rời phòng này.");
            }
            return message;
        }

        Matcher matchMatcher = MATCH_DESTINATION.matcher(destination);
        if (matchMatcher.matches()) {
            boolean isParticipant = matchPlayerRepository
                    .findByMatchIdAndUserId(Long.valueOf(matchMatcher.group(1)), userId)
                    .isPresent();
            if (!isParticipant) {
                throw new AccessDeniedException("Bạn không thuộc trận đấu này.");
            }
            return message;
        }

        throw new AccessDeniedException("Không được phép subscribe Battle destination này.");
    }

    private Long authenticatedUserId(Principal principal) {
        Object identity = principal instanceof Authentication authentication
                ? authentication.getPrincipal()
                : principal;
        try {
            return AuthenticatedUserIdResolver.requireId(identity);
        } catch (RuntimeException exception) {
            throw new AccessDeniedException("Cần đăng nhập để subscribe Battle.", exception);
        }
    }
}
