package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleMatchPlayer;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Repository
@RequiredArgsConstructor
public class BattleMatchPlayerRepository {
    private final BattleMatchRepository matchRepository;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public List<BattleMatchPlayer> findByMatchId(Long matchId) {
        return new ArrayList<>(matchRepository.findById(matchId)
                .map(BattleMatch::getPlayersData)
                .orElseGet(List::of));
    }

    @Transactional(readOnly = true)
    public List<BattleMatchPlayer> findByMatchIdIn(Collection<Long> matchIds) {
        Set<Long> requestedIds = new HashSet<>(matchIds);
        return new ArrayList<>(matchRepository.findAllById(requestedIds).stream()
                .flatMap(match -> players(match).stream())
                .toList());
    }

    @Transactional(readOnly = true)
    public Optional<BattleMatchPlayer> findByMatchIdAndUserId(Long matchId, Long userId) {
        return findByMatchId(matchId).stream()
                .filter(player -> userId.equals(player.getUserId()))
                .findFirst();
    }

    @Transactional(readOnly = true)
    public List<BattleMatchPlayer> findByUserId(Long userId) {
        return new ArrayList<>(matchRepository.findAll().stream()
                .flatMap(match -> players(match).stream())
                .filter(player -> userId.equals(player.getUserId()))
                .toList());
    }

    @Transactional
    public BattleMatchPlayer save(BattleMatchPlayer player) {
        saveAll(List.of(player));
        return player;
    }

    @Transactional
    public BattleMatchPlayer saveAnswerStats(BattleMatchPlayer player) {
        Long matchId=player.getMatchId();
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId)
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        List<BattleMatchPlayer> players=new ArrayList<>(players(match));
        players.removeIf(existing->Objects.equals(player.getUserId(),existing.getUserId()));
        players.add(player);
        match.setPlayersData(players);
        matchRepository.saveAndFlush(match);
        return player;
    }

    @Transactional
    public List<BattleMatchPlayer> saveAll(List<BattleMatchPlayer> playersToSave) {
        if(playersToSave.isEmpty()) return List.of();
        Long matchId=playersToSave.get(0).getMatchId();
        BattleMatch match = matchRepository.findForUpdateByMatchId(matchId)
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        List<BattleMatchPlayer> players = new ArrayList<>(players(match));
        for(BattleMatchPlayer player:playersToSave) {
            if(!Objects.equals(matchId,player.getMatchId())) {
                throw new IllegalArgumentException("All Battle players must belong to the same match.");
            }
            players.removeIf(existing -> player.getUserId().equals(existing.getUserId()));
            players.add(player);
        }
        match.setPlayersData(players);
        return playersToSave;
    }

    private static List<BattleMatchPlayer> players(BattleMatch match) {
        return match.getPlayersData() == null ? List.of() : match.getPlayersData();
    }
}
