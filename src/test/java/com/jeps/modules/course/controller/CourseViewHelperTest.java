package com.jeps.modules.course.controller;

import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.service.ExamService;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
class CourseViewHelperTest {
    @Test
    void checksSameMidtermOnlyOncePerView() {
        ExamService service = mock(ExamService.class);
        Lesson lesson = new Lesson();
        lesson.setExamId(17L);
        Exam exam = mock(Exam.class);
        when(exam.getExamId()).thenReturn(17L);
        CourseViewHelper.populateExamPrerequisites(service, 1L, List.of(lesson), exam, null,
                new HashSet<>(), new HashMap<>());
        verify(service).checkExamPrerequisites(17L, 1L);
    }
}
