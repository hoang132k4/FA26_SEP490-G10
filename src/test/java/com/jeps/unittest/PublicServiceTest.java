package com.jeps.unittest;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.service.PublicCatalogService;
import com.jeps.modules.exam.reader.LearnerQuestionReader;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.unittest.support.Fx;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet PublicService (PublicCatalogService). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PublicServiceTest {

    @Mock CourseRepository courses;
    @Mock ExamRepository exams;
    @Mock LearnerQuestionReader reader;
    @Mock CourseRegistrationRepository registrations;
    PublicCatalogService service;

    @BeforeEach
    void setUp() {
        service = new PublicCatalogService(courses, exams, reader, registrations);
    }

    private static Course course(long id, String title, String level, String status) {
        return Fx.course(id, title, level, status);
    }

    private void repo(Course... list) {
        when(courses.findAll()).thenReturn(new ArrayList<>(List.of(list)));
    }

    private static List<Long> ids(List<Course> list) {
        return list.stream().map(Course::getId).toList();
    }

    private static Course status(String s) {
        return course(1, "C", "N5", s);
    }

    // ---------- featured ----------

    @Test
    @DisplayName("UTC_PUBS_001 featured published course")
    void UTC_PUBS_001() {
        Course c = course(1, "N5 Cơ bản", "N5", "PUBLISHED");
        c.setFeatured(true);
        repo(c);
        assertThat(service.getFeaturedCourses()).containsExactly(c);
    }

    @Test
    @DisplayName("UTC_PUBS_002 draft excluded")
    void UTC_PUBS_002() {
        Course pub = course(1, "Pub", "N5", "PUBLISHED");
        Course draft = course(2, "Draft", "N5", "DRAFT");
        pub.setFeatured(true);
        draft.setFeatured(true);
        repo(pub, draft);
        assertThat(service.getFeaturedCourses()).containsExactly(pub);
    }

    // ---------- findCourses ----------

    @Test
    @DisplayName("UTC_PUBS_003 only public statuses")
    void UTC_PUBS_003() {
        repo(course(1, "A", "N5", "PUBLISHED"), course(2, "B", "N5", "ACTIVE"), course(3, "C", "N5", "public"),
                course(4, "D", "N5", "DRAFT"), course(5, "E", "N5", "ARCHIVED"));
        assertThat(ids(service.findCourses("", ""))).containsExactly(1L, 2L, 3L);
    }

    // ---------- findCourse ----------

    @Test
    @DisplayName("UTC_PUBS_004 published course")
    void UTC_PUBS_004() {
        Course c = course(9, "A", "N5", "PUBLISHED");
        when(courses.findById(9L)).thenReturn(Optional.of(c));
        assertThat(service.findCourse(9L)).containsSame(c);
    }

    @Test
    @DisplayName("UTC_PUBS_005 draft course")
    void UTC_PUBS_005() {
        when(courses.findById(9L)).thenReturn(Optional.of(course(9, "A", "N5", "DRAFT")));
        assertThat(service.findCourse(9L)).isEmpty();
    }

    // ---------- isPublic ----------

    @Test @DisplayName("UTC_PUBS_006 PUBLISHED") void UTC_PUBS_006() { assertThat(service.isPublic(status("PUBLISHED"))).isTrue(); }
    @Test @DisplayName("UTC_PUBS_007 DRAFT") void UTC_PUBS_007() { assertThat(service.isPublic(status("DRAFT"))).isFalse(); }
}
