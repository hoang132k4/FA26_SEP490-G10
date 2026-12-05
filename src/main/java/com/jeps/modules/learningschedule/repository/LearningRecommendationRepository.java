package com.jeps.modules.learningschedule.repository;

import com.jeps.modules.learningschedule.entity.LearningRecommendation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface LearningRecommendationRepository extends JpaRepository<LearningRecommendation, Long> {
    List<LearningRecommendation> findTop10ByUserIdAndCourseIdOrderByCreatedAtDesc(Long userId, Long courseId);
}
