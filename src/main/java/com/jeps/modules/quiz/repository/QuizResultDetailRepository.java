package com.jeps.modules.quiz.repository;

import com.jeps.modules.quiz.entity.QuizResultDetail;
import com.jeps.modules.quiz.entity.QuizResultDetailId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QuizResultDetailRepository extends JpaRepository<QuizResultDetail, QuizResultDetailId> {
    List<QuizResultDetail> findByQuizResultId(Long quizResultId);
}
