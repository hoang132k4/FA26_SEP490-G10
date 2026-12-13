package com.jeps.modules.course.service.impl;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CourseService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional(readOnly = true)
public class CourseServiceImpl implements CourseService {

    private final CourseRepository courseRepository;
    private final LessonRepository lessonRepository;

    @Autowired
    public CourseServiceImpl(CourseRepository courseRepository, LessonRepository lessonRepository) {
        this.courseRepository = courseRepository;
        this.lessonRepository = lessonRepository;
    }

    @Override
    @Cacheable(value = "courseDetails", key = "#id")
    public Course getCourseById(Long id) {
        return courseRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy khóa học với mã ID: " + id));
    }

    @Override
    @Cacheable(value = "courses", key = "'other_' + #excludedId + '_' + (#level ?: 'ALL') + '_' + #limit")
    public List<Course> getOtherCourses(Long excludedId, String level, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return courseRepository.findByLevelAndStatus(level, "PUBLISHED").stream()
                .filter(course -> !Objects.equals(course.getId(), excludedId))
                .limit(limit)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Override
    @Cacheable(value = "lessons", key = "#courseId")
    public List<Lesson> getCourseLessons(Long courseId) {
        if (lessonRepository == null || courseId == null) {
            return List.of();
        }
        return lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId).stream()
                .filter(lesson -> lesson.getStatus() == null
                        || !"INACTIVE".equalsIgnoreCase(lesson.getStatus().trim()))
                .toList();
    }

    @Override
    public void populateVisibleLessonCounts(List<Course> courses) {
        if (courses == null || courses.isEmpty() || lessonRepository == null) {
            return;
        }
        java.util.Set<Long> courseIds = courses.stream()
                .filter(Objects::nonNull)
                .map(Course::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (courseIds.isEmpty()) {
            return;
        }
        Map<Long, Integer> counts = new java.util.HashMap<>();
        List<Object[]> rows = lessonRepository.countVisibleByCourseIds(courseIds);
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] instanceof Number courseId
                        && row[1] instanceof Number count) {
                    counts.put(courseId.longValue(), count.intValue());
                }
            }
        }
        courses.stream()
                .filter(c -> c != null && c.getId() != null)
                .forEach(course -> course.setVisibleLessonCount(counts.getOrDefault(course.getId(), 0)));
    }

    @Override
    public Map<String, List<Lesson>> groupLessonsBySection(List<Lesson> lessons) {
        if (lessons == null || lessons.isEmpty()) {
            return Map.of();
        }
        return lessons.stream()
                .collect(Collectors.groupingBy(
                        l -> (l.getSectionName() != null && !l.getSectionName().isBlank())
                                ? l.getSectionName()
                                : "Chương 1: Bài học căn bản",
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
    }
}
