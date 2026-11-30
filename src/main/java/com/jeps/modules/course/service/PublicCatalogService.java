package com.jeps.modules.course.service;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.reader.LearnerQuestionReader;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.JlptExamStructure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Comparator;

@Service
public class PublicCatalogService {

    private final CourseRepository courseRepository;
    private final ExamRepository examRepository;
    private final LearnerQuestionReader questionReader;

    public PublicCatalogService(CourseRepository courseRepository,
                                ExamRepository examRepository) {
        this(courseRepository, examRepository, null);
    }

    @Autowired
    public PublicCatalogService(CourseRepository courseRepository,
                                ExamRepository examRepository,
                                LearnerQuestionReader questionReader) {
        this.courseRepository = courseRepository;
        this.examRepository = examRepository;
        this.questionReader = questionReader;
    }

    @Cacheable(value = "courses", key = "(#level ?: '') + '_' + (#keyword ?: '')")
    public List<Course> findCourses(String level, String keyword) {
        String normalizedLevel = normalize(level);
        String normalizedKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);

        return courseRepository.findAll().stream()
                .filter(this::isPublic)
                .filter(course -> normalizedLevel.isEmpty()
                        || normalizedLevel.equals(normalize(course.getJlptLevel())))
                .filter(course -> normalizedKeyword.isEmpty()
                        || contains(course.getCourseTitle(), normalizedKeyword)
                        || contains(course.getDescription(), normalizedKeyword)
                        || contains(course.getJlptLevel(), normalizedKeyword))
                .toList();
    }

    @Cacheable(value = "courses", key = "'featured'")
    public List<Course> getFeaturedCourses() {
        return sortFeaturedCourses(courseRepository.findByFeaturedTrueOrderByCourseIdAsc());
    }

    @Cacheable(value = "courses", key = "'featured_' + (#level ?: 'ALL')")
    public List<Course> getFeaturedCourses(String level) {
        String normalizedLevel = normalize(level);

        return sortFeaturedCourses(courseRepository.findByFeaturedTrueOrderByCourseIdAsc().stream()
                .filter(course -> normalizedLevel.isEmpty()
                        || "ALL".equals(normalizedLevel)
                        || normalizedLevel.equals(normalize(course.getJlptLevel())))
                .toList());
    }

    private List<Course> sortFeaturedCourses(List<Course> courses) {
        if (courses == null) {
            return List.of();
        }

        return courses.stream()
                .filter(this::isPublic)
                .sorted(Comparator
                        .comparingInt((Course course) ->
                                course.getEnrollmentCount() != null ? course.getEnrollmentCount() : 0)
                        .reversed()
                        .thenComparing(Course::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    @Cacheable(value = "courseDetails", key = "#id")
    public Optional<Course> findCourse(Long id) {
        return courseRepository.findById(id).filter(this::isPublic);
    }

    public boolean isPublic(Course course) {
        if (course == null || course.getStatus() == null) {
            return false;
        }
        String s = course.getStatus().trim().toUpperCase(Locale.ROOT);
        return "PUBLISHED".equals(s) || "ACTIVE".equals(s) || "PUBLIC".equals(s);
    }

    @Cacheable(value = "exams", key = "'jlpt_mock_all'")
    public List<Exam> getJlptMockExams() {
        return examRepository.findByExamTypeIgnoreCase("JLPT_MOCK").stream()
                .filter(this::isExamPublic)
                .map(this::enrichExamMetadata)
                .toList();
    }

    public List<Exam> getJlptMockExams(String level) {
        String normalizedLevel = normalize(level);
        if (normalizedLevel.isEmpty() || "ALL".equals(normalizedLevel)) {
            return getJlptMockExams();
        }
        return getJlptMockExams().stream()
                .filter(exam -> normalizedLevel.equals(normalize(exam.getJlptLevel())))
                .toList();
    }

    @Cacheable(value = "exams", key = "'jlpt_mock_' + #id")
    public Optional<Exam> findJlptMockExam(Long id) {
        return examRepository.findById(id)
                .filter(exam -> "JLPT_MOCK".equalsIgnoreCase(exam.getExamType()))
                .filter(this::isExamPublic)
                .map(this::enrichExamMetadata);
    }

    private Exam enrichExamMetadata(Exam exam) {
        if (exam == null) {
            return null;
        }
        int actualCount = exam.getTotalQuestions() != null ? exam.getTotalQuestions() : 0;
        if (questionReader != null && exam.getExamId() != null) {
            long linkedCount = questionReader.countQuestionsByExamId(exam.getExamId());
            if (linkedCount > 0 || actualCount == 0) {
                actualCount = (int) linkedCount;
            }
        }
        int standardPassingScore = JlptExamStructure.of(exam.getJlptLevel()).passingScore();
        Exam enriched = new Exam(
                exam.getExamId(),
                exam.getExamTitle(),
                exam.getExamType(),
                exam.getJlptLevel(),
                exam.getDurationMinutes(),
                actualCount,
                standardPassingScore,
                exam.getStatus(),
                exam.getDescription(),
                exam.getCourseId()
        );
        enriched.setTotalPoints(JlptExamStructure.TOTAL_SCORE);
        enriched.setLanguageQuestions(exam.getLanguageQuestions());
        enriched.setReadingQuestions(exam.getReadingQuestions());
        enriched.setListeningQuestions(exam.getListeningQuestions());
        return enriched;
    }

    private boolean isExamPublic(Exam exam) {
        if (exam == null || exam.getStatus() == null) {
            return false;
        }
        String s = exam.getStatus().trim().toUpperCase(Locale.ROOT);
        return "PUBLISHED".equals(s) || "ACTIVE".equals(s);
    }

    private boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
