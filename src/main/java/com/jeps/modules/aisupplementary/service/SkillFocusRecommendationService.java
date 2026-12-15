package com.jeps.modules.aisupplementary.service;

import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.LessonSkillFocusDto;
import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.SkillProfileDto;
import com.jeps.modules.course.entity.Lesson;

import java.util.List;

public interface SkillFocusRecommendationService {

    LessonSkillFocusDto recommendFocus(Lesson lesson, SkillProfileDto profile);

    List<LessonSkillFocusDto> recommendFocusBatch(List<Lesson> lessons, SkillProfileDto profile);
}
