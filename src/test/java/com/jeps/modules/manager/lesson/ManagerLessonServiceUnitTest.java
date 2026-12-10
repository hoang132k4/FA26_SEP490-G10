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

    @Mock
    
    
    
    
    
    
    
    
    
    
    
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
    
                
 
    
                
 
    
                
 
    
                
 
    
                
 
    
                
 
    
                
 
    
                
 
    
                
 
    
                
 
    
                
 
    priva
                
 
    @Mock
                
 

                
 
    private CourseOption sampleCourse;

    void setUp() {

        sampleCourse = new CourseOption(10L, "N4", "N4", "N4", "DRAFT", 5, "", "", "", 0.0, 0.0, 10, "", false);

    }

    void readMethods_delegateToRepository() {

        when(lessonRepository.findLessonIdsWithFlashcards(List.of(100L))).thenReturn(Set.of(100L));

        when(lessonRepository.findStudiedLessonIds(10L, List.of(100L))).thenReturn(Set.of(100L));

        assertThat(lessonService.findLesson(100L)).isPresent();

        assertThat(lessonService.findLessonIdsWithExercises(List.of(100L))).contains(100L);

    }

    void create_successAndValidationErrors() {
                
 
        when(lessonRepository.findByCourse(10L)).thenReturn(List.of(sampleRow));
                
 

                
 
        LessonInput dup = new LessonInput("Bai 1", "Ch1", "Desc", "Content", "GRAMMAR", "ACTIVE", null, 20, false);
                
 
                .hasMessageContaining("đã tồn tại");
                

        assertThatThrownBy(() -> lessonService.create(10L, blank))
                
 

                
 
        LessonInput updateInput = new LessonInput("Bai 1 Updated", "Ch1", "Desc", "Body", "GRAMMAR", "ACTIVE", 2, 25,
                true);
 

        lessonService.update(100L, updateInput);
 
        when(lessonRepository.hasLearnersStudied(100L)).thenReturn(true);
        assertThatThrownBy(() -> lessonService.delete(100L))
 

        when(lessonRepository.hasLearnersStudied(100L)).thenReturn(false);
 

        when(courseService.findCourse(10L)).thenReturn(Optional.of(sampleCourse));
 
        verify(lessonRepository).renameSection(10L, "Ch1", "Ch1 New");
        verify(lessonRepository).clearSection(10L, "Ch1");

        when(lessonRepository.insert(eq(10L), any(), eq(1))).thenReturn(105L);
        assertThat(lessonService.duplicate(100L)).isEqualTo(105L);

        assertThat(lessonService.changeStatus(100L, LessonStatusEnum.ACTIVE)).isEqualTo(LessonStatusEnum.ACTIVE);
    }
}
