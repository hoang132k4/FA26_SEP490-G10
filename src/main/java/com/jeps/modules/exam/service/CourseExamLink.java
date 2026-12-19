package com.jeps.modules.exam.service;

import com.jeps.modules.aisupplementary.service.LearnerVisibleLessons;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.manager.courses.service.CourseService;

import java.util.Comparator;
import java.util.List;

/** Liên kết dùng chung khi xét điều kiện, ghi tiến độ và tìm bài tiếp theo. */
public record CourseExamLink(Long courseId, Lesson target, List<Lesson> orderedLessons) {
    public static CourseExamLink resolve(Exam exam, LessonRepository repository) {
        Long courseId = exam.getCourseId();
        if (repository == null) return new CourseExamLink(courseId, null, List.of());
        if (courseId == null) {
            List<Lesson> linked = repository.findByExamId(exam.getExamId()).stream()
                    .filter(l -> l.getCourse() != null && l.getCourse().getId() != null).toList();
            if (linked.size() != 1) return new CourseExamLink(null, null, List.of());
            courseId = linked.get(0).getCourse().getId();
        }

        List<Lesson> lessons = repository.findByCourseIdOrderByOrderIndexAsc(courseId).stream()
                .sorted(Comparator.comparing(Lesson::getOrderIndex).thenComparing(Lesson::getId)).toList();
        List<Lesson> matches = lessons.stream().filter(l -> exam.getExamId().equals(l.getExamId())).toList();
        if (matches.isEmpty() && exam.getCourseId() != null) {
            String chapter = "MIDTERM".equalsIgnoreCase(exam.getExamType()) ? CourseService.MIDTERM_CHAPTER
                    : "FINAL".equalsIgnoreCase(exam.getExamType()) ? CourseService.FINAL_CHAPTER : null;
            if (chapter != null) {
                matches = lessons.stream().filter(LearnerVisibleLessons::isVisible)
                        .filter(l -> l.isExam() && l.getExamId() == null && chapter.equals(l.getSectionName()))
                        .toList();
            }
        }
        return new CourseExamLink(courseId, matches.size() == 1 ? matches.get(0) : null, lessons);
    }
}
