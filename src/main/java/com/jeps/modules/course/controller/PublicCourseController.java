package com.jeps.modules.course.controller;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.aisupplementary.service.LearnerVisibleLessons;
import com.jeps.modules.course.service.CourseAccess;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseService;
import com.jeps.modules.course.service.PublicCatalogService;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Slf4j
@Controller
@RequiredArgsConstructor
public class PublicCourseController {

    private final PublicCatalogService catalogService;
    private final CourseService courseService;
    private final CourseRegistrationRepository courseRegistrationRepository;
    private final LessonRepository lessonRepository;
    private final UserRepository userRepository;
    private final CurrentUserSession currentUserSession;
    private final CoursePriceCalculator priceCalculator;
    private final com.jeps.modules.exam.service.ExamService examService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.manager.lessons.service.LessonService managerLessonService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.aisupplementary.service.LessonProgressService lessonProgressService;

    @ModelAttribute("currentRole")
    public String currentRole(HttpSession session) {
        Object role = session.getAttribute("role");
        return role instanceof String roleName ? roleName : "GUEST";
    }

    @ModelAttribute("isAuthenticated")
    public boolean isAuthenticated(HttpSession session) {
        return currentUserSession.isAuthenticated(session);
    }

    private User resolveCurrentUser(Principal principal, HttpSession session) {
        return CurrentUserSession.resolveSessionUser(principal, session, userRepository, false);
    }

    /**
     * Homepage: Serves both Guest and Authenticated Learner
     * If Learner is logged in, delivers quick-study hub & active learning progress
     * widget
     */
    @GetMapping("/")
    public String home(Principal principal, HttpSession session, Model model,
                       @RequestParam(name = "featuredLevel", required = false) String featuredLevel) {
        User currentUser = resolveCurrentUser(principal, session);
        String normalizedFeaturedLevel = normalizeFeaturedLevel(featuredLevel);
        List<Course> featuredCourses = "ALL".equals(normalizedFeaturedLevel)
                ? catalogService.getFeaturedCourses()
                : catalogService.getFeaturedCourses(normalizedFeaturedLevel);
        courseService.populateVisibleLessonCounts(featuredCourses);
        model.addAttribute("featuredCourses", featuredCourses);
        model.addAttribute("featuredLevel", normalizedFeaturedLevel);

        if (currentUser != null) {
            List<CourseRegistration> registrations = courseRegistrationRepository
                    .findByUserIdWithCourse(currentUser.getId());
            Set<Long> enrolledCourseIds = registrations.stream()
                    .filter(registration -> isAccessEligible(registration.getStatus()))
                    .map(r -> r.getCourse().getId())
                    .collect(Collectors.toSet());
            registrations = registrations.stream()
                    .filter(registration -> isAccessEligible(registration.getStatus()))
                    .toList();

            CourseRegistration activeReg = registrations.stream()
                    .filter(r -> "ACTIVE".equalsIgnoreCase(r.getStatus()))
                    .findFirst()
                    .orElse(registrations.isEmpty() ? null : registrations.get(0));

            Course activeCourse = null;
            Lesson nextLesson = null;
            int completedLessons = 0;
            int totalLessons = 0;

            if (activeReg != null) {
                activeCourse = activeReg.getCourse();
                List<Lesson> lessons = LearnerVisibleLessons.filter(courseService.getCourseLessons(activeCourse.getId()));
                totalLessons = lessons.size();
                if (!lessons.isEmpty() && lessonProgressService != null) {
                    Set<Long> completedIds = lessonProgressService.getCompletedLessonIds(currentUser.getId(), activeCourse.getId());
                    completedLessons = completedIds.size();
                    if (CourseAccess.isPublic(activeCourse) && "ACTIVE".equalsIgnoreCase(activeReg.getStatus())) {
                        nextLesson = lessons.stream().filter(l -> !completedIds.contains(l.getId())).findFirst().orElse(null);
                    }
                }
            }

            model.addAttribute("learner", currentUser);
            model.addAttribute("registrations", registrations);
            model.addAttribute("registeredCourseCount", registrations.size());
            model.addAttribute("activeRegistration", activeReg);
            model.addAttribute("activeCourse", activeCourse);
            model.addAttribute("nextLesson", nextLesson);
            model.addAttribute("completedLessons", completedLessons);
            model.addAttribute("totalLessons", totalLessons);
            model.addAttribute("enrolledCourseIds", enrolledCourseIds);
        }

        model.addAttribute("activeMenu", "home");
        return "pages/public/public-home";
    }

    private String normalizeFeaturedLevel(String featuredLevel) {
        if (featuredLevel == null || featuredLevel.isBlank()) {
            return "ALL";
        }
        String normalized = featuredLevel.trim().toUpperCase(Locale.ROOT);
        return Set.of("N5", "N4", "N3", "N2", "N1").contains(normalized)
                ? normalized
                : "ALL";
    }

    @GetMapping("/about")
    public String about(Model model) {
        List<Course> featuredCourses = catalogService.getFeaturedCourses();
        courseService.populateVisibleLessonCounts(featuredCourses);
        model.addAttribute("featuredCourses", featuredCourses);
        model.addAttribute("activeMenu", "about");
        return "pages/public/public-about";
    }

    /**
     * Unified Course Catalog: For both Guest and Logged-in Learner
     */
    @GetMapping("/courses")
    public String courseList(@RequestParam(required = false) String level,
            @RequestParam(required = false) String q,
            Principal principal,
            HttpSession session,
            Model model) {
        String selectedLevel = level == null ? "" : level.trim().toUpperCase(Locale.ROOT);
        String keyword = q == null ? "" : q.trim();
        List<Course> courses = catalogService.findCourses(selectedLevel, keyword);
        catalogService.populateRegisteredLearnerCounts(courses);
        courseService.populateVisibleLessonCounts(courses);

        User currentUser = resolveCurrentUser(principal, session);
        Set<Long> enrolledCourseIds = Set.of();
        if (currentUser != null) {
            List<CourseRegistration> registrations = courseRegistrationRepository
                    .findByUserIdWithCourse(currentUser.getId());
            enrolledCourseIds = registrations.stream()
                    .filter(registration -> isAccessEligible(registration.getStatus()))
                    .map(r -> r.getCourse().getId())
                    .collect(Collectors.toSet());
            registrations = registrations.stream()
                    .filter(registration -> isAccessEligible(registration.getStatus()))
                    .toList();
            model.addAttribute("learner", currentUser);
            model.addAttribute("registeredCourseCount", registrations.size());
        }

        model.addAttribute("courses", courses);
        model.addAttribute("selectedLevel", selectedLevel);
        model.addAttribute("searchQuery", keyword);
        model.addAttribute("courseCount", courses.size());
        model.addAttribute("enrolledCourseIds", enrolledCourseIds);
        model.addAttribute("activeMenu", "courses");
        return "pages/public/public-courses";
    }

    /**
     * Unified Course Detail Screen: Serves both Guest and Logged-in Learner
     */
    @GetMapping("/courses/{id}")
    public String courseDetail(@PathVariable Long id,
            Principal principal,
            HttpSession session,
            Model model) {
        User currentUser = resolveCurrentUser(principal, session);
        Course course = catalogService.findCourse(id).orElse(null);
        CourseRegistration registration = currentUser == null ? null
                : courseRegistrationRepository.findByUserIdAndCourseId(currentUser.getId(), id).orElse(null);
        if (course == null) {
            if (registration != null && isAccessEligible(registration.getStatus())) {
                course = registration.getCourse();
            }
            if (CourseAccess.isDraft(course)) {
                model.addAttribute("learner", currentUser);
                model.addAttribute("currentUser", currentUser);
                model.addAttribute("course", course);
                return "pages/learning/course-maintenance";
            }
            if (course == null || !"ARCHIVED".equalsIgnoreCase(course.getStatus())) {
                throw new ResponseStatusException(NOT_FOUND, "Không tìm thấy khóa học");
            }
        }
        java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
        List<Lesson> lessons = courseService.getCourseLessons(id);
        course.setVisibleLessonCount(lessons.size());
        List<Course> relatedCourses = courseService.getOtherCourses(id, course.getLevel(), 3);
        courseService.populateVisibleLessonCounts(relatedCourses);

        Map<String, List<Lesson>> groupedLessons = courseService.groupLessonsBySection(lessons);

        boolean isEnrolled = false;

        if (currentUser != null) {
            isEnrolled = courseRegistrationRepository.existsEligibleByUserIdAndCourseId(currentUser.getId(), id);
            model.addAttribute("learner", currentUser);
            model.addAttribute("currentUser", currentUser);
        }

        com.jeps.modules.exam.entity.Exam midtermExam = examService
                .getCourseExamsByType(id, "MIDTERM").stream().findFirst().orElse(null);
        com.jeps.modules.exam.entity.Exam finalExam = examService
                .getCourseExamsByType(id, "FINAL").stream().findFirst().orElse(null);

        Set<Long> unlockedExamIds = new HashSet<>();
        Map<Long, com.jeps.modules.exam.dto.ExamPrerequisiteResult> examPrereqMap = new HashMap<>();
        CourseViewHelper.populateExamPrerequisites(
                examService,
                currentUser != null ? currentUser.getId() : null,
                lessons,
                midtermExam,
                finalExam,
                unlockedExamIds,
                examPrereqMap);

        Set<Long> completedLessonIds = Set.of();
        int completedCount = 0;
        int progressPercent = 0;
        Set<Long> midtermLockedLessonIds = new HashSet<>();
        Map<Long, String> midtermLockMessages = new HashMap<>();
        if (isEnrolled && currentUser != null) {
            if (lessonProgressService != null) {
                completedLessonIds = lessonProgressService.getCompletedLessonIds(currentUser.getId(), id);
            }
            completedCount = Math.min(completedLessonIds.size(), lessons.size());
            int regProgress = registration != null && registration.getProgressPercent() != null
                    ? registration.getProgressPercent()
                    : 0;
            boolean alreadyCompleted = regProgress >= 100
                    || (registration != null && "COMPLETED".equalsIgnoreCase(registration.getStatus()));
            progressPercent = alreadyCompleted
                    ? 100
                    : (lessons.isEmpty() ? 0
                            : (completedCount >= lessons.size()
                                    ? 100
                                    : Math.min(99, (int) Math.round((completedCount * 100.0) / lessons.size()))));
            CourseViewHelper.populateMidtermLockedLessons(
                    lessons, completedLessonIds, midtermLockedLessonIds, midtermLockMessages);
        }

        model.addAttribute("course", course);
        model.addAttribute("finalCoursePrice", finalPrice);
        model.addAttribute("isFreeCourse", finalPrice.signum() == 0);
        model.addAttribute("lessons", lessons);
        model.addAttribute("groupedLessons", groupedLessons);
        model.addAttribute("sectionSkillGroups", CourseViewHelper.buildSectionSkillGroups(
                managerLessonService, groupedLessons, completedLessonIds, completedCount, null, id));
        model.addAttribute("lessonCount", lessons.size());
        model.addAttribute("totalCount", lessons.size());
        model.addAttribute("completedLessonIds", completedLessonIds);
        model.addAttribute("completedCount", completedCount);
        model.addAttribute("progressPercent", progressPercent);
        model.addAttribute("midtermLockedLessonIds", midtermLockedLessonIds);
        model.addAttribute("midtermLockMessages", midtermLockMessages);
        model.addAttribute("midtermExam", midtermExam);
        model.addAttribute("finalExam", finalExam);
        model.addAttribute("unlockedExamIds", unlockedExamIds);
        model.addAttribute("examPrereqMap", examPrereqMap);
        model.addAttribute("isEnrolled", isEnrolled);
        model.addAttribute("registration", registration);
        model.addAttribute("relatedCourses", relatedCourses);
        model.addAttribute("activeMenu", "courses");
        return "pages/learning/course-detail";
    }

    private boolean isAccessEligible(String status) {
        return com.jeps.modules.course.entity.CourseRegistration.STATUS_ACTIVE.equalsIgnoreCase(status)
                || com.jeps.modules.course.entity.CourseRegistration.STATUS_COMPLETED.equalsIgnoreCase(status);
    }

    @GetMapping("/mock-exam")
    public String mockExamIntro(@RequestParam(value = "level", required = false) String level,
                                @RequestParam(value = "page", defaultValue = "1") int page,
                                Model model) {
        String activeLevel = (level != null && !level.trim().isEmpty()) ? level.trim().toUpperCase() : "ALL";
        List<Exam> allFiltered = catalogService.getJlptMockExams(activeLevel);

        int pageSize = 6; // 3 bài / 1 hàng (2 hàng / trang)
        int totalExams = allFiltered.size();
        int totalPages = Math.max(1, (int) Math.ceil(totalExams / (double) pageSize));
        int currentPage = Math.max(1, Math.min(page, totalPages));
        int fromIndex = (currentPage - 1) * pageSize;
        int toIndex = Math.min(fromIndex + pageSize, totalExams);
        List<Exam> pagedExams = totalExams > 0 ? allFiltered.subList(fromIndex, toIndex) : List.of();

        model.addAttribute("mockExams", pagedExams);
        model.addAttribute("totalMockExams", totalExams);
        model.addAttribute("fromExamIndex", totalExams > 0 ? fromIndex + 1 : 0);
        model.addAttribute("toExamIndex", toIndex);
        model.addAttribute("currentPage", currentPage);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("activeLevel", activeLevel);
        model.addAttribute("levels", List.of("ALL", "N5", "N4", "N3", "N2", "N1"));
        model.addAttribute("activeMenu", "mock-exam");
        return "pages/public/public-JLPT-mock-exam";
    }

    @GetMapping("/mock-exam/{id}")
    public String mockExamDetails(@PathVariable Long id, Model model) {
        Exam exam = catalogService.findJlptMockExam(id)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Không tìm thấy đề thi thử JLPT"));
        model.addAttribute("exam", exam);
        model.addAttribute("activeMenu", "mock-exam");
        return "pages/public/public-JLPT-mock-exam";
    }
}
