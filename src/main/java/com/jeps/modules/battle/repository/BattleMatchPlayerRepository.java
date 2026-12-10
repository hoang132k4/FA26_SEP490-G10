package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleMatchPlayer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
@RequiredArgsConstructor
public class BattleMatchPlayerRepository {
    private final BattleMatchRepository matchRepository;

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
        BattleMatch match = matchRepository.findForUpdateByMatchId(player.getMatchId())
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        List<BattleMatchPlayer> players = new ArrayList<>(players(match));
        players.removeIf(existing -> player.getUserId().equals(existing.getUserId()));
        players.add(player);
        match.setPlayersData(players);
        matchRepository.save(match);
        return player;
    }

    private static List<BattleMatchPlayer> players(BattleMatch match) {
        return match.getPlayersData() == null ? List.of() : match.getPlayersData();
    }
}
