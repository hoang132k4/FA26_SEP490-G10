package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleRoom;
import com.jeps.modules.battle.entity.BattleRoomPlayer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class BattleRoomPlayerRepository {
    private final BattleRoomRepository roomRepository;

    @Transactional(readOnly = true)
    public List<BattleRoomPlayer> findByRoomIdAndLeftAtIsNull(Long roomId) {
        List<BattleRoomPlayer> players = roomRepository.findById(roomId)
                .map(BattleRoom::getParticipantsData)
                .orElseGet(List::of)
                .stream()
                .filter(player -> player.getLeftAt() == null)
                .toList();
        return new ArrayList<>(players);
    }

    @Transactional(readOnly = true)
    public List<BattleRoomPlayer> findByUserIdAndLeftAtIsNull(Long userId) {
        return new ArrayList<>(roomRepository.findActiveRoomsForParticipant(userId).stream()
                .flatMap(room -> participants(room).stream())
                .filter(player -> userId.equals(player.getUserId()) && player.getLeftAt() == null)
                .toList());
    }

    @Transactional(readOnly = true)
    public Optional<BattleRoomPlayer> findByRoomIdAndUserId(Long roomId, Long userId) {
        return roomRepository.findById(roomId)
                .stream()
                .flatMap(room -> participants(room).stream())
                .filter(player -> userId.equals(player.getUserId()))
                .findFirst();
    }

    @Transactional
    public BattleRoomPlayer save(BattleRoomPlayer player) {
        BattleRoom room = roomRepository.findByRoomIdForUpdate(player.getRoomId())
                .orElseThrow(() -> new IllegalStateException("Battle room does not exist."));
        List<BattleRoomPlayer> players = new ArrayList<>(participants(room));
        players.removeIf(existing -> player.getUserId().equals(existing.getUserId()));
        players.add(player);
        room.setParticipantsData(players);
        roomRepository.save(room);
        return player;
    }

    private static List<BattleRoomPlayer> participants(BattleRoom room) {
        return room.getParticipantsData() == null ? List.of() : room.getParticipantsData();
    }
}
