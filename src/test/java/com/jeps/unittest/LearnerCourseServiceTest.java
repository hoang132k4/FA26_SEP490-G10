package com.jeps.unittest;

import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.dto.ExamRecommendationDto;
import com.jeps.modules.course.dto.RecommendedCourseItem;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.impl.CourseRecommendationServiceImpl;
import com.jeps.modules.course.service.impl.CourseRegistrationServiceImpl;
import com.jeps.modules.course.service.impl.CourseServiceImpl;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.order.service.OrderService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet LearnerCourseService (CoursePriceCalculator, CourseRegistrationServiceImpl,
 *  CourseServiceImpl, CourseRecommendationServiceImpl). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LearnerCourseServiceTest {

    @Mock CourseRegistrationRepository registrations;
    @Mock CourseRepository courses;
    @Mock UserRepository users;
    @Mock OrderService orders;
    @Mock LessonRepository lessons;

    final CoursePriceCalculator calc = new CoursePriceCalculator();
    CourseRegistrationServiceImpl registrationService;
    CourseRecommendationServiceImpl recommendationService;
    CourseServiceImpl courseService;
    User user;
    Course course;

    @BeforeEach
    void setUp() {
        registrationService = new CourseRegistrationServiceImpl(registrations, courses, users, calc, orders);
        recommendationService = new CourseRecommendationServiceImpl(courses, registrations, users);
        courseService = new CourseServiceImpl(courses, lessons);
        user = Fx.user(10, "learner@jeps.edu.vn");
        course = Fx.course(100, "JLPT N4 Toàn diện", "N4", "PUBLISHED");
        course.setPrice(500000.0);
        course.setEnrollmentCount(5);
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(user));
        when(courses.findById(100L)).thenAnswer(i -> Optional.of(course));
        when(registrations.save(any(CourseRegistration.class))).thenAnswer(i -> {
            CourseRegistration r = i.getArgument(0);
            if (r.getId() == null) r.setId(900L);
            return r;
        });
    }

    private CourseRegistrationRequest request(Long courseId) {
        return CourseRegistrationRequest.builder().courseId(courseId).fullName("Learner A").email("learner@jeps.edu.vn").build();
    }

    private static ExamResultResponse result(int pct) {
        return ExamResultResponse.builder().percentage(BigDecimal.valueOf(pct)).jlptLevel("N5").build();
    }

    private static Course published(long id, String title, String level) {
        return Fx.course(id, title, level, "PUBLISHED");
    }

    // ---------- price ----------

    @Test
    @DisplayName("UTC_LCS_001 invalid prices")
    void UTC_LCS_001() {
        assertThatThrownBy(() -> calc.calculateFinalPrice(-1.0, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Course base price is invalid.");
        assertThatThrownBy(() -> calc.calculateFinalPrice(Double.NaN, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Course base price is invalid.");
        assertThatThrownBy(() -> calc.calculateFinalPrice(100000.0, 200000.0)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Course discount price is invalid.");
        assertThatThrownBy(() -> calc.calculateFinalPrice(0.0, 50000.0)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Course discount price is invalid.");
    }

    @Test
    @DisplayName("UTC_LCS_002 discount price")
    void UTC_LCS_002() {
        assertThat(calc.calculateFinalPrice(500000.0, 300000.0)).isEqualByComparingTo("300000");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"DRAFT,false", "ARCHIVED,false", "DRAFT,true", "ARCHIVED,true"})
    void unpublishedCourseBlocksPendingRegistration(String status, boolean existing) {
        course.setStatus(status);
        if (existing) {
            CourseRegistration pending = new CourseRegistration();
            pending.setStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
            when(registrations.findForUpdateByUserIdAndCourseId(10L, 100L)).thenReturn(Optional.of(pending));
        }
        assertThatThrownBy(() -> registrationService.createPendingRegistration(10L, request(100L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Khóa học này hiện chưa được xuất bản hoặc đã lưu trữ, không thể đăng ký.");
        verify(registrations, never()).save(any());
    }

    // ---------- pending / paid ----------

    @Test
    @DisplayName("UTC_LCS_003 pending registration for paid course")
    void UTC_LCS_003() {
        CourseRegistration r = registrationService.createPendingRegistration(10L, request(100L));
        assertThat(r.getStatus()).isEqualTo(CourseRegistration.STATUS_PENDING_PAYMENT);
        assertThat(course.getEnrollmentCount()).isEqualTo(5);
        verify(orders, never()).createForRegistration(any());
    }

    // ---------- free access ----------

    @Test
    @DisplayName("UTC_LCS_005 free published course")
    void UTC_LCS_005() {
        course.setPrice(0.0);
        Optional<CourseRegistration> r = registrationService.ensureFreeRegistrationForAccess(10L, 100L);
        assertThat(r).isPresent();
        assertThat(r.get().getStatus()).isEqualTo("ACTIVE");
        assertThat(r.get().getPaymentMethod()).isEqualTo("FREE");
        assertThat(course.getEnrollmentCount()).isEqualTo(6);
    }

    // ---------- course by id ----------

    @Test
    @DisplayName("UTC_LCS_007 course not found")
    void UTC_LCS_007() {
        when(courses.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> courseService.getCourseById(999L)).isInstanceOf(NoSuchElementException.class)
                .hasMessage("Không tìm thấy khóa học với mã ID: 999");
    }

    @Test
    @DisplayName("UTC_LCS_008 course found")
    void UTC_LCS_008() {
        Course c = published(2, "N5", "N5");
        when(courses.findById(2L)).thenReturn(Optional.of(c));
        assertThat(courseService.getCourseById(2L)).isSameAs(c);
    }

    // ---------- recommendations for learner ----------

    @Test
    @DisplayName("UTC_LCS_009 target N4 first, enrolled excluded")
    void UTC_LCS_009() {
        User learner = Fx.user(1, "l1@jeps.edu.vn");
        learner.setCurrentJlptLevel("N5");
        learner.setTargetJlptLevel("N4");
        when(users.findById(1L)).thenReturn(Optional.of(learner));
        Course n4 = published(40, "N4 Course", "N4");
        Course n5 = published(50, "N5 Course", "N5");
        when(courses.findByLevelAndStatus("N4", "PUBLISHED")).thenReturn(List.of(n4));
        when(courses.findByLevelAndStatus("N5", "PUBLISHED")).thenReturn(List.of(n5));
        when(registrations.findByUserIdWithCourse(1L)).thenReturn(List.of(Fx.registration(learner, n5, "ACTIVE")));
        List<RecommendedCourseItem> items = recommendationService.getRecommendationsForLearner(1L);
        assertThat(items.get(0).getCourse()).isSameAs(n4);
        assertThat(items).hasSizeLessThanOrEqualTo(3);
        assertThat(items.get(0).isEnrolled()).isFalse();
        assertThat(items).filteredOn(i -> i.getCourse() == n5).allSatisfy(i -> assertThat(i.isEnrolled()).isTrue());
    }

    // ---------- recommendations from exam ----------

    @Test
    @DisplayName("UTC_LCS_011 85% -> N4 primary")
    void UTC_LCS_011() {
        Course n4 = published(40, "N4 Course", "N4");
        Course n5 = published(50, "N5 Course", "N5");
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(n4, n5));
        when(registrations.existsEligibleByUserIdAndCourseId(anyLong(), anyLong())).thenReturn(false);
        ExamRecommendationDto dto = recommendationService.getRecommendationsFromExamResult(result(85), 10L, "N4", "NO", "N5");
        assertThat(dto.getPrimaryCourse().getCourse()).isSameAs(n4);
    }

    // ---------- registerCourse ----------

    @Test
    @DisplayName("UTC_LCS_012 duplicate registration")
    void UTC_LCS_012() {
        course.setPrice(0.0);
        when(registrations.existsByUserIdAndCourseId(10L, 100L)).thenReturn(true);
        assertThatThrownBy(() -> registrationService.registerCourse(10L, request(100L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Bạn đã đăng ký khóa học này trước đó. Vui lòng vào trang học tập để tiếp tục.");
    }

    @Test
    @DisplayName("UTC_LCS_013 paid course cannot be activated immediately")
    void UTC_LCS_013() {
        assertThatThrownBy(() -> registrationService.registerCourse(10L, request(100L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Khóa học có phí cần được thanh toán trước khi kích hoạt.");
        verify(registrations, never()).save(any());
    }

    @Test
    @DisplayName("UTC_LCS_014 missing course id")
    void UTC_LCS_014() {
        assertThatThrownBy(() -> registrationService.registerCourse(10L, request(null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Thiếu mã khóa học.");
    }

    // ---------- badges ----------

    @Test
    @DisplayName("UTC_LCS_017 85% badge")
    void UTC_LCS_017() {
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(published(40, "N4 Course", "N4")));
        ExamRecommendationDto dto = recommendationService.getRecommendationsFromExamResult(result(85), 10L, "N4", "NO", "N5");
        assertThat(dto.getAssessmentBadgeText()).isEqualTo("Nền tảng vững (85%)");
        assertThat(dto.getPrimaryCourse().getCourse().getLevel()).isEqualTo("N4");
    }
}
