package com.jeps.modules.aisupplementary.service;

import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.LessonProgressMapDto;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;

import java.util.List;
import java.util.Set;

public interface LessonProgressService {

    LessonProgressMapDto getLessonProgress(Long userId, Long courseId);

    boolean markLessonCompleted(Long userId, Long courseId, Long lessonId);

    boolean isLessonCompleted(Long userId, Long courseId, Long lessonId, int lessonOrderIndex, int totalCourseLessons, int registrationProgressPercent);

    Set<Long> getCompletedLessonIds(Long userId, Long courseId, List<Lesson> courseLessons, int progressPercent);

    Set<Long> getCompletedLessonIds(Long userId, Long courseId);

    Set<Long> getCompletedLessonIds(Long userId, Long courseId, List<Lesson> allCourseLessons, CourseRegistration registration);
}
