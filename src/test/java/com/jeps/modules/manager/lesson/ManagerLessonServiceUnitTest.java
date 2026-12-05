package com.jeps.modules.manager.lesson;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import com.jeps.modules.manager.lessons.service.LessonService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ManagerLessonServiceUnitTest {

    @Mock private LessonRepository lessonRepository;
    @Mock private CourseService courseService;

    private LessonService lessonService;
    private CourseOption sampleCourse;
    private LessonRow sampleRow;

    @BeforeEach
    void setUp() {
        lessonService = new LessonService(lessonRepository, courseService);
        sampleCourse = new CourseOption(10L, "N4", "N4", "N4", "DRAFT", 5, "", "", "", 0.0, 0.0, 10, "", false);
        sampleRow = new LessonRow(100L, 10L, 1, "Bai 1", "Desc", "Body", "Ch1", 20, false, LessonStatusEnum.ACTIVE, "GRAMMAR");
    }

    @Test
    void readMethods_delegateToRepository() {
        when(lessonRepository.findByCourse(10L)).thenReturn(List.of(sampleRow));
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(sampleRow));
        when(lessonRepository.findLessonIdsWithFlashcards(List.of(100L))).thenReturn(Set.of(100L));
        when(lessonRepository.findLessonIdsWithExercises(List.of(100L))).thenReturn(Set.of(100L));
        when(lessonRepository.hasLearnersStudied(100L)).thenReturn(true);
        when(lessonRepository.findStudiedLessonIds(10L, List.of(100L))).thenReturn(Set.of(100L));

        assertThat(lessonService.findLessons(10L)).hasSize(1);
        assertThat(lessonService.findLesson(100L)).isPresent();
        assertThat(lessonService.findLessonIdsWithFlashcards(List.of())).isEmpty();
        assertThat(lessonService.findLessonIdsWithFlashcards(List.of(100L))).contains(100L);
        assertThat(lessonService.findLessonIdsWithExercises(List.of(100L))).contains(100L);
        assertThat(lessonService.hasLearnersStudied(100L)).isTrue();
        assertThat(lessonService.findStudiedLessonIds(10L, List.of(100L))).contains(100L);
    }

    @Test
    void create_successAndValidationErrors() {
        LessonInput input = new LessonInput("Bai moi", "Ch1", "Desc", "Content", "GRAMMAR", "ACTIVE", null, 20, false);
        when(courseService.findCourse(10L)).thenReturn(Optional.of(sampleCourse));
        when(lessonRepository.findByCourse(10L)).thenReturn(List.of(sampleRow));
        when(lessonRepository.nextOrderIndex(10L, "GRAMMAR")).thenReturn(2);
        when(lessonRepository.insert(eq(10L), any(), eq(2))).thenReturn(101L);

        assertThat(lessonService.create(10L, input)).isEqualTo(101L);

        LessonInput dup = new LessonInput("Bai 1", "Ch1", "Desc", "Content", "GRAMMAR", "ACTIVE", null, 20, false);
        assertThatThrownBy(() -> lessonService.create(10L, dup))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("đã tồn tại");

        LessonInput blank = new LessonInput(" ", "Ch1", "Desc", "Content", "GRAMMAR", "ACTIVE", null, 20, false);
        assertThatThrownBy(() -> lessonService.create(10L, blank))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void update_delete_duplicate_changeStatus_andSections() {
        LessonInput updateInput = new LessonInput("Bai 1 Updated", "Ch1", "Desc", "Body", "GRAMMAR", "ACTIVE", 2, 25, true);
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(sampleRow));
        when(lessonRepository.findByCourse(10L)).thenReturn(List.of(sampleRow));

        lessonService.update(100L, updateInput);
        verify(lessonRepository).update(eq(100L), any(), eq(2));

        when(lessonRepository.hasLearnersStudied(100L)).thenReturn(true);
        assertThatThrownBy(() -> lessonService.delete(100L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("không thể xóa");

        when(lessonRepository.hasLearnersStudied(100L)).thenReturn(false);
        lessonService.delete(100L);
        verify(lessonRepository).delete(100L);

        when(courseService.findCourse(10L)).thenReturn(Optional.of(sampleCourse));
        lessonService.renameSection(10L, "Ch1", "Ch1 New");
        lessonService.deleteSection(10L, "Ch1");
        verify(lessonRepository).renameSection(10L, "Ch1", "Ch1 New");
        verify(lessonRepository).clearSection(10L, "Ch1");

        when(lessonRepository.findIdsInOrder(10L, "GRAMMAR")).thenReturn(List.of(100L));
        when(lessonRepository.insert(eq(10L), any(), eq(1))).thenReturn(105L);
        assertThat(lessonService.duplicate(100L)).isEqualTo(105L);

        assertThat(lessonService.changeStatus(100L, null)).isEqualTo(LessonStatusEnum.INACTIVE);
        assertThat(lessonService.changeStatus(100L, LessonStatusEnum.ACTIVE)).isEqualTo(LessonStatusEnum.ACTIVE);
    }
}

