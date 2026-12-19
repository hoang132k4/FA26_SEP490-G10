package com.jeps.unittest;

import com.jeps.common.config.CacheConfig;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.PublicCatalogService;
import com.jeps.modules.course.service.impl.CourseServiceImpl;
import com.jeps.modules.exam.reader.LearnerQuestionReader;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ActiveProfiles("test")
@SpringJUnitConfig({CacheConfig.class, PublicCatalogService.class, CourseServiceImpl.class, CourseService.class})
@MockBean({ExamRepository.class, LearnerQuestionReader.class, CourseRegistrationRepository.class,
        LessonRepository.class, NotificationService.class})
class CourseDetailsCacheTest {
    @Autowired PublicCatalogService catalog;
    @Autowired com.jeps.modules.course.service.CourseService internal;
    @Autowired CourseService manager;
    @MockBean CourseRepository courses;
    @MockBean com.jeps.modules.manager.courses.repository.CourseRepository managerCourses;

    @ParameterizedTest
    @CsvSource({"1,DRAFT,true", "2,DRAFT,false", "3,ARCHIVED,true", "4,ARCHIVED,false",
            "5,PUBLISHED,true", "6,PUBLISHED,false"})
    void publicVisibilityIsIndependentOfReadOrder(long id, String status, boolean publicFirst) {
        Course course = Course.builder().id(id).status(status).build();
        when(courses.findById(id)).thenReturn(Optional.of(course));
        Optional<Course> expected = status.equals("PUBLISHED") ? Optional.of(course) : Optional.empty();

        if (publicFirst) {
            assertThat(catalog.findCourse(id)).isEqualTo(expected);
        }
        assertThat(internal.getCourseById(id)).isSameAs(course);
        assertThat(catalog.findCourse(id)).isEqualTo(expected);
    }

    @Test
    void archivingEvictsBothViews() {
        Course published = Course.builder().id(7L).status("PUBLISHED").build();
        Course archived = Course.builder().id(7L).status("ARCHIVED").build();
        when(courses.findById(7L)).thenReturn(Optional.of(published));
        assertThat(catalog.findCourse(7L)).containsSame(published);
        assertThat(internal.getCourseById(7L)).isSameAs(published);

        when(managerCourses.findStatusById(7L)).thenReturn(Optional.of("PUBLISHED"));
        when(managerCourses.transitionStatus(7L, "ARCHIVED")).thenReturn(1);
        manager.transitionCourseStatus(7L, "ARCHIVED");
        when(courses.findById(7L)).thenReturn(Optional.of(archived));

        assertThat(internal.getCourseById(7L)).isSameAs(archived);
        assertThat(catalog.findCourse(7L)).isEmpty();
    }
}
