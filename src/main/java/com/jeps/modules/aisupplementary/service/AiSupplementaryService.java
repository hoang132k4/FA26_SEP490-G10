package com.jeps.modules.aisupplementary.service;

import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.AiSupplementaryPageResponse;
import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.LearningRecommendationHistoryDto;

import java.util.List;

public interface AiSupplementaryService {

    AiSupplementaryPageResponse getAiSupplementaryOverview(String username);

    AiSupplementaryPageResponse getAiSupplementaryOverview(String username, Long courseId);

    String saveAcceptedAiPlan(String username, Long courseId, String planJson);

    List<LearningRecommendationHistoryDto> getRecommendationHistory(String username, Long courseId);
}
