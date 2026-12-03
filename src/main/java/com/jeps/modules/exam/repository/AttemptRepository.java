package com.jeps.modules.exam.repository;

import com.jeps.modules.exam.entity.Attempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AttemptRepository extends JpaRepository<Attempt, Long> {

    Optional<Attempt> findTopByUserIdAndExamIdAndStatusOrderByStartedAtDesc(Long userId, Long examId, String status);
}
