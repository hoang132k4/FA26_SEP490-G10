package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleTeamMember;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class BattleTeamMemberRepository {
    private final BattleMatchRepository matchRepository;

    @Transactional(readOnly = true)
    public List<BattleTeamMember> findByMatchId(Long matchId) {
        return matchRepository.findById(matchId)
                .map(BattleMatch::getTeamMembersData)
                .orElseGet(List::of);
    }

    @Transactional
    public BattleTeamMember save(BattleTeamMember member) {
        BattleMatch match = matchRepository.findForUpdateByMatchId(member.getMatchId())
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        List<BattleTeamMember> members = new ArrayList<>(
                match.getTeamMembersData() == null ? List.of() : match.getTeamMembersData());
        members.removeIf(existing -> member.getUserId().equals(existing.getUserId()));
        members.add(member);
        match.setTeamMembersData(members);
        matchRepository.save(match);
        return member;
    }
}
