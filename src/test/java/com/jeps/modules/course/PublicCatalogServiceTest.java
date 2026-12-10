package com.jeps.modules.course;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.service.PublicCatalogService;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.repository.ExamRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PublicCatalogServiceTest {

    @Mock
    private CourseRepository courseRepository;
    @Mock
    private CourseRegistrationRepository registrationRepository;
    @Mock
    private ExamRepository examRepository;

    private PublicCatalogService catalogService;

    @BeforeEach
    void setUp() {
        catalogService = new PublicCatalogService(courseRepository, examRepository, null, registrationRepository);
    }

    @Test
    void findCoursesNormalizesLevelAndKeywordAndExcludesNonPublicStatuses() {
        Course grammarCourse = course(1L, "Grammar Sprint", "N4", " PUBLISHED ", "JLPT grammar basics");
        Course activeCourse = course(2L, "N5 Review", "N5", "active", "Reading practice");
        Course publicCourse = course(3L, "Kanji Drills", "N4", "PUBLIC", "Writing practice");
        Course draftCourse = course(4L, "Grammar Draft", "N4", "DRAFT", "JLPT grammar");
        Course missingStatus = course(5L, "Grammar Without Status", "N4", null, "JLPT grammar");
        when(courseRepository.findAll()).thenReturn(
                List.of(grammarCourse, activeCourse, publicCourse, draftCourse, missingStatus));

        assertThat(catalogService.findCourses(" n4 ", " GRAMMAR "))
                .containsExactly(grammarCourse);
        assertThat(catalogService.findCourses(null, " n5 "))
                .containsExactly(activeCourse);
        assertThat(catalogService.findCourses("N4", "n4"))
                .containsExactly(grammarCourse, publicCourse);
        assertThat(catalogService.findCourses(null, null))
                .containsExactly(grammarCourse, activeCourse, publicCourse);
    }

    @Test
    void featuredCoursesIgnoreFeaturedFlagAndSortByActualEligibleRegistrations() {
        List<Course> courses = new ArrayList<>();
        courses.add(course(1L, "Draft", "N5", "DRAFT", null));
        for (long id = 2L; id <= 8L; id++) {
            courses.add(course(id, "Course " + id, "N5", id == 2L ? " active " : "PUBLISHED", null));
        }
        courses.forEach(course -> course.setFeatured(false));
        courses.get(1).setEnrollmentCount(999);
        when(courseRepository.findAll()).thenReturn(courses);
        when(registrationRepository.countEligibleByCourseIds(anyCollection())).thenReturn(List.of(
                new Object[]{2L, 25L},
                new Object[]{3L, 80L},
                new Object[]{4L, 10L},
                new Object[]{5L, 80L},
                new Object[]{6L, 40L},
                new Object[]{7L, 5L},
                new Object[]{8L, 60L}));

        List<Course> result = catalogService.getFeaturedCourses();
        assertThat(result)
                .hasSize(6)
                .extracting(Course::getId)
                .containsExactly(3L, 5L, 8L, 6L, 2L, 4L);
        assertThat(result)
                .extracting(Course::getRegisteredLearnerCount)
                .containsExactly(80L, 80L, 60L, 40L, 25L, 10L);
    }

    @Test
    void findCourseReturnsOnlyPublicCourses() {
        Course published = course(9L, "Published course", "N3", "published", null);
        Course archived = course(10L, "Archived course", "N3", "ARCHIVED", null);
        when(courseRepository.findById(9L)).thenReturn(Optional.of(published));
        when(courseRepository.findById(10L)).thenReturn(Optional.of(archived));

        assertThat(catalogService.findCourse(9L)).contains(published);
        assertThat(catalogService.findCourse(10L)).isEmpty();
    }

    @Test
    void jlptMockExamListUsesMockExamTypeAndPublicStatusesOnly() {
        Exam published = exam(1L, "JLPT_MOCK", " PUBLISHED ");
        Exam active = exam(2L, "jlpt_mock", "active");
        Exam draft = exam(3L, "JLPT_MOCK", "DRAFT");
        Exam missingStatus = exam(4L, "JLPT_MOCK", null);
        when(examRepository.findByExamTypeIgnoreCase("JLPT_MOCK"))
                .thenReturn(java.util.Arrays.asList(published, active, draft, missingStatus, null));

        assertThat(catalogService.getJlptMockExams()).containsExactly(published, active);
        verify(examRepository).findByExamTypeIgnoreCase("JLPT_MOCK");
    }

    @Test
    void findJlptMockExamRejectsWrongTypeAndUnpublishedExam() {
        Exam mockExam = exam(11L, "jlpt_mock", "ACTIVE");
        Exam courseExam = exam(12L, "FINAL", "PUBLISHED");
        Exam draftMock = exam(13L, "JLPT_MOCK", "DRAFT");
        when(examRepository.findById(11L)).thenReturn(Optional.of(mockExam));
        when(examRepository.findById(12L)).thenReturn(Optional.of(courseExam));
        when(examRepository.findById(13L)).thenReturn(Optional.of(draftMock));

        assertThat(catalogService.findJlptMockExam(11L)).contains(mockExam);
        assertThat(catalogService.findJlptMockExam(12L)).isEmpty();
        assertThat(catalogService.findJlptMockExam(13L)).isEmpty();
    }

    @Test
    void getFeaturedCoursesIncludesPublicCourseEvenWhenNotFeatured() {
        Course popular = course(20L, "Popular N5", "N5", "PUBLISHED", null);
        popular.setFeatured(false);
        when(courseRepository.findAll()).thenReturn(List.of(popular));

        assertThat(catalogService.getFeaturedCourses()).containsExactly(popular);
        assertThat(popular.getRegisteredLearnerCount()).isZero();
    }

    @Test
    void getFeaturedCoursesFiltersBySelectedLevelBeforeSorting() {
        Course n5First = course(20L, "Featured N5 1", "N5", "PUBLISHED", null);
        Course n5Second = course(21L, "Featured N5 2", "n5", "ACTIVE", null);
        Course n4 = course(22L, "Featured N4", "N4", "PUBLISHED", null);
        when(courseRepository.findAll())
                .thenReturn(List.of(n5First, n5Second, n4));
        when(registrationRepository.countEligibleByCourseIds(anyCollection())).thenReturn(List.of(
                new Object[]{20L, 30L},
                new Object[]{21L, 60L},
                new Object[]{22L, 100L}));

        assertThat(catalogService.getFeaturedCourses("N5"))
                .extracting(Course::getId)
                .containsExactly(21L, 20L);
    }

    @Test
    void getFeaturedCoursesReturnsEmptyWhenNoPublicCoursesExist() {
        when(courseRepository.findAll()).thenReturn(List.of());

        assertThat(catalogService.getFeaturedCourses()).isEmpty();
    }

    @Test
    void findCoursesWithoutFiltersReturnsOnlyPublicCourses() {
        Course published = course(21L, "Published", "N5", "PUBLISHED", null);
        Course draft = course(22L, "Draft", "N5", "DRAFT", null);
        when(courseRepository.findAll()).thenReturn(List.of(published, draft));

        assertThat(catalogService.findCourses("", "")).containsExactly(published);
    }

    @Test
    void findCoursesNullFiltersBehaveLikeNoFilter() {
        Course published = course(23L, "Published", "N4", "PUBLIC", null);
        when(courseRepository.findAll()).thenReturn(List.of(published));

        assertThat(catalogService.findCourses(null, null)).containsExactly(published);
    }

    @Test
    void populateRegisteredLearnerCountsUsesEligibleRegistrationsAndDefaultsToZero() {
        Course enrolled = course(24L, "Enrolled", "N4", "PUBLISHED", null);
        Course notEnrolled = course(25L, "Not enrolled", "N5", "PUBLISHED", null);
        when(registrationRepository.countEligibleByCourseIds(anyCollection()))
                .thenReturn(java.util.Collections.singletonList(new Object[]{24L, 7L}));

        catalogService.populateRegisteredLearnerCounts(List.of(enrolled, notEnrolled));

        assertThat(enrolled.getRegisteredLearnerCount()).isEqualTo(7L);
        assertThat(notEnrolled.getRegisteredLearnerCount()).isZero();
    }

    @Test
    void findCoursesLevelFilterIsCaseInsensitiveAndTrimmed() {
        Course n4 = course(24L, "N4", "n4", "ACTIVE", null);
        Course n5 = course(25L, "N5", "N5", "PUBLISHED", null);
        when(courseRepository.findAll()).thenReturn(List.of(n4, n5));

        assertThat(catalogService.findCourses(" n4 ", "")).containsExactly(n4);
    }

    @Test
    void findCoursesKeywordMatchesTitle() {
        Course matching = course(26L, "Kanji Master", "N4", "PUBLISHED", null);
        Course other = course(27L, "Grammar", "N4", "PUBLISHED", null);
        when(courseRepository.findAll()).thenReturn(List.of(matching, other));

        assertThat(catalogService.findCourses("", " KANJI ")).containsExactly(matching);
    }

    @Test
    void findCoursesKeywordMatchesShortDescription() {
        Course matching = course(28L, "Listening", "N4", "PUBLISHED", "Daily listening practice");
        when(courseRepository.findAll()).thenReturn(List.of(matching));

        assertThat(catalogService.findCourses("", "listening practice")).containsExactly(matching);
    }

    @Test
    void findCoursesKeywordMatchesFullDescriptionWhenShortDescriptionIsBlank() {
        Course matching = Course.builder()
                .title("Reading")
                .level("N3")
                .status("PUBLISHED")
                .shortDescription(" ")
                .fullDescription("Advanced reading comprehension")
                .build();
        matching.setId(29L);
        when(courseRepository.findAll()).thenReturn(List.of(matching));

        assertThat(catalogService.findCourses("", "comprehension")).containsExactly(matching);
    }

    @Test
    void findCoursesKeywordMatchesJlptLevel() {
        Course matching = course(30L, "Practice", "N3", "PUBLISHED", null);
        Course other = course(31L, "Practice", "N5", "PUBLISHED", null);
        when(courseRepository.findAll()).thenReturn(List.of(matching, other));

        assertThat(catalogService.findCourses("", "n3")).containsExactly(matching);
    }

    @Test
    void findCoursesCombinesLevelAndKeyword() {
        Course matching = course(32L, "Kanji drills", "N5", "PUBLISHED", null);
        Course wrongLevel = course(33L, "Kanji drills", "N4", "PUBLISHED", null);
        Course wrongKeyword = course(34L, "Grammar", "N5", "PUBLISHED", null);
        when(courseRepository.findAll()).thenReturn(List.of(matching, wrongLevel, wrongKeyword));

        assertThat(catalogService.findCourses("N5", "kanji")).containsExactly(matching);
    }

    @Test
    void findCoursesWithNoMatchingFilterReturnsEmpty() {
        when(courseRepository.findAll()).thenReturn(List.of(course(35L, "N5", "N5", "PUBLISHED", null)));

        assertThat(catalogService.findCourses("N1", "")).isEmpty();
    }

    @Test
    void findCourseReturnsPublishedCourse() {
        Course published = course(36L, "Published", "N5", "PUBLISHED", null);
        when(courseRepository.findById(36L)).thenReturn(Optional.of(published));

        assertThat(catalogService.findCourse(36L)).contains(published);
    }

    @Test
    void findCourseHidesDraftCourse() {
        when(courseRepository.findById(37L))
                .thenReturn(Optional.of(course(37L, "Draft", "N5", "DRAFT", null)));

        assertThat(catalogService.findCourse(37L)).isEmpty();
    }

    @Test
    void findCourseReturnsEmptyForUnknownId() {
        when(courseRepository.findById(404L)).thenReturn(Optional.empty());

        assertThat(catalogService.findCourse(404L)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLISHED", "ACTIVE", "PUBLIC", " published ", "Active"})
    void isPublicReturnsTrueForPublicStatuses(String status) {
        assertThat(catalogService.isPublic(course(38L, "Course", "N5", status, null))).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "DRAFT", "ARCHIVED", "INACTIVE"})
    void isPublicReturnsFalseForNonPublicStatuses(String status) {
        assertThat(catalogService.isPublic(course(39L, "Course", "N5", status, null))).isFalse();
    }

    @Test
    void isPublicReturnsFalseForNullCourse() {
        assertThat(catalogService.isPublic(null)).isFalse();
    }

    private static Course course(Long id, String title, String level, String status, String description) {
        Course course = Course.builder()
                .title(title)
                .level(level)
                .status(status)
                .shortDescription(description)
                .build();
        course.setId(id);
        return course;
    }

    private static Exam exam(Long id, String type, String status) {
        Exam exam = new Exam(id, "Exam " + id, type, "N5", 60, 100, 60, status, null);
        return exam;
    }
}
