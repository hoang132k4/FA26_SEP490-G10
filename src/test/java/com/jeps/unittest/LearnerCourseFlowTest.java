package com.jeps.unittest;

import com.jeps.modules.aisupplementary.entity.AiSupplementaryPath;
import com.jeps.modules.aisupplementary.repository.AiSupplementaryPathRepository;
import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.dto.ExamRecommendationDto;
import com.jeps.modules.course.dto.RecommendedCourseItem;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.impl.CourseRecommendationServiceImpl;
import com.jeps.modules.course.service.impl.CourseRegistrationServiceImpl;
import com.jeps.modules.course.service.impl.CourseServiceImpl;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.ExamResultResponse.SkillScoreDto;
import com.jeps.modules.order.service.OrderService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Report 5.1 – sheet LearnerCourseService: activating a paid registration, free access, AI study path creation,
 * course recommendations from exam results and lesson counts. Each test carries its report row in the "// @" lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LearnerCourseFlowTest {

    @Mock CourseRegistrationRepository registrations;
    @Mock CourseRepository courses;
    @Mock UserRepository users;
    @Mock OrderService orders;
    @Mock LessonRepository lessons;
    @Mock AiSupplementaryPathRepository paths;
    final CoursePriceCalculator calc = new CoursePriceCalculator();
    CourseRegistrationServiceImpl registrationService;
    CourseRecommendationServiceImpl recommendationService;
    CourseServiceImpl courseService;
    User user;
    Course course;
    CourseRegistration pending;

    @BeforeEach
    void setUp() {
        registrationService = new CourseRegistrationServiceImpl(registrations, courses, users, calc, orders);
        ReflectionTestUtils.setField(registrationService, "aiSupplementaryPathRepository", paths);
        recommendationService = new CourseRecommendationServiceImpl(courses, registrations, users);
        courseService = new CourseServiceImpl(courses, lessons);
        user = Fx.user(10, "learner@jeps.edu.vn");
        user.setTargetJlptLevel(null);
        user.setCurrentJlptLevel("N5");
        course = Fx.course(100, "JLPT N4 Toàn diện", "N4", "PUBLISHED");
        course.setPrice(500000.0);
        course.setEnrollmentCount(5);
        pending = Fx.registration(user, course, CourseRegistration.STATUS_PENDING_PAYMENT);
        pending.setId(500L);
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(user));
        when(users.findById(10L)).thenReturn(Optional.of(user));
        when(courses.findById(100L)).thenAnswer(i -> Optional.of(course));
        when(registrations.save(any(CourseRegistration.class))).thenAnswer(i -> {
            CourseRegistration r = i.getArgument(0);
            if (r.getId() == null) r.setId(900L);
            return r;
        });
        when(registrations.findForUpdateByIdAndUserIdAndCourseId(500L, 10L, 100L)).thenReturn(Optional.of(pending));
        when(paths.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(anyLong(), anyLong())).thenReturn(Optional.empty());
    }

    // ---------- fixtures ----------

    private static Course published(long id, String title, String level) {
        return Fx.course(id, title, level, "PUBLISHED");
    }

    private static SkillScoreDto skill(String name, int total, Integer pct, Boolean below, String status) {
        return SkillScoreDto.builder().skillName(name).skillGroup(name.toUpperCase()).totalQuestions(total)
                .percentage(pct == null ? null : BigDecimal.valueOf(pct)).belowMinimum(below).status(status).build();
    }

    private AiSupplementaryPath savedPath() {
        ArgumentCaptor<AiSupplementaryPath> path = ArgumentCaptor.forClass(AiSupplementaryPath.class);
        verify(paths).save(path.capture());
        return path.getValue();
    }

    private static List<Long> ids(ExamRecommendationDto dto) {
        return dto.getAllRecommendations().stream().map(i -> i.getCourse().getId()).toList();
    }

    // ---------- completePaidRegistration ----------

    // @G completePaidRegistration(Long userId, Long courseId, Long registrationId, BigDecimal paidAmount, String paymentMethod)
    // @T Normal
    // @P Registration #500 of learner #10 (no target level, current N5) for course #100 (N4, 5 learners) is PENDING_PAYMENT; learner has no AI study path for the course
    // @I userId=10, courseId=100, registrationId=500, paidAmount=350000, paymentMethod="SEPAY"
    // @E Return: registration ACTIVE, paidAmount 350000.0, method SEPAY; course has 6 learners; order created; AI study path saved (user 10, course 100, target N4, current N5, ACTIVE); learner target level set to N4
    @Test
    @DisplayName("UTC_LCS_022 activate paid registration")
    void UTC_LCS_022() {
        CourseRegistration r = registrationService.completePaidRegistration(10L, 100L, 500L, new BigDecimal("350000"), "SEPAY");
        assertThat(r.getStatus()).isEqualTo(CourseRegistration.STATUS_ACTIVE);
        assertThat(r.getPaidAmount()).isEqualTo(350000.0);
        assertThat(r.getPaymentMethod()).isEqualTo("SEPAY");
        assertThat(course.getEnrollmentCount()).isEqualTo(6);
        verify(orders).createForRegistration(r);
        AiSupplementaryPath path = savedPath();
        assertThat(path.getUserId()).isEqualTo(10L);
        assertThat(path.getCourseId()).isEqualTo(100L);
        assertThat(path.getTargetLevel()).isEqualTo("N4");
        assertThat(path.getCurrentLevel()).isEqualTo("N5");
        assertThat(path.getPathStatus()).isEqualTo("ACTIVE");
        assertThat(user.getTargetJlptLevel()).isEqualTo("N4");
        verify(users).save(user);
    }

    // @G completePaidRegistration(Long userId, Long courseId, Long registrationId, BigDecimal paidAmount, String paymentMethod)
    // @T Abnormal
    // @P Registration #500 exists for learner #10 and course #100
    // @I (1) paidAmount=null; (2) paidAmount=0; (3) registration ACTIVE, paidAmount=350000; (4) registration CANCELLED; (5) registrationId=999
    // @E Exception: (1)(2) IllegalArgumentException "Số tiền thanh toán không hợp lệ."; (4) IllegalStateException "Đăng ký khóa học không thể được kích hoạt từ trạng thái hiện tại."; (5) SecurityException "Không tìm thấy đăng ký thanh toán cần kích hoạt."
    // @E Return: (3) the ACTIVE registration unchanged, no new order
    @Test
    @DisplayName("UTC_LCS_023 paid registration cannot be activated")
    void UTC_LCS_023() {
        assertThatThrownBy(() -> registrationService.completePaidRegistration(10L, 100L, 500L, null, "SEPAY"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Số tiền thanh toán không hợp lệ.");
        assertThatThrownBy(() -> registrationService.completePaidRegistration(10L, 100L, 500L, BigDecimal.ZERO, "SEPAY"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Số tiền thanh toán không hợp lệ.");
        pending.setStatus(" active ");
        assertThat(registrationService.completePaidRegistration(10L, 100L, 500L, BigDecimal.TEN, "SEPAY")).isSameAs(pending);
        pending.setStatus("CANCELLED");
        assertThatThrownBy(() -> registrationService.completePaidRegistration(10L, 100L, 500L, BigDecimal.TEN, "SEPAY"))
                .isInstanceOf(IllegalStateException.class).hasMessage("Đăng ký khóa học không thể được kích hoạt từ trạng thái hiện tại.");
        assertThatThrownBy(() -> registrationService.completePaidRegistration(10L, 100L, 999L, BigDecimal.TEN, "SEPAY"))
                .isInstanceOf(SecurityException.class).hasMessage("Không tìm thấy đăng ký thanh toán cần kích hoạt.");
        verify(orders, never()).createForRegistration(any());
    }

    // ---------- AI study path on activation ----------

    // @G registerCourse(Long userId, CourseRegistrationRequest request) – AI study path on activation
    // @T Normal
    // @P Free courses: #201 level blank titled "Khóa N3 cấp tốc", #202 level null titled "Nhập môn tiếng Nhật"; learner #10 has current level blank and target level "N2"
    // @I registerCourse(10, courseId 201), then registerCourse(10, courseId 202)
    // @E Return: both ACTIVE FREE registrations; AI paths saved with target "N3" (from title) and "Chưa xác định", current "UNKNOWN"; learner target level stays "N2"
    @Test
    @DisplayName("UTC_LCS_015 AI path level from course title")
    void UTC_LCS_015() {
        user.setCurrentJlptLevel(" ");
        user.setTargetJlptLevel("N2");
        Course n3 = published(201, "Khóa N3 cấp tốc", " ");
        Course basic = published(202, "Nhập môn tiếng Nhật", null);
        when(courses.findById(201L)).thenReturn(Optional.of(n3));
        when(courses.findById(202L)).thenReturn(Optional.of(basic));
        registrationService.registerCourse(10L, CourseRegistrationRequest.builder().courseId(201L).build());
        registrationService.registerCourse(10L, CourseRegistrationRequest.builder().courseId(202L).build());
        ArgumentCaptor<AiSupplementaryPath> path = ArgumentCaptor.forClass(AiSupplementaryPath.class);
        verify(paths, org.mockito.Mockito.times(2)).save(path.capture());
        assertThat(path.getAllValues()).extracting(AiSupplementaryPath::getTargetLevel).containsExactly("N3", "Chưa xác định");
        assertThat(path.getAllValues()).extracting(AiSupplementaryPath::getCurrentLevel).containsOnly("UNKNOWN");
        assertThat(user.getTargetJlptLevel()).isEqualTo("N2");
        verify(users, never()).save(any());
    }

    // @G registerCourse(Long userId, CourseRegistrationRequest request) – AI study path on activation
    // @T Abnormal
    // @P Free course #203 (N5); (1) learner already has an AI path for it; (2) reading AI paths fails with RuntimeException "db down"
    // @I registerCourse(10, courseId 203) twice
    // @E Return: both registrations are ACTIVE and orders created; no AI path saved
    // @E Log Message: "Could not auto-generate AiSupplementaryPath on course registration: db down"
    @Test
    @DisplayName("UTC_LCS_016 AI path exists or fails")
    void UTC_LCS_016() {
        Course free = published(203, "N5 miễn phí", "N5");
        when(courses.findById(203L)).thenReturn(Optional.of(free));
        when(paths.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(10L, 203L))
                .thenReturn(Optional.of(AiSupplementaryPath.builder().id(1L).build()))
                .thenThrow(new RuntimeException("db down"));
        assertThat(registrationService.registerCourse(10L, CourseRegistrationRequest.builder().courseId(203L).build()).getStatus())
                .isEqualTo(CourseRegistration.STATUS_ACTIVE);
        assertThat(registrationService.registerCourse(10L, CourseRegistrationRequest.builder().courseId(203L).build()).getStatus())
                .isEqualTo(CourseRegistration.STATUS_ACTIVE);
        verify(paths, never()).save(any());
        verify(orders, org.mockito.Mockito.times(2)).createForRegistration(any());
    }

    // ---------- pending registration ----------

    // @G getPendingRegistrationForUpdate(Long userId, Long registrationId)
    // @T Abnormal
    // @P Registration #500 of learner #10 for course #100
    // @I (1) registrationId=null; (2) registration not found; (3) row lock returns nothing; (4) registration ACTIVE; (5) registration PENDING_PAYMENT
    // @E Exception: (1)(2)(3) SecurityException "Không tìm thấy đăng ký khóa học."; (4) IllegalStateException "Đăng ký khóa học không còn chờ thanh toán."
    // @E Return: (5) the locked registration #500
    @Test
    @DisplayName("UTC_LCS_024 pending registration for payment")
    void UTC_LCS_024() {
        assertThatThrownBy(() -> registrationService.getPendingRegistrationForUpdate(10L, null))
                .isInstanceOf(SecurityException.class).hasMessage("Không tìm thấy đăng ký khóa học.");
        assertThatThrownBy(() -> registrationService.getPendingRegistrationForUpdate(10L, 500L))
                .isInstanceOf(SecurityException.class).hasMessage("Không tìm thấy đăng ký khóa học.");
        when(registrations.findByIdAndUserIdWithCourse(500L, 10L)).thenReturn(Optional.of(pending));
        when(registrations.findForUpdateByIdAndUserIdAndCourseId(500L, 10L, 100L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> registrationService.getPendingRegistrationForUpdate(10L, 500L))
                .isInstanceOf(SecurityException.class).hasMessage("Không tìm thấy đăng ký khóa học.");
        when(registrations.findForUpdateByIdAndUserIdAndCourseId(500L, 10L, 100L)).thenReturn(Optional.of(pending));
        pending.setStatus("ACTIVE");
        assertThatThrownBy(() -> registrationService.getPendingRegistrationForUpdate(10L, 500L))
                .isInstanceOf(IllegalStateException.class).hasMessage("Đăng ký khóa học không còn chờ thanh toán.");
        pending.setStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
        assertThat(registrationService.getPendingRegistrationForUpdate(10L, 500L)).isSameAs(pending);
    }

    // @G createPendingRegistration(Long userId, CourseRegistrationRequest request)
    // @T Normal
    // @P Paid course #100 (500,000 VND)
    // @I (1) learner already has PENDING_PAYMENT registration #500; (2) learner has an ACTIVE registration; (3) course #100 becomes free
    // @E Return: (1) existing registration #500, nothing saved
    // @E Exception: (2) IllegalStateException "Bạn đã đăng ký khóa học này trước đó. Vui lòng vào trang học tập để tiếp tục."; (3) IllegalStateException "Khóa học miễn phí không cần thanh toán."
    @Test
    @DisplayName("UTC_LCS_004 pending registration reuse")
    void UTC_LCS_004() {
        CourseRegistrationRequest req = CourseRegistrationRequest.builder().courseId(100L).build();
        when(registrations.findForUpdateByUserIdAndCourseId(10L, 100L)).thenReturn(Optional.of(pending));
        assertThat(registrationService.createPendingRegistration(10L, req)).isSameAs(pending);
        verify(registrations, never()).save(any());
        CourseRegistration active = Fx.registration(user, course, "ACTIVE");
        when(registrations.findForUpdateByUserIdAndCourseId(10L, 100L)).thenReturn(Optional.of(active));
        assertThatThrownBy(() -> registrationService.createPendingRegistration(10L, req)).isInstanceOf(IllegalStateException.class)
                .hasMessage("Bạn đã đăng ký khóa học này trước đó. Vui lòng vào trang học tập để tiếp tục.");
        course.setPrice(0.0);
        assertThatThrownBy(() -> registrationService.createPendingRegistration(10L, req)).isInstanceOf(IllegalStateException.class)
                .hasMessage("Khóa học miễn phí không cần thanh toán.");
    }

    // @G ensureFreeRegistrationForAccess(Long userId, Long courseId) / isUserEnrolled / getUserRegistrations / getRegistrationById
    // @T Normal
    // @P Learner #10 registrations: ACTIVE #1, COMPLETED #2, CANCELLED #3; course #100 is paid
    // @I ensureFreeRegistrationForAccess(null, 100), (10, 100) with CANCELLED existing; isUserEnrolled(null, 100), (10, 100); getUserRegistrations(10); getRegistrationById(null, 1)
    // @E Return: empty, empty; false, true; registrations #1 and #2 only; null
    @Test
    @DisplayName("UTC_LCS_006 registration lookups")
    void UTC_LCS_006() {
        CourseRegistration a = Fx.registration(user, course, "ACTIVE");
        a.setId(1L);
        CourseRegistration c = Fx.registration(user, course, "completed");
        c.setId(2L);
        CourseRegistration x = Fx.registration(user, course, "CANCELLED");
        x.setId(3L);
        when(registrations.findByUserIdAndCourseId(10L, 100L)).thenReturn(Optional.of(x));
        when(registrations.existsEligibleByUserIdAndCourseId(10L, 100L)).thenReturn(true);
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(a, c, x));
        assertThat(registrationService.ensureFreeRegistrationForAccess(null, 100L)).isEmpty();
        assertThat(registrationService.ensureFreeRegistrationForAccess(10L, 100L)).isEmpty();
        assertThat(registrationService.isUserEnrolled(null, 100L)).isFalse();
        assertThat(registrationService.isUserEnrolled(10L, 100L)).isTrue();
        assertThat(registrationService.getUserRegistrations(10L)).containsExactly(a, c);
        assertThat(registrationService.getRegistrationById(null, 1L)).isNull();
    }

    @Test
    void enrollmentLoadedOnceForAllRecommendations() {
        Course first = published(1, "N4", "N4");
        Course second = published(2, "N4", "N4");
        Course third = published(3, "N4", "N4");
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(first, second, third));
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(
                Fx.registration(user, first, " completed "), Fx.registration(user, second, "PENDING_PAYMENT"),
                Fx.registration(user, third, "ACTIVE")));
        var result = ExamResultResponse.builder().percentage(BigDecimal.valueOf(60)).jlptLevel("N4").build();
        var dto = recommendationService.getRecommendationsFromExamResult(result, 10L, "N4", "NO", "N4");
        assertThat(dto.getAllRecommendations()).hasSizeGreaterThanOrEqualTo(2)
                .allSatisfy(item -> assertThat(item.isEnrolled()).isEqualTo(!item.getCourse().getId().equals(2L)));
        var guest = recommendationService.getRecommendationsFromExamResult(result, null, "N4", "NO", "N4");
        assertThat(guest.getAllRecommendations()).noneMatch(RecommendedCourseItem::isEnrolled);
        verify(registrations).findByUserIdWithCourse(10L);
        verify(registrations, never()).existsEligibleByUserIdAndCourseId(anyLong(), anyLong());
    }

    // ---------- recommendations from exam result ----------

    // @G getRecommendationsFromExamResult(ExamResultResponse examResult, Long userId, String targetLevel, String hasStudied, String assignedLevel)
    // @T Normal
    // @P Published courses: #1 "N3 Cơ bản", #2 "N3 Toàn diện", #3 "N3 Nổi bật" (featured), #4 "Kanji N3 chuyên sâu", #5 "Nghe hiểu N3", #6 "N2 Toàn diện", #7 "Luyện đề N3 thực chiến"; learner #10 is enrolled in #2
    // @I result 85 %, level N4, canonical skills Kanji 40 %, Nghe 45 % below minimum, Ngữ pháp 90 %, Đọc 0 questions; userId=10, targetLevel=null, hasStudied="NO", assignedLevel=null
    // @E Return: target N3, assessed N4; title "Nền tảng N4 vững chắc (85%), sẵn sàng bứt phá lên N3"; badge "bg-success text-white shadow-sm"; recommendations #2 (primary, enrolled, 98 %), #4 (Chuyên sâu Kanji, 89 %), #5 (Chuyên sâu Nghe, 87 %), #6 (next level N2), #7 (practice); assessment OK
    @Test
    @DisplayName("UTC_LCS_018 recommendation for strong result")
    void UTC_LCS_018() {
        Course featured = published(3, "N3 Nổi bật", "N3");
        featured.setFeatured(true);
        Course kanji = published(4, "Kanji N3 chuyên sâu", "N3");
        kanji.setCoveredSkills("Kanji");
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(published(1, "N3 Cơ bản", "N3"),
                published(2, "N3 Toàn diện", "N3"), featured, kanji, published(5, "Nghe hiểu N3", "N3"),
                published(6, "N2 Toàn diện", "N2"), published(7, "Luyện đề N3 thực chiến", "N3")));
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(
                Fx.registration(user, published(2, "N3", "N3"), " ACTIVE ")));
        ExamResultResponse result = ExamResultResponse.builder().percentage(BigDecimal.valueOf(85)).jlptLevel("n4")
                .canonicalSkills(List.of(skill("Kanji", 10, 40, false, "ASSESSED"), skill("Nghe", 10, 45, true, "ASSESSED"),
                        skill("Ngữ pháp", 10, 90, false, "ASSESSED"), skill("Đọc", 0, 0, false, "ASSESSED"))).build();
        ExamRecommendationDto dto = recommendationService.getRecommendationsFromExamResult(result, 10L, null, "NO", null);
        assertThat(dto.getTargetLevel()).isEqualTo("N3");
        assertThat(dto.getCurrentAssessedLevel()).isEqualTo("N4");
        assertThat(dto.getEvaluationTitle()).isEqualTo("Nền tảng N4 vững chắc (85%), sẵn sàng bứt phá lên N3");
        assertThat(dto.getAssessmentBadgeClass()).isEqualTo("bg-success text-white shadow-sm");
        assertThat(ids(dto)).containsExactly(2L, 4L, 5L, 6L, 7L);
        assertThat(dto.getPrimaryCourse().isEnrolled()).isTrue();
        assertThat(dto.getPrimaryCourse().getMatchPercentage()).isEqualTo(98);
        assertThat(dto.getAllRecommendations()).extracting(RecommendedCourseItem::getTag)
                .containsExactly("Lộ trình tối ưu", "Chuyên sâu Kanji", "Chuyên sâu Nghe", "Lộ trình nâng cao", "Luyện thi thực chiến");
        assertThat(dto.getAllRecommendations().get(2).getMatchPercentage()).isEqualTo(87);
        assertThat(dto.isAssessmentOk()).isTrue();
    }

    // @G getRecommendationsFromExamResult(ExamResultResponse examResult, Long userId, String targetLevel, String hasStudied, String assignedLevel)
    // @T Normal
    // @P Published courses: #11 "N5 Toàn diện", #12 "N5 Chữ Hán" (N5, covered skills "Kanji"), #13 "N4 Toàn diện"
    // @I result 50 %, weakest skill "Chữ Hán", skill breakdown only NOT_ASSESSED; userId=null, targetLevel=" n4 ", hasStudied=null, assignedLevel=" n5 "
    // @E Return: badge "Cần củng cố thêm (50%)" (warning), primary #11 (N5, tag "Nền tảng cốt lõi", 92 %), skill gap course #12 "Khắc phục điểm yếu" (88 %), not enrolled; assessment not OK
    @Test
    @DisplayName("UTC_LCS_019 recommendation for average result")
    void UTC_LCS_019() {
        Course kanji = published(12, "N5 Chữ Hán", "N5");
        kanji.setCoveredSkills("Kanji");
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(published(11, "N5 Toàn diện", "N5"), kanji,
                published(13, "N4 Toàn diện", "N4")));
        ExamResultResponse result = ExamResultResponse.builder().percentage(BigDecimal.valueOf(50)).weakestSkill("Chữ Hán")
                .skillBreakdown(List.of(skill("Nghe", 10, 10, true, "NOT_ASSESSED"))).build();
        ExamRecommendationDto dto = recommendationService.getRecommendationsFromExamResult(result, null, " n4 ", null, " n5 ");
        assertThat(dto.getAssessmentBadgeText()).isEqualTo("Cần củng cố thêm (50%)");
        assertThat(dto.getAssessmentBadgeClass()).contains("bg-warning-subtle");
        assertThat(dto.getPrimaryCourse().getCourse().getId()).isEqualTo(11L);
        assertThat(dto.getPrimaryCourse().getTag()).isEqualTo("Nền tảng cốt lõi");
        assertThat(dto.getPrimaryCourse().getMatchPercentage()).isEqualTo(92);
        assertThat(dto.getSkillGapCourse().getCourse().getId()).isEqualTo(12L);
        assertThat(dto.getSkillGapCourse().getTag()).isEqualTo("Khắc phục điểm yếu");
        assertThat(dto.getSkillGapCourse().isEnrolled()).isFalse();
        assertThat(dto.isAssessmentOk()).isFalse();
    }

    // @G getRecommendationsFromExamResult(ExamResultResponse examResult, Long userId, String targetLevel, String hasStudied, String assignedLevel)
    // @T Boundary
    // @P Published courses: #21 "Khóa N4 A" (N4), #22 "Khóa N4 B" (N4), #23 "Khóa N1" (N1)
    // @I (1) result null; (2) result 30 % without level, hasStudied="YES"; (3) result 65 % level N2, hasStudied="NO", userId=10
    // @E Return: (1) null; (2) assessed N5 = target N5, title "Khuyến nghị xây dựng lại nền móng vững chắc từ gốc", badge "Chưa đạt chuẩn (30%)", no course recommended (no N5 course); (3) target N1, badge "Đạt chuẩn cơ bản (65%)", no N2 course so only course #23 (target level) is added as "Khóa học bổ trợ"
    @Test
    @DisplayName("UTC_LCS_020 recommendation for weak or missing result")
    void UTC_LCS_020() {
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(published(21, "Khóa N4 A", "N4"),
                published(22, "Khóa N4 B", "N4"), published(23, "Khóa N1", "N1")));
        assertThat(recommendationService.getRecommendationsFromExamResult(null, 10L, null, null, null)).isNull();
        ExamRecommendationDto weak = recommendationService.getRecommendationsFromExamResult(
                ExamResultResponse.builder().percentage(BigDecimal.valueOf(30)).build(), 10L, null, "YES", null);
        assertThat(weak.getTargetLevel()).isEqualTo("N5");
        assertThat(weak.getCurrentAssessedLevel()).isEqualTo("N5");
        assertThat(weak.getEvaluationTitle()).isEqualTo("Khuyến nghị xây dựng lại nền móng vững chắc từ gốc");
        assertThat(weak.getAssessmentBadgeText()).isEqualTo("Chưa đạt chuẩn (30%)");
        assertThat(weak.getAllRecommendations()).isEmpty();
        assertThat(weak.getPrimaryCourse()).isNull();
        ExamRecommendationDto mid = recommendationService.getRecommendationsFromExamResult(
                ExamResultResponse.builder().percentage(BigDecimal.valueOf(65)).jlptLevel("N2").build(), 10L, null, "NO", null);
        assertThat(mid.getTargetLevel()).isEqualTo("N1");
        assertThat(mid.getAssessmentBadgeText()).isEqualTo("Đạt chuẩn cơ bản (65%)");
        assertThat(ids(mid)).containsExactly(23L);
        assertThat(mid.getAllRecommendations().get(0).getTag()).isEqualTo("Khóa học bổ trợ");
    }

    // @G getRecommendationsFromExamResult(ExamResultResponse examResult, Long userId, String targetLevel, String hasStudied, String assignedLevel)
    // @T Normal
    // @P Published courses: #31 "Từ vựng N4" (N4), #32 "Đọc hiểu N4" (N4), #33 "N4 Toàn diện" (N4)
    // @I result 70 %, level N4, target "N4", canonical skills: Từ vựng 40 %, Đọc 35 %, Nghe (no name, group "Listening") 20 %
    // @E Return: primary #33 "Lộ trình tối ưu" (95 %); skill gap courses ordered by weakest first: no listening course, then #32 for Đọc (89 %), #31 for Từ vựng (87 %)
    @Test
    @DisplayName("UTC_LCS_021 recommendation per weak skill")
    void UTC_LCS_021() {
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(published(31, "Từ vựng N4", "N4"),
                published(32, "Đọc hiểu N4", "N4"), published(33, "N4 Toàn diện", "N4")));
        SkillScoreDto listening = skill("x", 10, 20, false, "ASSESSED");
        listening.setSkillName(" ");
        listening.setSkillGroup("Listening");
        ExamResultResponse result = ExamResultResponse.builder().percentage(BigDecimal.valueOf(70)).jlptLevel("N4")
                .canonicalSkills(Arrays.asList(skill("Từ vựng", 10, 40, null, "ASSESSED"), skill("Đọc", 10, 35, false, "ASSESSED"), listening))
                .build();
        ExamRecommendationDto dto = recommendationService.getRecommendationsFromExamResult(result, null, "N4", "NO", null);
        assertThat(ids(dto)).containsExactly(33L, 32L, 31L);
        assertThat(dto.getPrimaryCourse().getMatchPercentage()).isEqualTo(95);
        assertThat(dto.getAllRecommendations()).extracting(RecommendedCourseItem::getMatchPercentage).containsExactly(95, 89, 87);
    }

    // ---------- recommendations for learner / course lessons ----------

    // @G getRecommendationsForLearner(Long userId)
    // @T Normal
    // @P Learner #10 current N3, target N2, enrolled (ACTIVE) in course #41; published N2 course #41, N3 course #42
    // @I (1) userId=10; (2) userId=null when no N4/N5 course exists and 4 published courses #51-#54
    // @E Return: (1) #41 (98 %, "Mục tiêu trọng tâm", enrolled) and #42 (92 %, "Nền tảng bổ trợ"); (2) the first 3 published courses with 85 % "Khóa học nổi bật"
    @Test
    @DisplayName("UTC_LCS_010 recommendations for learner")
    void UTC_LCS_010() {
        user.setCurrentJlptLevel("N3");
        user.setTargetJlptLevel("N2");
        Course c41 = published(41, "N2", "N2");
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(Fx.registration(user, c41, "ACTIVE"),
                Fx.registration(user, published(49, "x", "N1"), "CANCELLED")));
        when(courses.findByLevelAndStatus("N2", "PUBLISHED")).thenReturn(List.of(c41));
        when(courses.findByLevelAndStatus("N3", "PUBLISHED")).thenReturn(List.of(published(42, "N3", "N3")));
        List<RecommendedCourseItem> items = recommendationService.getRecommendationsForLearner(10L);
        assertThat(items).extracting(i -> i.getCourse().getId()).containsExactly(41L, 42L);
        assertThat(items).extracting(RecommendedCourseItem::getMatchPercentage).containsExactly(98, 92);
        assertThat(items.get(0).isEnrolled()).isTrue();
        assertThat(items.get(1).getTag()).isEqualTo("Nền tảng bổ trợ");
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(published(51, "a", "N1"),
                published(52, "b", "N1"), published(53, "c", "N1"), published(54, "d", "N1")));
        List<RecommendedCourseItem> popular = recommendationService.getRecommendationsForLearner(null);
        assertThat(popular).extracting(i -> i.getCourse().getId()).containsExactly(51L, 52L, 53L);
        assertThat(popular).extracting(RecommendedCourseItem::getTag).containsOnly("Khóa học nổi bật");
    }

    // @G populateVisibleLessonCounts(List<Course>) / getCourseLessons(Long) / groupLessonsBySection(List<Lesson>) / getOtherCourses(Long, String, int)
    // @T Normal
    // @P Courses #1, #2, #3; visible lesson counts: #1 = 4, #2 = 2, bad row ["x", 1]; course #1 lessons: A (section "Chương 1"), B (INACTIVE), C (blank section); published N4 courses #1, #2, #3
    // @I populateVisibleLessonCounts([#1, #2, #3, null]); getCourseLessons(1); groupLessonsBySection(lessons of course #1); getOtherCourses(1, "N4", 1) and limit 0
    // @E Return: counts 4, 2, 0; lessons A and C; sections "Chương 1" → [A], "Chương 1: Bài học căn bản" → [C]; other courses [#2]; limit 0 gives empty list
    @Test
    @DisplayName("UTC_LCS_025 course lessons and counts")
    void UTC_LCS_025() {
        Course c1 = published(1, "Một", "N4");
        Course c2 = published(2, "Hai", "N4");
        Course c3 = published(3, "Ba", "N4");
        when(lessons.countVisibleByCourseIds(any())).thenReturn(List.of(new Object[]{1L, 4L}, new Object[]{2, 2}, new Object[]{"x", 1}));
        courseService.populateVisibleLessonCounts(new ArrayList<>(Arrays.asList(c1, c2, c3, null)));
        assertThat(List.of(c1, c2, c3)).extracting(Course::getVisibleLessonCount).containsExactly(4, 2, 0);
        Lesson a = Lesson.builder().title("A").sectionName("Chương 1").status("ACTIVE").build();
        Lesson b = Lesson.builder().title("B").status(" inactive ").build();
        Lesson c = Lesson.builder().title("C").sectionName(" ").build();
        when(lessons.findByCourseIdOrderByOrderIndexAsc(1L)).thenReturn(List.of(a, b, c));
        List<Lesson> visible = courseService.getCourseLessons(1L);
        assertThat(visible).containsExactly(a, c);
        Map<String, List<Lesson>> sections = courseService.groupLessonsBySection(visible);
        assertThat(sections).containsOnlyKeys("Chương 1", "Chương 1: Bài học căn bản");
        assertThat(sections.get("Chương 1: Bài học căn bản")).containsExactly(c);
        when(courses.findByLevelAndStatus("N4", "PUBLISHED")).thenReturn(List.of(c1, c2, c3));
        assertThat(courseService.getOtherCourses(1L, "N4", 1)).containsExactly(c2);
        assertThat(courseService.getOtherCourses(1L, "N4", 0)).isEmpty();
        assertThat(courseService.getCourseLessons(null)).isEmpty();
        assertThat(courseService.groupLessonsBySection(List.of())).isEmpty();
    }

    @Test
    void courseGapUsesFirstAvailableWeakSkillAndNamesOnlyThatSkill() {
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(
                published(31, "Từ vựng N4", "N4"), published(32, "Đọc hiểu N4", "N4"), published(33, "N4 Toàn diện", "N4")));
        var result = ExamResultResponse.builder().percentage(BigDecimal.valueOf(42)).jlptLevel("N4")
                .weakestSkill("Nghe hiểu, Đọc hiểu, Kiến thức ngôn ngữ, Đọc hiểu").build();
        assertThat(result.weakSkillNames()).containsExactly("Nghe hiểu", "Đọc hiểu", "Kiến thức ngôn ngữ");
        var dto = recommendationService.getRecommendationsFromExamResult(result, null, "N4", "NO", "N4");
        var gap = dto.getAllRecommendations().get(1);
        assertThat(gap.getCourse().getId()).isEqualTo(32L);
        assertThat(gap.getMatchReason()).contains("Đọc hiểu").doesNotContain("Nghe hiểu", "Kiến thức ngôn ngữ");
    }

    @Test
    void noWeakSkillHidesGapBadgeAndAvoidsInventedNames() throws Exception {
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(
                published(32, "Đọc hiểu N4", "N4"), published(33, "N4 Toàn diện", "N4")));
        var result = ExamResultResponse.builder().percentage(BigDecimal.valueOf(55)).jlptLevel("N4")
                .canonicalSkills(List.of(skill("Đọc hiểu", 10, 50, false, "ASSESSED"))).build();
        var dto = recommendationService.getRecommendationsFromExamResult(result, null, "N4", "NO", "N4");
        assertThat(dto.getWeakestSkill()).isNull();
        assertThat(dto.getStrongestSkill()).isNull();
        assertThat(dto.getEvaluationSummary()).doesNotContain("null", "Ngữ pháp");
        assertThat(dto.getAllRecommendations()).extracting(RecommendedCourseItem::getTag)
                .doesNotContain("Chuyên sâu Đọc hiểu", "Khắc phục điểm yếu");
        var engine = new org.thymeleaf.spring6.SpringTemplateEngine();
        engine.setTemplateResolver(new org.thymeleaf.templateresolver.StringTemplateResolver());
        var context = new org.thymeleaf.context.Context();
        context.setVariable("recommendationData", dto);
        context.setVariable("examRecommendation", dto);
        for (String page : List.of("exam/result", "learning/recommended-courses")) {
            String html = new org.springframework.core.io.ClassPathResource("templates/pages/" + page + ".html")
                    .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            int label = html.indexOf("Cần bù đắp");
            String badge = html.substring(html.lastIndexOf("<span", label), html.indexOf("</span>", label) + 7);
            assertThat(engine.process(badge, context)).doesNotContain("Cần bù đắp");
        }
    }
}
