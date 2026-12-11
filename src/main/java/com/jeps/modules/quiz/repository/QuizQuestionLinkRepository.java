package com.jeps.modules.quiz.repository;

import com.jeps.modules.quiz.entity.QuizQuestion;
import com.jeps.modules.quiz.entity.QuizQuestionId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QuizQuestionLinkRepository extends JpaRepository<QuizQuestion, QuizQuestionId> {
    List<QuizQuestion> findByQuizIdOrderByQuestionOrderAsc(Long quizId);
    void deleteByQuizId(Long quizId);
}
