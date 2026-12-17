package com.jeps.unittest;

import com.jeps.modules.aisupplementary.service.LessonProgressService;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.OptionDto;
import com.jeps.modules.exam.dto.QuestionDto;
import com.jeps.modules.exam.entity.Attempt;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.reader.LearnerExamResultReader;
import com.jeps.modules.exam.reader.LearnerQuestionReader;
import com.jeps.modules.exam.repository.AttemptRepository;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.impl.AssessmentScoringServiceImpl;
import com.jeps.modules.exam.service.impl.ExamServiceImpl;
import com.jeps.modules.exam.writer.LearnerExamResultWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Report 5.1 – sheet ExamService: prerequisites, milestone exam URL, attempt timing and the saving of a learner's
 * submission. Each test carries its report row in the "// @" lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExamServiceFlowTest {

    @Mock ExamRepository exams;
    @Mock LearnerQuestionReader questionReader;
    @Mock LearnerExamResultWriter writer;
    @Mock LearnerExamResultReader resultReader;
    @Mock CourseRegistrationRepository registrations;
    @Mock LessonRepository lessons;
    @Mock LessonProgressService progress;
    @Mock AttemptRepository attempts;
    @Mock CoinService coins;
    ExamServiceImpl service;
    final List<QuestionDto> qs = new ArrayList<>();
    final Map<String, String> answers = new HashMap<>();
    final List<Lesson> courseLessons = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new ExamServiceImpl(exams, questionReader, writer, resultReader, new AssessmentScoringServiceImpl(), registrations,
                lessons, progress);
        service.setAttemptRepository(attempts);
        when(exams.findById(anyLong())).thenReturn(Optional.empty());
        when(registrations.existsEligibleByUserIdAndCourseId(anyLong(), anyLong())).thenReturn(true);
        when(lessons.findByCourseIdOrderByOrderIndexAsc(5L)).thenAnswer(i -> List.copyOf(courseLessons));
        when(progress.getCompletedLessonIds(anyLong(), anyLong())).thenReturn(Set.of());
        when(writer.saveExamResultSummary(any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(301L);
        when(attempts.save(any(Attempt.class))).thenAnswer(i -> i.getArgument(0));
    }

    // ---------- fixtures ----------

    private Exam exam(long id, String type, Long courseId, Integer duration, String status) {
        Exam e = new Exam(id, "Exam " + id, type, "N5", duration, 10, null, status, null, courseId);
        when(exams.findById(id)).thenReturn(Optional.of(e));
        when(questionReader.findQuestionsForEvaluation(id)).thenReturn(qs);
        when(questionReader.findQuestionsForTaking(id)).thenReturn(qs);
        when(questionReader.countQuestionsByExamId(id)).thenAnswer(i -> (long) qs.size());
        return e;
    }

    /** {@code total} questions, the first {@code correct} answered right. */
    private void questions(int total, int correct) {
        for (int i = 0; i < total; i++) {
            long id = qs.size() + 1;
            qs.add(QuestionDto.builder().id(id).skillGroup("VOCAB_GRAMMAR").points(2).content("Q" + id)
                    .options(new ArrayList<>(List.of(OptionDto.builder().id(id * 10 + 1).correct(true).build(),
                            OptionDto.builder().id(id * 10 + 2).correct(false).build())))
                    .build());
            answers.put("q_" + id, String.valueOf(i < correct ? id * 10 + 1 : id * 10 + 2));
        }
    }

    private Lesson lesson(long id, int order, String type, Long examId) {
        Lesson l = Lesson.builder().title("Bài " + id).orderIndex(order).lessonType(type).examId(examId).build();
        l.setId(id);
        courseLessons.add(l);
        return l;
    }

    private Attempt attempt(OffsetDateTime startedAt, String snapshot) {
        Attempt a = Attempt.builder().id(900L).userId(10L).examId(8L).status("IN_PROGRESS").startedAt(startedAt).answers("{}")
                .gradingSnapshot(snapshot).build();
        when(attempts.findTopByUserIdAndExamIdAndStatusOrderByStartedAtDesc(10L, 8L, "IN_PROGRESS")).thenReturn(Optional.of(a));
        return a;
    }

    private static void status(ResponseStatusException e, HttpStatus code, String reason) {
        assertThat(e.getStatusCode()).isEqualTo(code);
        assertThat(e.getReason()).isEqualTo(reason);
    }

    // ---------- checkExamPrerequisites ----------

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Boundary
    // @P N/A
    // @I examId=null, userId=10
    // @E Return: unlocked=false, totalRequiredLessons=0, message="Không tìm thấy thông tin bài thi."
    @Test
    @DisplayName("UTC_EXAM_041 prerequisites without exam id")
    void UTC_EXAM_041() {
        ExamPrerequisiteResult r = service.checkExamPrerequisites(null, 10L);
        assertThat(r.isUnlocked()).isFalse();
        assertThat(r.getTotalRequiredLessons()).isZero();
        assertThat(r.getMessage()).isEqualTo("Không tìm thấy thông tin bài thi.");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Abnormal
    // @P Exam #99 does not exist
    // @I examId=99, userId=10
    // @E Return: unlocked=false, message="Không tìm thấy bài thi với ID: 99"
    @Test
    @DisplayName("UTC_EXAM_042 prerequisites of missing exam")
    void UTC_EXAM_042() {
        ExamPrerequisiteResult r = service.checkExamPrerequisites(99L, 10L);
        assertThat(r.isUnlocked()).isFalse();
        assertThat(r.getMessage()).isEqualTo("Không tìm thấy bài thi với ID: 99");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Normal
    // @P Exam #8 is a JLPT_MOCK exam not linked to any course or lesson
    // @I examId=8, userId=10
    // @E Return: unlocked=true, message="Bài thi tự do, không yêu cầu điều kiện bài học."
    @Test
    @DisplayName("UTC_EXAM_043 free exam has no prerequisites")
    void UTC_EXAM_043() {
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        when(lessons.findAll()).thenReturn(List.of());
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.isUnlocked()).isTrue();
        assertThat(r.getMessage()).isEqualTo("Bài thi tự do, không yêu cầu điều kiện bài học.");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Abnormal
    // @P Exam #8 is a MIDTERM exam of course #5
    // @I examId=8, userId=null (guest)
    // @E Return: unlocked=false, message="Vui lòng đăng nhập để tham gia kỳ thi của khóa học."
    @Test
    @DisplayName("UTC_EXAM_044 course exam needs login")
    void UTC_EXAM_044() {
        exam(8, "MIDTERM", 5L, 60, "PUBLISHED");
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, null);
        assertThat(r.isUnlocked()).isFalse();
        assertThat(r.getMessage()).isEqualTo("Vui lòng đăng nhập để tham gia kỳ thi của khóa học.");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Abnormal
    // @P Exam #8 is a MIDTERM exam of course #5; user #10 has a registration for course #5 that is not eligible (e.g. unpaid)
    // @I examId=8, userId=10
    // @E Return: unlocked=false, message="Bạn cần đăng ký khóa học này trước khi làm bài thi."
    @Test
    @DisplayName("UTC_EXAM_045 course exam needs a valid registration")
    void UTC_EXAM_045() {
        exam(8, "MIDTERM", 5L, 60, "PUBLISHED");
        when(registrations.existsEligibleByUserIdAndCourseId(10L, 5L)).thenReturn(false);
        when(registrations.findByUserIdAndCourseId(10L, 5L)).thenReturn(Optional.of(new CourseRegistration()));
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.isUnlocked()).isFalse();
        assertThat(r.getMessage()).isEqualTo("Bạn cần đăng ký khóa học này trước khi làm bài thi.");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Boundary
    // @P Exam #8 (FINAL) of course #5; the eligibility query is false but an old registration row exists for user #10; course #5 has no lessons
    // @I examId=8, userId=10
    // @E Return: unlocked=true, message="Khóa học chưa có bài học tiên quyết."
    @Test
    @DisplayName("UTC_EXAM_046 legacy registration and course without lessons")
    void UTC_EXAM_046() {
        exam(8, "FINAL", 5L, 60, "PUBLISHED");
        when(registrations.existsEligibleByUserIdAndCourseId(10L, 5L)).thenReturn(false);
        when(registrations.findByUserIdAndCourseId(10L, 5L)).thenReturn(Optional.empty());
        when(registrations.existsByUserIdAndCourseId(10L, 5L)).thenReturn(true);
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.isUnlocked()).isTrue();
        assertThat(r.getMessage()).isEqualTo("Khóa học chưa có bài học tiên quyết.");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Abnormal
    // @P Course #5 lessons #1-#3 (order 1-3), exam lesson #4 (order 4, exam #8), lesson #5 (order 5); user #10 completed #1 and #2
    // @I examId=8, userId=10
    // @E Return: unlocked=false, total=3, completed=2, message="Cần hoàn thành 1 bài học trước đó để mở khóa bài thi này (2/3 bài)."
    @Test
    @DisplayName("UTC_EXAM_047 exam locked until earlier lessons are done")
    void UTC_EXAM_047() {
        exam(8, "MILESTONE", 5L, 60, "PUBLISHED");
        lesson(1, 1, "VIDEO", null); lesson(2, 2, "VIDEO", null); lesson(3, 3, "VIDEO", null);
        lesson(4, 4, "EXAM", 8L); lesson(5, 5, "VIDEO", null);
        when(progress.getCompletedLessonIds(10L, 5L)).thenReturn(Set.of(1L, 2L));
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.isUnlocked()).isFalse();
        assertThat(r.getTotalRequiredLessons()).isEqualTo(3);
        assertThat(r.getCompletedRequiredLessons()).isEqualTo(2);
        assertThat(r.getMessage()).isEqualTo("Cần hoàn thành 1 bài học trước đó để mở khóa bài thi này (2/3 bài).");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Normal
    // @P Same course as UTC_EXAM_047; user #10 completed #1, #2 and #3
    // @I examId=8, userId=10
    // @E Return: unlocked=true, completed=3, message="Đã hoàn thành đủ 3 bài học điều kiện. Bạn có thể làm bài thi ngay."
    @Test
    @DisplayName("UTC_EXAM_048 exam unlocked after earlier lessons")
    void UTC_EXAM_048() {
        exam(8, "MILESTONE", 5L, 60, "PUBLISHED");
        lesson(1, 1, "VIDEO", null); lesson(2, 2, "VIDEO", null); lesson(3, 3, "VIDEO", null);
        lesson(4, 4, "EXAM", 8L); lesson(5, 5, "VIDEO", null);
        when(progress.getCompletedLessonIds(10L, 5L)).thenReturn(Set.of(1L, 2L, 3L));
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.isUnlocked()).isTrue();
        assertThat(r.getCompletedRequiredLessons()).isEqualTo(3);
        assertThat(r.getMessage()).isEqualTo("Đã hoàn thành đủ 3 bài học điều kiện. Bạn có thể làm bài thi ngay.");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Normal
    // @P MIDTERM exam #8 of course #5 is not linked to a lesson; lessons #1, #2, exam lesson #3 (no exam id), #4, #5, exam lesson #6 (no exam id)
    // @I examId=8, userId=10 (nothing completed)
    // @E Return: the first exam lesson (#3) is used: required = #1, #2; unlocked=false, message="Cần hoàn thành 2 bài học trước đó để mở khóa bài thi này (0/2 bài)."
    @Test
    @DisplayName("UTC_EXAM_049 midterm uses first exam lesson")
    void UTC_EXAM_049() {
        exam(8, "MIDTERM", 5L, 60, "PUBLISHED");
        lesson(1, 1, "VIDEO", null); lesson(2, 2, "VIDEO", null); lesson(3, 3, "EXAM", null);
        lesson(4, 4, "VIDEO", null); lesson(5, 5, "VIDEO", null); lesson(6, 6, "EXAM", null);
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.getTotalRequiredLessons()).isEqualTo(2);
        assertThat(r.getMessage()).isEqualTo("Cần hoàn thành 2 bài học trước đó để mở khóa bài thi này (0/2 bài).");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Normal
    // @P FINAL exam #8 of course #5 is not linked to a lesson; same lessons as UTC_EXAM_049; user #10 completed #1-#5
    // @I examId=8, userId=10
    // @E Return: the last exam lesson (#6) is used: 5 required lessons, all completed; unlocked=true
    @Test
    @DisplayName("UTC_EXAM_050 final uses last exam lesson")
    void UTC_EXAM_050() {
        exam(8, "FINAL", 5L, 60, "PUBLISHED");
        lesson(1, 1, "VIDEO", null); lesson(2, 2, "VIDEO", null); lesson(3, 3, "EXAM", null);
        lesson(4, 4, "VIDEO", null); lesson(5, 5, "VIDEO", null); lesson(6, 6, "EXAM", null);
        when(progress.getCompletedLessonIds(10L, 5L)).thenReturn(Set.of(1L, 2L, 3L, 4L, 5L));
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.isUnlocked()).isTrue();
        assertThat(r.getTotalRequiredLessons()).isEqualTo(5);
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Boundary
    // @P MIDTERM exam #8 of course #5; course has 4 normal lessons and no exam lesson
    // @I examId=8, userId=10; user completed lesson #1
    // @E Return: the first half of the lessons (#1, #2) is required; total=2, completed=1, unlocked=false
    @Test
    @DisplayName("UTC_EXAM_051 midterm without exam lesson needs first half")
    void UTC_EXAM_051() {
        exam(8, "MIDTERM", 5L, 60, "PUBLISHED");
        lesson(1, 1, "VIDEO", null); lesson(2, 2, "VIDEO", null); lesson(3, 3, "VIDEO", null); lesson(4, 4, "VIDEO", null);
        when(progress.getCompletedLessonIds(10L, 5L)).thenReturn(Set.of(1L));
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.getTotalRequiredLessons()).isEqualTo(2);
        assertThat(r.getCompletedRequiredLessons()).isEqualTo(1);
        assertThat(r.isUnlocked()).isFalse();
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Boundary
    // @P MILESTONE exam #8 has no course id; lesson #1 (order 1) of course #5 links to exam #8
    // @I examId=8, userId=10
    // @E Return: course #5 is found through the lesson; no lesson comes before it: unlocked=true, message="Đã hoàn thành các bài học điều kiện."
    @Test
    @DisplayName("UTC_EXAM_052 course found from linked lesson")
    void UTC_EXAM_052() {
        exam(8, "MILESTONE", null, 60, "PUBLISHED");
        Lesson first = lesson(1, 1, "EXAM", 8L);
        first.setCourse(Course.builder().id(5L).build());
        when(lessons.findAll()).thenReturn(List.of(first));
        ExamPrerequisiteResult r = service.checkExamPrerequisites(8L, 10L);
        assertThat(r.isUnlocked()).isTrue();
        assertThat(r.getMessage()).isEqualTo("Đã hoàn thành các bài học điều kiện.");
    }

    // @G checkExamPrerequisites(Long examId, Long userId)
    // @T Boundary
    // @P Service built without registration, lesson and progress repositories; MIDTERM exam #8 of course #5
    // @I examId=8, userId=10
    // @E Return: unlocked=true, message="Khóa học chưa có bài học tiên quyết."
    @Test
    @DisplayName("UTC_EXAM_053 prerequisites without optional repositories")
    void UTC_EXAM_053() {
        ExamServiceImpl bare = new ExamServiceImpl(exams, questionReader, writer, resultReader, new AssessmentScoringServiceImpl());
        exam(8, "MIDTERM", 5L, 60, "PUBLISHED");
        ExamPrerequisiteResult r = bare.checkExamPrerequisites(8L, 10L);
        assertThat(r.isUnlocked()).isTrue();
        assertThat(r.getMessage()).isEqualTo("Khóa học chưa có bài học tiên quyết.");
    }

    // ---------- resolveMilestoneExamUrl ----------

    // @G resolveMilestoneExamUrl(Long courseId, String courseLevel, Long lessonId)
    // @T Normal
    // @P Lesson #9 is linked to exam #30
    // @I courseId=5, courseLevel="N5", lessonId=9
    // @E Return: "/exams/milestone/30?courseId=5&lessonId=9"
    @Test
    @DisplayName("UTC_EXAM_054 milestone url from linked lesson")
    void UTC_EXAM_054() {
        Lesson l = Lesson.builder().examId(30L).build();
        when(lessons.findById(9L)).thenReturn(Optional.of(l));
        assertThat(service.resolveMilestoneExamUrl(5L, "N5", 9L)).isEqualTo("/exams/milestone/30?courseId=5&lessonId=9");
    }

    // @G resolveMilestoneExamUrl(Long courseId, String courseLevel, Long lessonId)
    // @T Normal
    // @P Course #5 has MIDTERM exam #31 without questions and MILESTONE exam #32 with 5 questions
    // @I courseId=5, courseLevel=null, lessonId=null
    // @E Return: "/exams/milestone/32?courseId=5" (first exam that has questions)
    @Test
    @DisplayName("UTC_EXAM_055 milestone url picks exam with questions")
    void UTC_EXAM_055() {
        Exam e31 = new Exam(31L, "Giữa kỳ", "MIDTERM", "N5", 60, 0, null, "PUBLISHED", null, 5L);
        Exam e32 = new Exam(32L, "Cột mốc", "MILESTONE", "N5", 60, 5, null, "PUBLISHED", null, 5L);
        when(exams.findByCourseIdAndExamTypeIgnoreCase(5L, "MIDTERM")).thenReturn(List.of(e31));
        when(exams.findByCourseIdAndExamTypeIgnoreCase(5L, "MILESTONE")).thenReturn(List.of(e32));
        when(questionReader.countQuestionsByExamId(31L)).thenReturn(0L);
        when(questionReader.countQuestionsByExamId(32L)).thenReturn(5L);
        assertThat(service.resolveMilestoneExamUrl(5L, null, null)).isEqualTo("/exams/milestone/32?courseId=5");
    }

    // @G resolveMilestoneExamUrl(Long courseId, String courseLevel, Long lessonId)
    // @T Boundary
    // @P (1) Course #5 has only MIDTERM exam #31 without questions; (2) course #6 has no milestone exam
    // @I (1) courseId=5; (2) courseId=6, lessonId=4 (lesson #4 not linked to an exam)
    // @E Return: (1) "/exams/milestone/31?courseId=5" (falls back to the first exam); (2) "/exams/milestones?courseId=6&lessonId=4"
    @Test
    @DisplayName("UTC_EXAM_056 milestone url fallbacks for a course")
    void UTC_EXAM_056() {
        Exam e31 = new Exam(31L, "Giữa kỳ", "MIDTERM", "N5", 60, 0, null, "PUBLISHED", null, 5L);
        when(exams.findByCourseIdAndExamTypeIgnoreCase(5L, "MIDTERM")).thenReturn(List.of(e31));
        when(lessons.findById(4L)).thenReturn(Optional.of(Lesson.builder().build()));
        assertThat(service.resolveMilestoneExamUrl(5L, null, null)).isEqualTo("/exams/milestone/31?courseId=5");
        assertThat(service.resolveMilestoneExamUrl(6L, null, 4L)).isEqualTo("/exams/milestones?courseId=6&lessonId=4");
    }

    // @G resolveMilestoneExamUrl(Long courseId, String courseLevel, Long lessonId)
    // @T Normal
    // @P N4 MILESTONE exam #40 has questions; lesson #9 is not linked to an exam
    // @I courseId=null, courseLevel=" N4 ", lessonId=9
    // @E Return: "/exams/milestone/40?lessonId=9"
    @Test
    @DisplayName("UTC_EXAM_057 milestone url by level")
    void UTC_EXAM_057() {
        Exam e40 = new Exam(40L, "Cột mốc N4", "MILESTONE", "N4", 60, 5, null, "PUBLISHED", null);
        when(exams.findByExamTypeIgnoreCaseAndJlptLevelIgnoreCase("MILESTONE", "N4")).thenReturn(List.of(e40));
        when(questionReader.countQuestionsByExamId(40L)).thenReturn(5L);
        assertThat(service.resolveMilestoneExamUrl(null, " N4 ", 9L)).isEqualTo("/exams/milestone/40?lessonId=9");
    }

    // @G resolveMilestoneExamUrl(Long courseId, String courseLevel, Long lessonId)
    // @T Boundary
    // @P (1) No N2 milestone exam, but MILESTONE exam #41 exists; (2) then no milestone exam at all
    // @I (1) courseId=null, courseLevel="N2", lessonId=null; (2) courseId=null, courseLevel=" ", lessonId=null
    // @E Return: (1) "/exams/milestone/41"; (2) "/exams/milestones"
    @Test
    @DisplayName("UTC_EXAM_058 milestone url without course")
    void UTC_EXAM_058() {
        Exam e41 = new Exam(41L, "Cột mốc", "MILESTONE", null, 60, 5, null, "PUBLISHED", null);
        when(exams.findByExamTypeIgnoreCaseAndJlptLevelIgnoreCase("MILESTONE", "N2")).thenReturn(List.of());
        when(exams.findByExamTypeIgnoreCase("MILESTONE")).thenReturn(List.of(e41)).thenReturn(List.of());
        assertThat(service.resolveMilestoneExamUrl(null, "N2", null)).isEqualTo("/exams/milestone/41");
        assertThat(service.resolveMilestoneExamUrl(null, " ", null)).isEqualTo("/exams/milestones");
    }

    // ---------- startOrGetAttemptStartTime ----------

    // @G startOrGetAttemptStartTime(Long examId, Long userId)
    // @T Boundary
    // @P (1) userId is null; (2) exam #8 is DRAFT
    // @I (1) examId=8, userId=null; (2) examId=8, userId=10
    // @E Return: the current time in both cases; no attempt is read or created
    @Test
    @DisplayName("UTC_EXAM_059 attempt not tracked for guest or draft exam")
    void UTC_EXAM_059() {
        exam(8, "JLPT_MOCK", null, 60, "DRAFT");
        assertThat(service.startOrGetAttemptStartTime(8L, null)).isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));
        assertThat(service.startOrGetAttemptStartTime(8L, 10L)).isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));
        verify(attempts, never()).findTopByUserIdAndExamIdAndStatusOrderByStartedAtDesc(any(), any(), any());
        verify(attempts, never()).save(any());
    }

    // @G startOrGetAttemptStartTime(Long examId, Long userId)
    // @T Normal
    // @P Exam #8 (60 minutes) is published; user #10 has an IN_PROGRESS attempt started 10 minutes ago
    // @I examId=8, userId=10
    // @E Return: the start time of the existing attempt; no new attempt is created
    @Test
    @DisplayName("UTC_EXAM_060 resume running attempt")
    void UTC_EXAM_060() {
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        OffsetDateTime started = OffsetDateTime.now().minusMinutes(10);
        attempt(started, null);
        assertThat(service.startOrGetAttemptStartTime(8L, 10L)).isEqualTo(started.toInstant());
        verify(attempts, never()).save(any());
    }

    // @G startOrGetAttemptStartTime(Long examId, Long userId)
    // @T Abnormal
    // @P Exam #8 (60 minutes) is published; user #10 has an IN_PROGRESS attempt started 2 hours ago
    // @I examId=8, userId=10
    // @E Return: the old attempt is saved as EXPIRED; a new IN_PROGRESS attempt (answers "{}") is created and its start time returned
    @Test
    @DisplayName("UTC_EXAM_061 expired attempt is replaced")
    void UTC_EXAM_061() {
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        Attempt old = attempt(OffsetDateTime.now().minusHours(2), null);
        Instant start = service.startOrGetAttemptStartTime(8L, 10L);
        assertThat(old.getStatus()).isEqualTo("EXPIRED");
        ArgumentCaptor<Attempt> saved = ArgumentCaptor.forClass(Attempt.class);
        verify(attempts, org.mockito.Mockito.times(2)).save(saved.capture());
        Attempt created = saved.getAllValues().get(1);
        assertThat(created.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(created.getAnswers()).isEqualTo("{}");
        assertThat(created.getUserId()).isEqualTo(10L);
        assertThat(start).isEqualTo(created.getStartedAt().toInstant());
    }

    // @G startOrGetAttemptStartTime(Long examId, Long userId)
    // @T Boundary
    // @P Exam #8 has no duration; user #10 has an IN_PROGRESS attempt started 5 hours ago
    // @I examId=8, userId=10
    // @E Return: the start time of the existing attempt (no time limit)
    @Test
    @DisplayName("UTC_EXAM_062 attempt of exam without time limit")
    void UTC_EXAM_062() {
        exam(8, "JLPT_MOCK", null, null, "ACTIVE");
        OffsetDateTime started = OffsetDateTime.now().minusHours(5);
        attempt(started, null);
        assertThat(service.startOrGetAttemptStartTime(8L, 10L)).isEqualTo(started.toInstant());
    }

    // @G startOrGetAttemptStartTime(Long examId, Long userId)
    // @T Boundary
    // @P Exam #8 is published; user #10 has no running attempt; the repository returns the saved attempt without start time
    // @I examId=8, userId=10
    // @E Return: the current time; one IN_PROGRESS attempt is created
    @Test
    @DisplayName("UTC_EXAM_063 first attempt is created")
    void UTC_EXAM_063() {
        exam(8, "JLPT_MOCK", null, 60, null);
        when(attempts.findTopByUserIdAndExamIdAndStatusOrderByStartedAtDesc(10L, 8L, "IN_PROGRESS")).thenReturn(Optional.empty());
        when(attempts.save(any(Attempt.class))).thenReturn(Attempt.builder().startedAt(null).build());
        assertThat(service.startOrGetAttemptStartTime(8L, 10L)).isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));
        verify(attempts).save(any(Attempt.class));
    }

    // ---------- evaluateAndSaveSubmission ----------

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Abnormal
    // @P (1) Exam #99 does not exist; (2) exam #8 is ARCHIVED
    // @I (1) examId=99; (2) examId=8; userId=10, answers={}
    // @E Exception: (1) ResponseStatusException 404 "Không tìm thấy đề thi"; (2) ResponseStatusException 403 "Đề thi này chưa được xuất bản hoặc đã ngừng hoạt động."
    @Test
    @DisplayName("UTC_EXAM_005 submit to missing or unpublished exam")
    void UTC_EXAM_005() {
        exam(8, "JLPT_MOCK", null, 60, "ARCHIVED");
        assertThatThrownBy(() -> service.evaluateAndSaveSubmission(99L, 10L, Map.of(), 60))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> status(e, HttpStatus.NOT_FOUND, "Không tìm thấy đề thi"));
        assertThatThrownBy(() -> service.evaluateAndSaveSubmission(8L, 10L, Map.of(), 60))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> status(e, HttpStatus.FORBIDDEN, "Đề thi này chưa được xuất bản hoặc đã ngừng hoạt động."));
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Abnormal
    // @P MILESTONE exam #8 of course #5 is linked to lesson #4; user #10 has not completed lessons #1-#3
    // @I examId=8, userId=10, answers for 5 questions, timeSpent=600
    // @E Exception: ResponseStatusException 403 "Cần hoàn thành 3 bài học trước đó để mở khóa bài thi này (0/3 bài)."; nothing is saved
    @Test
    @DisplayName("UTC_EXAM_006 submit to locked course exam")
    void UTC_EXAM_006() {
        exam(8, "MILESTONE", 5L, 60, "PUBLISHED");
        questions(5, 5);
        lesson(1, 1, "VIDEO", null); lesson(2, 2, "VIDEO", null); lesson(3, 3, "VIDEO", null); lesson(4, 4, "EXAM", 8L);
        assertThatThrownBy(() -> service.evaluateAndSaveSubmission(8L, 10L, answers, 600))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> status(e, HttpStatus.FORBIDDEN,
                        "Cần hoàn thành 3 bài học trước đó để mở khóa bài thi này (0/3 bài)."));
        verify(writer, never()).saveExamResultSummary(any(), any(), any(), any(), anyBoolean(), any(), any());
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Boundary
    // @P JLPT_MOCK exam #8 lasts 60 minutes; user #10 has an IN_PROGRESS attempt
    // @I examId=8, userId=10, timeSpent=3616 seconds (limit 3600 + 15 s grace exceeded by 1 s)
    // @E Exception: ResponseStatusException 403 "Thời gian làm bài đã vượt quá giới hạn cho phép."; the attempt is saved as EXPIRED
    @Test
    @DisplayName("UTC_EXAM_007 submitted time over the limit")
    void UTC_EXAM_007() {
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        questions(5, 3);
        Attempt a = attempt(OffsetDateTime.now().minusMinutes(30), null);
        assertThatThrownBy(() -> service.evaluateAndSaveSubmission(8L, 10L, answers, 3616))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> status(e, HttpStatus.FORBIDDEN, "Thời gian làm bài đã vượt quá giới hạn cho phép."));
        assertThat(a.getStatus()).isEqualTo("EXPIRED");
        verify(attempts).save(a);
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Abnormal
    // @P JLPT_MOCK exam #8 lasts 60 minutes; user #10's attempt started 2 hours ago
    // @I examId=8, userId=10, timeSpent=1200 (client-reported)
    // @E Exception: ResponseStatusException 403 "Phiên làm bài đã hết thời gian quy định."; the attempt is saved as EXPIRED
    @Test
    @DisplayName("UTC_EXAM_008 attempt session expired on the server")
    void UTC_EXAM_008() {
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        questions(5, 3);
        Attempt a = attempt(OffsetDateTime.now().minusHours(2), null);
        assertThatThrownBy(() -> service.evaluateAndSaveSubmission(8L, 10L, answers, 1200))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> status(e, HttpStatus.FORBIDDEN, "Phiên làm bài đã hết thời gian quy định."));
        assertThat(a.getStatus()).isEqualTo("EXPIRED");
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Boundary
    // @P JLPT_MOCK exam #8 lasts 60 minutes; user #10's attempt started 50 minutes ago
    // @I examId=8, userId=10, 5 questions (3 right), timeSpent=3610 (inside the 15 s grace)
    // @E Return: saved result #301; time is capped to 3600 s; the attempt becomes SUBMITTED with score, maxScore, passed and a JSON grading snapshot
    @Test
    @DisplayName("UTC_EXAM_009 submission closes the attempt")
    void UTC_EXAM_009() {
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        questions(5, 3);
        Attempt a = attempt(OffsetDateTime.now().minusMinutes(50), " ");
        ExamResultResponse r = service.evaluateAndSaveSubmission(8L, 10L, answers, 3610);
        verify(writer).saveExamResultSummary(eq(10L), eq(8L), any(), any(), anyBoolean(), anyString(), eq(3600));
        assertThat(r.getResultId()).isEqualTo(301L);
        assertThat(a.getStatus()).isEqualTo("SUBMITTED");
        assertThat(a.getSubmittedAt()).isNotNull();
        assertThat(a.getMaxScore()).isEqualTo(r.getTotalPossibleScore());
        assertThat(a.getScore()).isEqualTo(r.getScore());
        assertThat(a.getPassed()).isEqualTo(r.getPassed());
        assertThat(a.getGradingSnapshot()).isEqualTo(String.format(
                "{\"score\":%d,\"maxScore\":%d,\"passed\":%s,\"correctCount\":%d,\"totalQuestions\":%d}",
                r.getScore(), r.getTotalPossibleScore(), r.getPassed(), r.getCorrectCount(), r.getTotalQuestions()));
        assertThat(r.getStatusNotice()).isEqualTo(
                "Kết quả bài thi và chi tiết từng câu hỏi đã được lưu trữ vĩnh viễn vào hệ thống Supabase (Mã kết quả: #301).");
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Normal
    // @P JLPT_MOCK exam #8; user #10's attempt already has grading snapshot "{\"manual\":true}"
    // @I examId=8, userId=10, 5 questions, timeSpent=600
    // @E Return: the attempt becomes SUBMITTED and keeps its existing grading snapshot
    @Test
    @DisplayName("UTC_EXAM_010 existing grading snapshot is kept")
    void UTC_EXAM_010() {
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        questions(5, 3);
        Attempt a = attempt(OffsetDateTime.now().minusMinutes(10), "{\"manual\":true}");
        service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        assertThat(a.getStatus()).isEqualTo("SUBMITTED");
        assertThat(a.getGradingSnapshot()).isEqualTo("{\"manual\":true}");
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Normal
    // @P JLPT_MOCK exam #8; coin service is available
    // @I examId=8, userId=10, 5 questions, timeSpent=600
    // @E Return: result saved as #301; coin reward requested with (10, "EXAM", "EXAM_RESULT", "301", percentage)
    @Test
    @DisplayName("UTC_EXAM_011 exam coin reward")
    void UTC_EXAM_011() {
        ReflectionTestUtils.setField(service, "coinService", coins);
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        questions(5, 3);
        ExamResultResponse r = service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        verify(coins).processVerifiedRewardByActivity(10L, "EXAM", "EXAM_RESULT", "301",
                BigDecimal.valueOf(r.getPercentage().doubleValue()));
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Abnormal
    // @P JLPT_MOCK exam #8; the coin service throws RuntimeException
    // @I examId=8, userId=10, 5 questions, timeSpent=600
    // @E Return: result is still saved (persistentSaved=true, resultId=301)
    // @E Log Message: "Could not process exam Coin reward: coin down"
    @Test
    @DisplayName("UTC_EXAM_012 coin failure does not block result")
    void UTC_EXAM_012() {
        ReflectionTestUtils.setField(service, "coinService", coins);
        when(coins.processVerifiedRewardByActivity(any(), any(), any(), any(), any())).thenThrow(new RuntimeException("coin down"));
        exam(8, "JLPT_MOCK", null, 60, "PUBLISHED");
        questions(5, 3);
        ExamResultResponse r = service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        assertThat(r.isPersistentSaved()).isTrue();
        assertThat(r.getResultId()).isEqualTo(301L);
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Normal
    // @P MILESTONE exam #8 of course #5 is linked to lesson #4 (order 1); user #10 answers all 5 questions right
    // @I examId=8, userId=10, timeSpent=600
    // @E Return: passed=true; lesson #4 of course #5 is marked completed for user #10
    @Test
    @DisplayName("UTC_EXAM_013 passing milestone completes its lesson")
    void UTC_EXAM_013() {
        exam(8, "MILESTONE", 5L, 60, "PUBLISHED");
        questions(5, 5);
        lesson(4, 1, "EXAM", 8L);
        ExamResultResponse r = service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        assertThat(r.getPassed()).isTrue();
        verify(progress).markLessonCompleted(10L, 5L, 4L);
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Normal
    // @P MILESTONE exam #8 without course; course #5 has only normal lessons; all answers right
    // @I examId=8, userId=10, answers + activeMilestoneCourseId=5, activeMilestoneLessonId=77
    // @E Return: passed=true; lesson #77 of course #5 (from the form) is marked completed
    @Test
    @DisplayName("UTC_EXAM_014 passing milestone completes lesson from form")
    void UTC_EXAM_014() {
        exam(8, "MILESTONE", null, 60, "PUBLISHED");
        questions(5, 5);
        lesson(1, 1, "VIDEO", null);
        when(lessons.findAll()).thenReturn(List.of());
        answers.put("activeMilestoneCourseId", "5");
        answers.put("activeMilestoneLessonId", "77");
        service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        verify(progress).markLessonCompleted(10L, 5L, 77L);
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Normal
    // @P MIDTERM exam #8 of course #5 is not linked; course lessons #1 (order 1) and exam lesson #3 (order 2) and #3 is given in the form; user completed #1
    // @I examId=8, userId=10, all answers right, activeMilestoneLessonId=3
    // @E Return: lesson #3 (from the form, found in the course) is marked completed
    @Test
    @DisplayName("UTC_EXAM_015 midterm completes the chosen course lesson")
    void UTC_EXAM_015() {
        exam(8, "MIDTERM", 5L, 60, "PUBLISHED");
        questions(5, 5);
        lesson(1, 1, "VIDEO", null);
        lesson(3, 2, "VIDEO", null);
        when(progress.getCompletedLessonIds(10L, 5L)).thenReturn(Set.of(1L, 3L));
        answers.put("activeMilestoneLessonId", "3");
        service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        verify(progress).markLessonCompleted(10L, 5L, 3L);
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Normal
    // @P FINAL exam #8 of course #5 is not linked; lessons #1, #2, exam lessons #3 and #6 (no exam id); user completed #1, #2; all answers right
    // @I examId=8, userId=10, timeSpent=600
    // @E Return: the last exam lesson #6 is marked completed (#3 is not)
    @Test
    @DisplayName("UTC_EXAM_016 final completes last exam lesson")
    void UTC_EXAM_016() {
        exam(8, "FINAL", 5L, 60, "PUBLISHED");
        questions(5, 5);
        lesson(1, 1, "VIDEO", null); lesson(2, 2, "VIDEO", null); lesson(3, 3, "EXAM", null); lesson(6, 6, "EXAM", null);
        when(progress.getCompletedLessonIds(10L, 5L)).thenReturn(Set.of(1L, 2L, 3L));
        service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        verify(progress).markLessonCompleted(10L, 5L, 6L);
        verify(progress, never()).markLessonCompleted(10L, 5L, 3L);
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Abnormal
    // @P MILESTONE exam #8 of course #5 linked to lesson #4; marking the lesson completed throws RuntimeException
    // @I examId=8, userId=10, all answers right
    // @E Return: result is still saved (persistentSaved=true)
    // @E Log Message: "Could not auto-mark milestone lesson 4 completed: progress down"
    @Test
    @DisplayName("UTC_EXAM_017 lesson completion failure is ignored")
    void UTC_EXAM_017() {
        exam(8, "MILESTONE", 5L, 60, "PUBLISHED");
        questions(5, 5);
        lesson(4, 1, "EXAM", 8L);
        when(progress.markLessonCompleted(anyLong(), anyLong(), anyLong())).thenThrow(new RuntimeException("progress down"));
        ExamResultResponse r = service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        assertThat(r.isPersistentSaved()).isTrue();
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Abnormal
    // @P MILESTONE exam #8 of course #5 linked to lesson #4; user answers 2 of 5 right (40 < 60)
    // @I examId=8, userId=10, timeSpent=600
    // @E Return: passed=false; no lesson is marked completed
    @Test
    @DisplayName("UTC_EXAM_018 failed milestone completes nothing")
    void UTC_EXAM_018() {
        exam(8, "MILESTONE", 5L, 60, "PUBLISHED");
        questions(5, 2);
        lesson(4, 1, "EXAM", 8L);
        ExamResultResponse r = service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        assertThat(r.getPassed()).isFalse();
        verify(progress, never()).markLessonCompleted(anyLong(), anyLong(), anyLong());
    }

    // @G evaluateAndSaveSubmission(Long examId, Long userId, Map formParams, Integer timeSpentSeconds)
    // @T Boundary
    // @P MILESTONE exam #8 (passing score 80) of course #5 linked to lesson #4; user answers 4 of 5 right (80)
    // @I examId=8, userId=10, timeSpent=600
    // @E Return: score=80, passed=true (score equal to the custom passing score)
    @Test
    @DisplayName("UTC_EXAM_019 milestone custom passing score")
    void UTC_EXAM_019() {
        Exam e = exam(8, "MILESTONE", 5L, 60, "PUBLISHED");
        e.setPassingScore(80);
        questions(5, 4);
        lesson(4, 1, "EXAM", 8L);
        ExamResultResponse r = service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        assertThat(r.getScore()).isEqualTo(80);
        assertThat(r.getPassed()).isTrue();
    }
}
