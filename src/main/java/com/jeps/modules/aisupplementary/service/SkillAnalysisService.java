package com.jeps.modules.aisupplementary.service;

import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.SkillProfileDto;

public interface SkillAnalysisService {

    SkillProfileDto analyzeLearnerSkills(Long userId, Long resultId);

    default SkillProfileDto analyzeLearnerSkills(Long userId, Long resultId, Long courseId) {
        return analyzeLearnerSkills(userId, resultId, courseId, null);
    }

    SkillProfileDto analyzeLearnerSkills(Long userId, Long resultId, Long courseId, String courseLevel);

    default SkillProfileDto analyzeAndRecalibrateSkills(Long userId, Long courseId, Long fallbackResultId) {
        return analyzeAndRecalibrateSkills(userId, courseId, null, fallbackResultId);
    }

    SkillProfileDto analyzeAndRecalibrateSkills(Long userId, Long courseId, String courseLevel, Long fallbackResultId);
}
