package com.jeps.modules.battle.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.simp.stomp.StompCommand;
import com.jeps.modules.auth.model.CustomUserDetails;
import com.jeps.modules.auth.model.CustomOAuth2User;
import com.jeps.modules.battle.repository.BattleMatchPlayerRepository;
import com.jeps.modules.battle.repository.BattleRoomPlayerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Configuration
@RequiredArgsConstructor
public class BattleWebSocketSecurityConfig implements WebSocketMessageBrokerConfigurer {
    private final BattleRoomPlayerRepository roomPlayerRepository;
    private final BattleMatchPlayerRepository matchPlayerRepository;
    private static final Pattern ROOM_PATTERN=Pattern.compile("^/topic/battle/room\\.(\\d+)\\.event$");
    private static final Pattern MATCH_PATTERN=Pattern.compile("^/topic/battle/match\\.(\\d+)\\.(event|scores)$");

    private Long resolveUserId(StompHeaderAccessor accessor){
        Object identity=accessor.getUser();
        if(identity instanceof Authentication authentication) {
            identity=authentication.getPrincipal();
        }
        if(identity instanceof CustomUserDetails user) return user.getId();
        if(identity instanceof CustomOAuth2User user) return user.getId();
        if(accessor.getUser()!=null && accessor.getUser().getName()!=null) {
            try{return Long.valueOf(accessor.getUser().getName());}catch(NumberFormatException ignored){}
        }
        return null;
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor stompAccessor = StompHeaderAccessor.wrap(message);
                SimpMessageType type = stompAccessor.getMessageType();
                if (SimpMessageType.CONNECT.equals(type) || SimpMessageType.SUBSCRIBE.equals(type)) {
                    if (stompAccessor.getUser() == null) {
                        throw new IllegalStateException("Battle WebSocket requires authentication");
                    }
                }
                if (SimpMessageType.SUBSCRIBE.equals(type)) {
                    Long userId=resolveUserId(stompAccessor);
                    String destination=stompAccessor.getDestination();
                    if(userId==null){
                        throw new IllegalStateException("Battle WebSocket user is invalid");
                    }
                    Matcher room=ROOM_PATTERN.matcher(destination==null?"":destination);
                    if(room.matches()){
                        Long roomId=Long.valueOf(room.group(1));
                        boolean member=roomPlayerRepository.findByRoomIdAndUserId(roomId,userId)
                                .map(player->player.getLeftAt()==null)
                                .orElse(false);
                        if(!member){
                            throw new IllegalStateException("User is not a member of this room");
                        }
                    }
                    Matcher match=MATCH_PATTERN.matcher(destination==null?"":destination);
                    if(match.matches()){
                        Long matchId=Long.valueOf(match.group(1));
                        boolean participant=matchPlayerRepository.findByMatchIdAndUserId(matchId,userId).isPresent();
                        if(!participant){
                            throw new IllegalStateException("User is not a participant in this match");
                        }
                    }
                    if(!room.matches() && !match.matches()){
                        throw new IllegalStateException("Subscription destination is not allowed");
                    }
                }
                if (StompCommand.SEND.equals(stompAccessor.getCommand())) {
                    throw new IllegalStateException("Client-to-server STOMP commands are disabled");
                }
                return message;
            }
        });
    }
}
