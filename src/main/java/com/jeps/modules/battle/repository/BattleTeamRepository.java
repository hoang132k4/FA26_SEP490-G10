package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleTeam;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class BattleTeamRepository {
    private final BattleMatchRepository matchRepository;

    @Transactional(readOnly = true)
    public List<BattleTeam> findByMatchIdOrderByTeamNumberAsc(Long matchId) {
        List<BattleTeam> teams = matchRepository.findById(matchId)
                .map(BattleMatch::getTeamsData)
                .orElseGet(List::of)
                .stream()
                .sorted(Comparator.comparing(BattleTeam::getTeamNumber))
                .toList();
        return new ArrayList<>(teams);
    }

    @Transactional(readOnly = true)
    public Optional<BattleTeam> findByMatchIdAndTeamId(Long matchId, Long teamId) {
        return findByMatchIdOrderByTeamNumberAsc(matchId).stream()
                .filter(team -> teamId.equals(team.getTeamId()))
                .findFirst();
    }

    @Transactional
    public BattleTeam save(BattleTeam team) {
        BattleMatch match = matchRepository.findForUpdateByMatchId(team.getMatchId())
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        if (team.getTeamId() == null) {
            team.setTeamId(team.getTeamNumber().longValue());
        }
        List<BattleTeam> teams = new ArrayList<>(
                match.getTeamsData() == null ? List.of() : match.getTeamsData());
        teams.removeIf(existing -> team.getTeamId().equals(existing.getTeamId()));
        teams.add(team);
        match.setTeamsData(teams);
        matchRepository.save(match);
        return team;
    }
}
