package com.jeps.modules.question.repository;

import com.jeps.modules.question.entity.QuestionAudioFile;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuestionAudioFileRepository extends JpaRepository<QuestionAudioFile, String> {
}
