package com.jeps.modules.course.controller;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.dto.RecommendedCourseItem;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonStudyView;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.course.service.CourseService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.*;

@Slf4j
@Controller
@RequestMapping("/learning")
@RequiredArgsConstructor
public class LearnerCourseController {

    private final CourseService courseService;
    private final CoursePriceCalculator priceCalculator;
    private final CourseRegistrationService registrationService;
    private final CourseRecommendationService recommendationService;
    private final UserRepository userRepository;
    private final LessonRepository lessonRepository;
    private final CourseRegistrationRepository courseRegistrationRepository;
    private final FlashcardRepository flashcardRepository;
    private final com.jeps.modules.aisupplementary.service.LessonProgressService lessonProgressService;
    private final com.jeps.modules.exam.service.ExamService examService;
    private final LessonDetailService lessonDetailService;
    private final com.jeps.modules.quiz.service.QuizService quizService;
    private final com.jeps.modules.manager.lessons.service.LessonService managerLessonService;
    private final com.jeps.modules.flashcard.service.FlashcardService flashcardService;

    /**
     * Helper to get active learner from Security Principal or Session.
     */
    private User getCurrentLearner(Principal principal, HttpSession session) {
        User user = CurrentUserSession.resolveSessionUser(principal, session, userRepository, true);
        if (user != null) {
            return user;
        }
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để tiếp tục");
    }

    /**
     * Thứ tự các nhóm hiển thị trong mỗi chương (trang giáo trình và panel "Nội dung khóa học" của learner).
     * Nhóm READING gom chung cả bài Đọc hiểu và Nghe hiểu; bài không xác định được kỹ năng vào nhóm "Khác".
     */
    private static final List<com.jeps.common.constants.SkillTypeEnum> LESSON_LIST_SKILL_ORDER = List.of(
            com.jeps.common.constants.SkillTypeEnum.VOCABULARY,
            com.jeps.common.constants.SkillTypeEnum.KANJI,
            com.jeps.common.constants.SkillTypeEnum.GRAMMAR,
            com.jeps.common.constants.SkillTypeEnum.READING);

    private static final String LESSON_LIST_OTHER_KEY = "OTHER";

    private static String lessonListSkillLabel(com.jeps.common.constants.SkillTypeEnum skill) {
        return switch (skill) {
            case VOCABULARY -> "Từ vựng";
            case KANJI -> "Chữ Hán";
            case GRAMMAR -> "Ngữ pháp";
            case READING, LISTENING -> "Đọc hiểu - Nghe hiểu";
        };
    }

    /**
     * Nhóm hiển thị của bài học (ưu tiên skill_type, sau đó lesson_type); Nghe hiểu gộp vào nhóm Đọc hiểu.
     * Bài thi hoặc không rõ kỹ năng trả về null.
     */
    private static com.jeps.common.constants.SkillTypeEnum resolveLessonSkill(Lesson lesson) {
        if (lesson == null || lesson.isExam()) {
            return null;
        }
        com.jeps.common.constants.SkillTypeEnum skill =
                com.jeps.common.constants.SkillTypeEnum.fromParam(lesson.getSkillType());
        if (skill == null) {
            skill = com.jeps.common.constants.SkillTypeEnum.fromParam(lesson.getLessonType());
        }
        return skill == com.jeps.common.constants.SkillTypeEnum.LISTENING
                ? com.jeps.common.constants.SkillTypeEnum.READING
                : skill;
    }

    /** Nhóm có thêm 2 dropdown con "Flashcard" và "Luyện tập". */
    private static final Set<String> LESSON_LIST_GROUPS_WITH_SUBGROUPS = Set.of(
            com.jeps.common.constants.SkillTypeEnum.VOCABULARY.name(),
            com.jeps.common.constants.SkillTypeEnum.KANJI.name(),
            com.jeps.common.constants.SkillTypeEnum.GRAMMAR.name());

    private static final String LESSON_KIND_LESSON = "LESSON";
    private static final String LESSON_KIND_FLASHCARD = "FLASHCARD";
    private static final String LESSON_KIND_PRACTICE = "PRACTICE";

    /**
     * Loại bài trong nhóm kỹ năng, cùng quy tắc với trang quản lý bài học: bài Flashcard (có flashcard gắn với bài
     * hoặc tên bắt đầu bằng "Flashcard"), bài Luyện tập (có bài luyện tập do manager tạo hoặc tên bắt đầu bằng
     * "Luyện tập" / "Quiz"), còn lại là bài học chính.
     */
    private static String resolveLessonKind(Lesson lesson, Set<Long> flashcardLessonIds, Set<Long> practiceLessonIds) {
        String title = lesson.getTitle() == null ? "" : lesson.getTitle().trim().toLowerCase(java.util.Locale.ROOT);
        if (title.startsWith("flashcard") || flashcardLessonIds.contains(lesson.getId())) {
            return LESSON_KIND_FLASHCARD;
        }
        if (title.startsWith("luyện tập") || title.startsWith("quiz") || practiceLessonIds.contains(lesson.getId())) {
            return LESSON_KIND_PRACTICE;
        }
        return LESSON_KIND_LESSON;
    }

    /**
     * Chia bài học của từng chương vào tối đa 5 nhóm: Từ vựng, Chữ Hán, Ngữ pháp, Đọc hiểu - Nghe hiểu và Khác.
     * Nhóm Từ vựng, Chữ Hán, Ngữ pháp: bài học chính hiển thị thẳng trong nhóm, bài Flashcard và bài Luyện tập
     * nằm trong 2 dropdown con "Flashcard" và "Luyện tập".
     * Chỉ trả về nhóm / dropdown con có ít nhất 1 bài (trống thì bỏ để giao diện ẩn dropdown đó).
     * Bài thi giữa kỳ / cuối kỳ không vào nhóm nào mà nằm trong "exams" để hiển thị thẳng dưới chương.
     *
     * @param currentLessonId bài đang học (trang học bài) để mở sẵn nhóm chứa nó; null ở trang giáo trình
     *                        thì mở sẵn nhóm chứa bài tiếp theo cần học.
     */
    private Map<String, Map<String, Object>> buildSectionSkillGroups(Map<String, List<Lesson>> groupedLessons,
            Set<Long> completedLessonIds, int completedCount, Long currentLessonId, Long courseId) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        if (groupedLessons == null) {
            return result;
        }
        List<String> groupOrder = new ArrayList<>();
        LESSON_LIST_SKILL_ORDER.forEach(skill -> groupOrder.add(skill.name()));
        groupOrder.add(LESSON_LIST_OTHER_KEY);

        // 1 truy vấn theo khóa học thay cho 2 truy vấn IN (...) với hàng trăm ID bài học.
        com.jeps.modules.manager.lessons.repository.LessonRepository.LessonKindIds lessonKinds =
                managerLessonService.findLessonKindIds(courseId);
        Set<Long> flashcardLessonIds = lessonKinds.flashcardLessonIds();
        Set<Long> practiceLessonIds = lessonKinds.practiceLessonIds();

        for (Map.Entry<String, List<Lesson>> section : groupedLessons.entrySet()) {
            // Khóa "nhóm|loại bài" → các dòng; thống kê [đã học, có bài cần mở sẵn].
            Map<String, List<Map<String, Object>>> rowsByBucket = new LinkedHashMap<>();
            Map<String, int[]> statsByBucket = new LinkedHashMap<>();
            List<Map<String, Object>> exams = new ArrayList<>();
            List<Lesson> sectionLessons = section.getValue() == null ? List.of() : section.getValue();
            for (int i = 0; i < sectionLessons.size(); i++) {
                Lesson lesson = sectionLessons.get(i);
                if (lesson == null) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("lesson", lesson);
                row.put("rowIndex", i);
                if (lesson.isExam()) {
                    exams.add(row);
                    continue;
                }
                com.jeps.common.constants.SkillTypeEnum skill = resolveLessonSkill(lesson);
                String groupKey = skill == null ? LESSON_LIST_OTHER_KEY : skill.name();
                String kind = LESSON_LIST_GROUPS_WITH_SUBGROUPS.contains(groupKey)
                        ? resolveLessonKind(lesson, flashcardLessonIds, practiceLessonIds)
                        : LESSON_KIND_LESSON;
                String bucket = groupKey + "|" + kind;
                rowsByBucket.computeIfAbsent(bucket, key -> new ArrayList<>()).add(row);

                int position = lesson.getOrderIndex() != null ? lesson.getOrderIndex() : i + 1;
                // Giống lesson-row.html: dùng danh sách bài đã hoàn thành thật; chỉ dùng vị trí khi chưa có dữ liệu chi tiết.
                boolean done = completedLessonIds != null && !completedLessonIds.isEmpty()
                        ? completedLessonIds.contains(lesson.getId())
                        : position <= completedCount;
                int[] stats = statsByBucket.computeIfAbsent(bucket, key -> new int[2]);
                if (done) {
                    stats[0]++;
                }
                boolean openHere = currentLessonId != null
                        ? currentLessonId.equals(lesson.getId())
                        : !done && position == completedCount + 1;
                if (openHere) {
                    stats[1] = 1;
                }
            }

            List<Map<String, Object>> skills = new ArrayList<>();
            for (String groupKey : groupOrder) {
                List<Map<String, Object>> rows = rowsByBucket.getOrDefault(groupKey + "|" + LESSON_KIND_LESSON, List.of());
                int[] lessonStats = statsByBucket.getOrDefault(groupKey + "|" + LESSON_KIND_LESSON, new int[2]);
                int count = rows.size();
                int completed = lessonStats[0];
                boolean open = lessonStats[1] == 1;

                List<Map<String, Object>> subgroups = new ArrayList<>();
                for (String kind : List.of(LESSON_KIND_FLASHCARD, LESSON_KIND_PRACTICE)) {
                    List<Map<String, Object>> subRows = rowsByBucket.get(groupKey + "|" + kind);
                    if (subRows == null || subRows.isEmpty()) {
                        continue; // chương không có bài Flashcard / Luyện tập của nhóm này: ẩn dropdown con
                    }
                    int[] subStats = statsByBucket.getOrDefault(groupKey + "|" + kind, new int[2]);
                    Map<String, Object> subgroup = new LinkedHashMap<>();
                    subgroup.put("key", kind);
                    subgroup.put("label", LESSON_KIND_FLASHCARD.equals(kind) ? "Flashcard" : "Luyện tập");
                    subgroup.put("icon", LESSON_KIND_FLASHCARD.equals(kind) ? "bi-card-text" : "bi-pencil-square");
                    subgroup.put("rows", subRows);
                    subgroup.put("count", subRows.size());
                    subgroup.put("completed", subStats[0]);
                    subgroup.put("open", subStats[1] == 1);
                    subgroups.add(subgroup);
                    count += subRows.size();
                    completed += subStats[0];
                    open = open || subStats[1] == 1;
                }
                if (count == 0) {
                    continue; // chương không có bài thuộc nhóm này: không hiển thị dropdown
                }

                com.jeps.common.constants.SkillTypeEnum skill = LESSON_LIST_OTHER_KEY.equals(groupKey)
                        ? null
                        : com.jeps.common.constants.SkillTypeEnum.valueOf(groupKey);
                Map<String, Object> group = new LinkedHashMap<>();
                group.put("key", groupKey);
                group.put("label", skill == null ? "Khác" : lessonListSkillLabel(skill));
                group.put("glyph", skill == null ? "他" : skill.getGlyph());
                group.put("icon", skill == null ? "bi-three-dots" : skill.getIcon());
                group.put("rows", rows);
                group.put("subgroups", subgroups);
                group.put("count", count);
                group.put("completed", completed);
                // Mở sẵn nhóm chứa bài đang học / bài tiếp theo để learner không phải tìm.
                group.put("open", open);
                skills.add(group);
            }
            Map<String, Object> sectionView = new LinkedHashMap<>();
            sectionView.put("skills", skills);
            sectionView.put("exams", exams);
            result.put(section.getKey(), sectionView);
        }
        return result;
    }

    /**
     * Kết quả nộp gần nhất của learner cho từng bài luyện tập trong bài học (key = exerciseId),
     * để trang học bài biết learner đã làm bài hay chưa và hiển thị lại kết quả, chi tiết bài làm.
     */
    private Map<Long, Map<String, Object>> buildPracticeLastResults(LessonStudyView studyView, Long learnerId) {
        Map<Long, Map<String, Object>> results = new LinkedHashMap<>();
        if (studyView == null || studyView.practiceQuizzes() == null || learnerId == null) {
            return results;
        }
        for (var practiceQuiz : studyView.practiceQuizzes()) {
            if (practiceQuiz == null || practiceQuiz.exercise() == null || practiceQuiz.exercise().getQuizId() == null) {
                continue;
            }
            Long exerciseId = practiceQuiz.exercise().getQuizId();
            try {
                com.jeps.modules.quiz.dto.QuizResultDto latest = quizService.getLatestResultSummary(exerciseId, learnerId);
                if (latest == null) {
                    continue;
                }
                Map<String, String> answers = new LinkedHashMap<>();
                for (var question : latest.getQuestions()) {
                    String selected = question.getUserSelectedLabel();
                    if (question.getQuestionId() != null && selected != null && !selected.isBlank()
                            && !"NONE".equalsIgnoreCase(selected)) {
                        answers.put(String.valueOf(question.getQuestionId()), selected);
                    }
                }
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("correctCount", latest.getCorrectCount());
                summary.put("totalQuestions", latest.getTotalQuestions());
                summary.put("percentage", latest.getPercentage());
                summary.put("passed", latest.isPassed());
                summary.put("answers", answers);
                results.put(exerciseId, summary);
            } catch (Exception exception) {
                log.warn("Could not load latest practice result for exercise {}", exerciseId, exception);
            }
        }
        return results;
    }

    private int computeCompletedCount(int recordedCompleted, CourseRegistration registration, int totalLessons) {
        int progress = (registration != null && registration.getProgressPercent() != null)
                ? registration.getProgressPercent()
                : 0;
        return Math.max(recordedCompleted, (int) Math.round((totalLessons * progress) / 100.0));
    }

    /**
     * Đăng ký được phép học (cùng điều kiện với CourseRegistrationRepository.existsEligibleByUserIdAndCourseId:
     * trạng thái ACTIVE hoặc COMPLETED), kiểm tra trên bản ghi đã tải để khỏi truy vấn thêm.
     */
    private static boolean isEligibleRegistration(CourseRegistration registration) {
        if (registration == null || registration.getStatus() == null) {
            return false;
        }
        String status = registration.getStatus().trim();
        return "ACTIVE".equalsIgnoreCase(status) || "COMPLETED".equalsIgnoreCase(status);
    }

    private int syncRegistrationProgress(CourseRegistration registration, int completedCount, int totalLessons) {
        int progress = (registration != null && registration.getProgressPercent() != null)
                ? registration.getProgressPercent()
                : 0;
        int calculatedPercent = totalLessons > 0
                ? Math.min(100, (int) Math.round((completedCount * 100.0) / totalLessons))
                : 0;
        int effectiveProgress = Math.max(progress, calculatedPercent);
        if (registration != null && (registration.getProgressPercent() == null
                || registration.getProgressPercent() < effectiveProgress)) {
            registration.setProgressPercent(effectiveProgress);
            if (effectiveProgress >= 100) {
                registration.setStatus("COMPLETED");
            }
            courseRegistrationRepository.saveAndFlush(registration);
        }
        return effectiveProgress;
    }

    /**
     * UC: View Lesson List
     */
    @GetMapping({ "/lessons", "/courses/{courseId}/lessons" })
    public String viewLessonList(
            @PathVariable(required = false) Long courseId,
            Principal principal,
            HttpSession session,
            Model model,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        List<CourseRegistration> registrations = registrationService.getUserRegistrations(learner.getId());
        courseService.populateVisibleLessonCounts(
                registrations.stream().map(CourseRegistration::getCourse).toList());

        Long targetCourseId = courseId;
        if (targetCourseId == null) {
            if (!registrations.isEmpty()) {
                targetCourseId = registrations.get(0).getCourse().getId();
            } else {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Bạn chưa đăng ký khóa học nào. Vui lòng chọn và đăng ký một khóa học để bắt đầu học tập!");
                return "redirect:/learning/courses";
            }
        }

        Course course = courseService.getCourseById(targetCourseId);
        if (!ensureCourseAccess(learner.getId(), course)) {
            CourseRegistration registration = registrationService.getRegistration(learner.getId(), targetCourseId);
            if (registration != null
                    && CourseRegistration.STATUS_PENDING_PAYMENT.equalsIgnoreCase(registration.getStatus())) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Khóa học này đang chờ thanh toán. Vui lòng hoàn tất thanh toán để tiếp tục!");
                return "redirect:/learning/courses/" + targetCourseId + "/register";
            }
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Bạn chưa đăng ký khóa học này. Vui lòng đăng ký để truy cập lộ trình bài học!");
            return "redirect:/courses/" + targetCourseId;
        }
        List<Lesson> allCourseLessons = courseService.getCourseLessons(targetCourseId);
        List<Lesson> lessons = allCourseLessons.stream()
                .filter(l -> !"INACTIVE".equalsIgnoreCase(l.getStatus()))
                .toList();

        // Group lessons by Chapter / Section
        Map<String, List<Lesson>> groupedLessons = courseService.groupLessonsBySection(lessons);

        final Long finalCourseId = targetCourseId;
        CourseRegistration registration = registrations.stream()
                .filter(r -> r.getCourse() != null && r.getCourse().getId().equals(finalCourseId))
                .findFirst()
                .orElseGet(() -> registrationService.getRegistration(learner.getId(), finalCourseId));
        Set<Long> completedLessonIds = lessonProgressService.getCompletedLessonIds(
                learner.getId(), targetCourseId, allCourseLessons, registration);
        int completedCount = computeCompletedCount(completedLessonIds.size(), registration, lessons.size());
        int effectiveProgress = syncRegistrationProgress(registration, completedCount, lessons.size());

        com.jeps.modules.exam.entity.Exam midtermExam = examService.getCourseExamsByType(targetCourseId, "MIDTERM")
                .stream().findFirst().orElse(null);
        com.jeps.modules.exam.entity.Exam finalExam = examService.getCourseExamsByType(targetCourseId, "FINAL").stream()
                .findFirst().orElse(null);

        Set<Long> unlockedExamIds = new HashSet<>();
        Map<Long, com.jeps.modules.exam.dto.ExamPrerequisiteResult> examPrereqMap = new HashMap<>();
        CourseViewHelper.populateExamPrerequisites(
                examService,
                learner.getId(),
                lessons,
                midtermExam,
                finalExam,
                unlockedExamIds,
                examPrereqMap);

        Set<Long> milestoneLockedLessonIds = new HashSet<>();
        Map<Long, String> milestoneLockMessages = new HashMap<>();
        populateMilestoneLockedLessons(lessons, completedLessonIds, milestoneLockedLessonIds, milestoneLockMessages);

        model.addAttribute("learner", learner);
        model.addAttribute("course", course);
        model.addAttribute("lessons", lessons);
        model.addAttribute("groupedLessons", groupedLessons);
        model.addAttribute("sectionSkillGroups", buildSectionSkillGroups(groupedLessons, completedLessonIds, completedCount, null, targetCourseId));
        model.addAttribute("registration", registration);
        model.addAttribute("progressPercent", effectiveProgress);
        model.addAttribute("completedCount", completedCount);
        model.addAttribute("totalCount", lessons.size());
        model.addAttribute("completedLessonIds", completedLessonIds);
        model.addAttribute("midtermExam", midtermExam);
        model.addAttribute("finalExam", finalExam);
        model.addAttribute("unlockedExamIds", unlockedExamIds);
        model.addAttribute("examPrereqMap", examPrereqMap);
        model.addAttribute("milestoneLockedLessonIds", milestoneLockedLessonIds);
        model.addAttribute("milestoneLockMessages", milestoneLockMessages);
        model.addAttribute("activeMenu", "my-courses");
        return "pages/learning/lesson-list";
    }

    private void populateMilestoneLockedLessons(
            List<Lesson> orderedLessons,
            Set<Long> completedLessonIds,
            Set<Long> lockedIds,
            Map<Long, String> lockMessages) {
        if (orderedLessons == null || orderedLessons.isEmpty()) {
            return;
        }
        String blockingTitle = null;
        for (Lesson item : orderedLessons) {
            if (item == null || item.getId() == null) {
                continue;
            }
            if (blockingTitle != null && !item.isExam()) {
                lockedIds.add(item.getId());
                lockMessages.put(item.getId(),
                        "Cần hoàn thành \"" + blockingTitle + "\" để mở khóa bài học này.");
            }
            if (item.isMilestoneExam()
                    && (completedLessonIds == null || !completedLessonIds.contains(item.getId()))) {
                if (blockingTitle == null) {
                    blockingTitle = (item.getTitle() != null && !item.getTitle().isBlank())
                            ? item.getTitle()
                            : "Bài thi giữa kì";
                }
            }
        }
    }

    /**
     * UC: Study Lesson
     */
    @GetMapping({ "/lessons/{lessonId}", "/courses/{courseId}/lessons/{lessonId}" })
    public String studyLesson(
            @PathVariable Long lessonId,
            @PathVariable(required = false) Long courseId,
            Principal principal,
            HttpServletRequest request,
            HttpSession session,
            Model model,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        Lesson lesson = lessonRepository.findById(lessonId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy bài học có ID: " + lessonId));
        Course course = (lesson.getCourse() != null)
                ? courseService.getCourseById(lesson.getCourse().getId())
                : null;
        if (course == null && lesson.getCourse() != null) {
            course = lesson.getCourse();
        }
        if (course == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND);
        }
        if (courseId != null && !courseId.equals(course.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND);
        }
        if ("INACTIVE".equalsIgnoreCase(lesson.getStatus())) {
            redirectAttributes.addFlashAttribute("errorMessage", "Bài học này hiện đang tạm ẩn.");
            return "redirect:/learning/courses/" + course.getId() + "/lessons";
        }

        // Chặn quyền truy cập bài học nếu học viên chưa đăng ký khóa học (ngoại trừ bài học cho phép học thử).
        // Tải bản ghi đăng ký 1 lần và dùng lại cho kiểm tra quyền + tiến độ (trước đây truy vấn lại nhiều lần).
        CourseRegistration registration = registrationService.getRegistration(learner.getId(), course.getId());
        boolean isEnrolled = isEligibleRegistration(registration);
        if (!isEnrolled) {
            if (registration != null
                    && CourseRegistration.STATUS_PENDING_PAYMENT.equalsIgnoreCase(registration.getStatus())) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Khóa học này đang chờ thanh toán. Vui lòng hoàn tất thanh toán để tiếp tục!");
                return "redirect:/learning/courses/" + course.getId() + "/register";
            }
            boolean isFree = lesson.isFreePreview();
            if (!isFree) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Bạn chưa đăng ký khóa học này. Vui lòng đăng ký khóa học để truy cập bài học!");
                return "redirect:/courses/" + course.getId();
            }
        }

        List<Lesson> allCourseLessons = courseService.getCourseLessons(course.getId());
        List<Lesson> courseLessons = allCourseLessons.stream()
                .filter(l -> !"INACTIVE".equalsIgnoreCase(l.getStatus()))
                .toList();
        Map<String, List<Lesson>> groupedLessons = courseService.groupLessonsBySection(courseLessons);

        // Find prev and next lesson
        int currentIdx = -1;
        for (int i = 0; i < courseLessons.size(); i++) {
            if (courseLessons.get(i).getId().equals(lesson.getId())) {
                currentIdx = i;
                break;
            }
        }
        Lesson prevLesson = (currentIdx > 0) ? courseLessons.get(currentIdx - 1) : null;
        Lesson nextLesson = (currentIdx >= 0 && currentIdx < courseLessons.size() - 1)
                ? courseLessons.get(currentIdx + 1)
                : null;

        // Progress: dùng danh sách bài + đăng ký đã tải ở trên, không tải lại từ database
        Set<Long> completedLessonIds = isEnrolled
                ? lessonProgressService.getCompletedLessonIds(learner.getId(), course.getId(), allCourseLessons, registration)
                : new HashSet<>();
        int completedLessonsCount = computeCompletedCount(completedLessonIds.size(), registration, courseLessons.size());
        int effectiveProgress = syncRegistrationProgress(registration, completedLessonsCount, courseLessons.size());

        String learningRoomReferer = resolveLearningRoomRefererPath(request, lesson.getId());

        // Enforce Milestone exam gate: if there is an uncompleted Milestone lesson
        // before this lesson, require taking it first
        for (int i = 0; i < currentIdx; i++) {
            Lesson prev = courseLessons.get(i);
            if (prev.isMilestoneExam()) {
                boolean prevDone = completedLessonIds.contains(prev.getId());
                if (!prevDone) {
                    if (prev.getExamId() != null) {
                        var prereq = examService.checkExamPrerequisites(prev.getExamId(), learner.getId());
                        if (prereq != null && !prereq.isUnlocked()) {
                            redirectAttributes.addFlashAttribute("errorMessage", prereq.getMessage());
                            return "redirect:" + (learningRoomReferer != null
                                    ? learningRoomReferer
                                    : "/learning/courses/" + course.getId() + "/lessons");
                        }
                    }
                    session.setAttribute("ACTIVE_MILESTONE_COURSE_ID", course.getId());
                    session.setAttribute("ACTIVE_MILESTONE_LESSON_ID", prev.getId());
                    return "redirect:"
                            + examService.resolveMilestoneExamUrl(course.getId(), course.getLevel(), prev.getId());
                }
            }
        }

        // If the requested lesson itself is an Exam or Milestone exam, check
        // prerequisites before allowing entry
        if (lesson.isExam() || lesson.isMilestoneExam()) {
            Long targetExamId = lesson.getExamId();
            if (targetExamId != null) {
                var prereq = examService.checkExamPrerequisites(targetExamId, learner.getId());
                if (prereq != null && !prereq.isUnlocked()) {
                    redirectAttributes.addFlashAttribute("errorMessage", prereq.getMessage());
                    return "redirect:" + (learningRoomReferer != null
                            ? learningRoomReferer
                            : "/learning/courses/" + course.getId() + "/lessons");
                }
                session.setAttribute("ACTIVE_MILESTONE_COURSE_ID", course.getId());
                session.setAttribute("ACTIVE_MILESTONE_LESSON_ID", lesson.getId());
                return "redirect:/exams/" + targetExamId + "/start";
            }
            session.setAttribute("ACTIVE_MILESTONE_COURSE_ID", course.getId());
            session.setAttribute("ACTIVE_MILESTONE_LESSON_ID", lesson.getId());
            return "redirect:" + examService.resolveMilestoneExamUrl(course.getId(), course.getLevel(), lesson.getId());
        }

        // Skill study view from LessonDetailService (Kanji, Grammar, Vocab, Reading,
        // Listening details). Đã gồm flashcard của bài nên dùng lại, không truy vấn lần nữa.
        LessonStudyView studyView = null;
        try {
            studyView = lessonDetailService.buildLessonStudyView(lesson.getId());
        } catch (Exception exception) {
            log.warn("Could not build lesson study view for lesson {}", lessonId, exception);
        }
        List<Flashcard> lessonFlashcards = studyView != null && studyView.flashcards() != null
                ? studyView.flashcards()
                : flashcardRepository.findByLessonId(lesson.getId());
        // Chỉ lấy thẻ chính thức của bài (thẻ không người tạo hoặc do Manager/Admin tạo), bỏ thẻ cá nhân học viên tự
        // gắn vào bài; rồi gán trạng thái ghi nhớ của chính học viên này (1 truy vấn).
        Long learnerId = learner.getId();
        lessonFlashcards = lessonFlashcards.stream()
                .filter(card -> !card.isPersonalCard())
                .collect(java.util.stream.Collectors.toList());
        flashcardService.applyUserReviewStatuses(lessonFlashcards, learnerId);

        Set<Long> unlockedExamIds = new HashSet<>();
        Map<Long, com.jeps.modules.exam.dto.ExamPrerequisiteResult> examPrereqMap = new HashMap<>();
        CourseViewHelper.populateExamPrerequisites(
                examService,
                learner.getId(),
                courseLessons,
                null,
                null,
                unlockedExamIds,
                examPrereqMap);

        model.addAttribute("learner", learner);
        model.addAttribute("lesson", lesson);
        model.addAttribute("studyView", studyView);
        model.addAttribute("practiceLastResults", buildPracticeLastResults(studyView, learner.getId()));
        model.addAttribute("course", course);
        model.addAttribute("courseLessons", courseLessons);
        model.addAttribute("groupedLessons", groupedLessons);
        model.addAttribute("sectionSkillGroups",
                buildSectionSkillGroups(groupedLessons, completedLessonIds, completedLessonsCount, lesson.getId(), course.getId()));
        model.addAttribute("currentLessonIndex", currentIdx + 1);
        model.addAttribute("totalLessonsCount", courseLessons.size());
        model.addAttribute("completedLessonsCount", completedLessonsCount);
        model.addAttribute("completedLessonIds", completedLessonIds);
        Set<Long> milestoneLockedLessonIds = new HashSet<>();
        Map<Long, String> milestoneLockMessages = new HashMap<>();
        populateMilestoneLockedLessons(courseLessons, completedLessonIds, milestoneLockedLessonIds, milestoneLockMessages);

        model.addAttribute("unlockedExamIds", unlockedExamIds);
        model.addAttribute("examPrereqMap", examPrereqMap);
        model.addAttribute("milestoneLockedLessonIds", milestoneLockedLessonIds);
        model.addAttribute("milestoneLockMessages", milestoneLockMessages);
        model.addAttribute("progressPercent", effectiveProgress);
        model.addAttribute("prevLesson", prevLesson);
        model.addAttribute("nextLesson", nextLesson);
        model.addAttribute("lessonFlashcards", lessonFlashcards);
        model.addAttribute("registration", registration);
        model.addAttribute("activeMenu", "my-courses");
        return "pages/learning/lesson-study";
    }

    private String resolveLearningRoomRefererPath(HttpServletRequest request, Long requestedLessonId) {
        if (request == null) {
            return null;
        }
        String referer = request.getHeader("Referer");
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            String path = java.net.URI.create(referer).getPath();
            if (path != null && path.matches("^/learning/(courses/\\d+/)?lessons/\\d+$")) {
                if (requestedLessonId != null && path.endsWith("/lessons/" + requestedLessonId)) {
                    return null;
                }
                return path;
            }
        } catch (IllegalArgumentException ignored) {
        }
        return null;
    }

    /**
     * Mark Lesson as Completed
     */
    @PostMapping("/lessons/{lessonId}/complete")
    public String completeLesson(
            @PathVariable Long lessonId,
            Principal principal,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        Lesson lesson = lessonRepository.findById(lessonId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy bài học có ID: " + lessonId));
        Course course = (lesson.getCourse() != null)
                ? courseService.getCourseById(lesson.getCourse().getId())
                : null;
        if (course == null && lesson.getCourse() != null) {
            course = lesson.getCourse();
        }

        // Chặn quyền hoàn thành bài học nếu học viên chưa đăng ký khóa học
        boolean isEnrolled = (course != null) && registrationService.isUserEnrolled(learner.getId(), course.getId());
        if (!isEnrolled) {
            CourseRegistration registration = course != null
                    ? registrationService.getRegistration(learner.getId(), course.getId())
                    : null;
            if (registration != null
                    && CourseRegistration.STATUS_PENDING_PAYMENT.equalsIgnoreCase(registration.getStatus())) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Khóa học này đang chờ thanh toán. Vui lòng hoàn tất thanh toán để tiếp tục!");
                return "redirect:/learning/courses/" + course.getId() + "/register";
            }
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Bạn chưa đăng ký khóa học này. Vui lòng đăng ký khóa học để ghi nhận tiến độ!");
            return "redirect:/courses/" + (course != null ? course.getId() : 1);
        }

        List<Lesson> courseLessons = courseService.getCourseLessons(course.getId());
        int currentIdx = -1;
        for (int i = 0; i < courseLessons.size(); i++) {
            if (courseLessons.get(i).getId().equals(lesson.getId())) {
                currentIdx = i;
                break;
            }
        }

        // Bài luyện tập: chỉ được tính là đã học khi đã nộp bài luyện tập với kết quả đạt.
        boolean practicePassed;
        try {
            practicePassed = quizService.hasPassedRequiredPractice(lesson.getId(), learner.getId());
        } catch (Exception e) {
            log.warn("Could not check practice result for userId={}, lessonId={}: {}",
                    learner.getId(), lesson.getId(), e.getMessage());
            practicePassed = false;
        }
        if (!practicePassed) {
            // Không đánh dấu hoàn thành, nhưng vẫn cho learner chuyển sang bài kế tiếp.
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Bạn cần nộp bài luyện tập và đạt điểm yêu cầu thì bài \"" + lesson.getTitle() + "\" mới được tính là đã học.");
            if (currentIdx >= 0 && currentIdx < courseLessons.size() - 1) {
                return "redirect:/learning/lessons/" + courseLessons.get(currentIdx + 1).getId();
            }
            return "redirect:/learning/courses/" + course.getId() + "/lessons";
        }

        // Record granular lesson completion in Learning Schedule & synchronize course
        // registration progress
        try {
            if (!lessonProgressService.markLessonCompleted(learner.getId(), course.getId(), lesson.getId())) {
                redirectAttributes.addFlashAttribute("warningMessage",
                        "Bạn cần đăng ký và thanh toán khóa học trước khi tiếp tục.");
                return "redirect:/learning/courses/" + course.getId() + "/register";
            }
        } catch (Exception e) {
            log.warn("Could not mark granular lesson completion for userId={}, lessonId={}: {}",
                    learner.getId(), lesson.getId(), e.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Không thể cập nhật tiến độ bài học. Vui lòng thử lại.");
            return "redirect:/learning/lessons/" + lesson.getId();
        }

        redirectAttributes.addFlashAttribute("successMessage",
                "Chúc mừng bạn đã hoàn thành bài học: " + lesson.getTitle() + "!");

        if (currentIdx >= 0 && currentIdx < courseLessons.size() - 1) {
            Lesson next = courseLessons.get(currentIdx + 1);
            return "redirect:/learning/lessons/" + next.getId();
        } else {
            return "redirect:/learning/courses/" + course.getId() + "/lessons";
        }
    }

    /**
     * Unified Course Catalog: Redirect to the unified /courses page
     */
    @GetMapping("/courses")
    public String learnerCourseList(
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String keyword) {
        String lvl = (level != null && !"ALL".equalsIgnoreCase(level)) ? level : "";
        String kw = keyword != null ? keyword : "";
        if (!lvl.isBlank() && !kw.isBlank()) {
            return "redirect:/courses?level=" + lvl + "&q=" + kw;
        } else if (!lvl.isBlank()) {
            return "redirect:/courses?level=" + lvl;
        } else if (!kw.isBlank()) {
            return "redirect:/courses?q=" + kw;
        }
        return "redirect:/courses";
    }

    /**
     * Unified Course Detail Screen: Redirect to unified /courses/{id}
     */
    @GetMapping("/courses/{id}")
    public String learnerCourseDetail(@PathVariable Long id) {
        return "redirect:/courses/" + id;
    }

    /**
     * UC-18: View Recommended Course
     */
    @GetMapping("/courses/recommended")
    public String viewRecommendedCourses(Principal principal, HttpSession session, Model model) {
        User learner = getCurrentLearner(principal, session);
        if (learner != null && learner.getId() != null && userRepository != null) {
            learner = userRepository.findById(learner.getId()).orElse(learner);
            if (session != null) {
                session.setAttribute("CACHED_RESOLVED_USER", learner);
            }
        }
        com.jeps.modules.course.dto.ExamRecommendationDto examRecommendation = null;
        boolean hasMockOrPlacementExam = false;
        try {
            var history = examService.getLearnerExamHistory(learner.getId());
            if (history != null) {
                var latestAssessment = history.stream()
                        .filter(h -> "PLACEMENT_TEST".equalsIgnoreCase(h.getExamType())
                                || "JLPT_MOCK".equalsIgnoreCase(h.getExamType()))
                        .findFirst()
                        .orElse(null);
                if (latestAssessment != null && latestAssessment.getResultId() != null) {
                    hasMockOrPlacementExam = true;
                    var fullResult = examService.getHistoricalResult(latestAssessment.getResultId(), learner.getId());
                    if (fullResult != null) {
                        examRecommendation = recommendationService.getRecommendationsFromExamResult(
                                fullResult, learner.getId(), learner.getTargetJlptLevel(), "NO",
                                fullResult.getJlptLevel());
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Could not load placement-based recommendation for learner {}: {}", learner.getId(),
                    ex.getMessage());
        }

        boolean hasCourseProgress = registrationService.getUserRegistrations(learner.getId()).stream()
                .anyMatch(r -> r.getProgressPercent() != null && r.getProgressPercent() > 0);
        boolean canGenerateRoadmap = hasMockOrPlacementExam || examRecommendation != null || hasCourseProgress;

        List<Course> otherCourses = recommendationService.getOtherAvailableCourses(learner.getId());

        model.addAttribute("learner", learner);
        model.addAttribute("savedRoadmapJson", learner.getAiRoadmapJson());
        model.addAttribute("examRecommendation", examRecommendation);
        model.addAttribute("canGenerateRoadmap", canGenerateRoadmap);
        model.addAttribute("otherCourses", otherCourses);
        model.addAttribute("levels", List.of("N5", "N4", "N3", "N2", "N1"));
        model.addAttribute("activeMenu", "recommended");
        return "pages/learning/recommended-courses";
    }

    private boolean isCoursePublicStatus(Course course) {
        if (course == null || course.getStatus() == null) {
            return false;
        }
        String status = course.getStatus().trim().toUpperCase(Locale.ROOT);
        return "PUBLISHED".equals(status) || "ACTIVE".equals(status) || "PUBLIC".equals(status);
    }

    /**
     * UC-19: Register for Course Screen
     */
    @GetMapping("/courses/{id}/register")
    public String registerCoursePage(
            @PathVariable Long id,
            Principal principal,
            HttpSession session,
            Model model,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        Course course;
        try {
            course = courseService.getCourseById(id);
        } catch (NoSuchElementException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy khóa học yêu cầu.");
            return "redirect:/courses";
        }

        if (!isCoursePublicStatus(course)) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Khóa học này hiện chưa được xuất bản hoặc đã lưu trữ, không thể đăng ký.");
            return "redirect:/courses";
        }

        CourseRegistration existingRegistration = registrationService.getRegistration(learner.getId(), course.getId());
        if (registrationService.isUserEnrolled(learner.getId(), course.getId())) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Bạn đã đăng ký khóa học này trước đó. Dưới đây là thông tin chi tiết khóa học của bạn.");
            return "redirect:/courses/" + id;
        }

        if (existingRegistration != null
                && !CourseRegistration.STATUS_PENDING_PAYMENT.equalsIgnoreCase(existingRegistration.getStatus())) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Đăng ký khóa học hiện không thể tiếp tục. Vui lòng liên hệ hỗ trợ.");
            return "redirect:/courses/" + id;
        }

        java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
        boolean freeCourse = finalPrice.signum() == 0;
        if (!model.containsAttribute("registrationRequest")) {
            CourseRegistrationRequest request = CourseRegistrationRequest.builder()
                    .courseId(course.getId())
                    .fullName(learner.getFullName())
                    .email(learner.getEmail())
                    .phone(learner.getPhone())
                    .paymentMethod(freeCourse ? "FREE" : "SEPAY")
                    .termsAccepted(true)
                    .build();
            model.addAttribute("registrationRequest", request);
        }

        model.addAttribute("learner", learner);
        model.addAttribute("course", course);
        model.addAttribute("finalCoursePrice", finalPrice);
        model.addAttribute("isFreeCourse", freeCourse);
        model.addAttribute("activeMenu", "courses");
        return "pages/learning/register-course";
    }

    /**
     * UC-19: Process Register for Course
     */
    @PostMapping("/courses/{id}/register")
    public String handleRegisterCourse(
            @PathVariable Long id,
            @Valid @ModelAttribute("registrationRequest") CourseRegistrationRequest request,
            BindingResult bindingResult,
            Principal principal,
            HttpSession session,
            Model model,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        Course course = courseService.getCourseById(id);
        request.setCourseId(id);

        if (bindingResult.hasErrors()) {
            model.addAttribute("learner", learner);
            model.addAttribute("course", course);
            java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
            model.addAttribute("finalCoursePrice", finalPrice);
            model.addAttribute("isFreeCourse", finalPrice.signum() == 0);
            model.addAttribute("activeMenu", "courses");
            return "pages/learning/register-course";
        }

        try {
            java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
            if (finalPrice.signum() == 0) {
                registrationService.registerCourse(learner.getId(), request);
            } else {
                CourseRegistration pendingRegistration = registrationService.createPendingRegistration(learner.getId(),
                        request);
                return "redirect:/checkout/" + id + "?registrationId=" + pendingRegistration.getId();
            }
            redirectAttributes.addFlashAttribute("successMessage",
                    "Chúc mừng bạn đã đăng ký thành công khóa học: " + course.getTitle()
                            + "! Bạn có thể bắt đầu bài học ngay bây giờ.");
            return "redirect:/courses/" + id;
        } catch (IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("warningMessage", ex.getMessage());
            return isCoursePublicStatus(course) ? "redirect:/courses/" + id : "redirect:/courses";
        } catch (Exception ex) {
            log.error("Failed to register course ID: {} for user ID: {}", id, learner.getId(), ex);
            model.addAttribute("errorMessage",
                    "Đã có lỗi xảy ra trong quá trình đăng ký khóa học. Vui lòng thử lại sau.");
            model.addAttribute("learner", learner);
            model.addAttribute("course", course);
            java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
            model.addAttribute("finalCoursePrice", finalPrice);
            model.addAttribute("isFreeCourse", finalPrice.signum() == 0);
            model.addAttribute("activeMenu", "courses");
            return "pages/learning/register-course";
        }
    }

    /**
     * Learner My Courses
     */
    @GetMapping("/my-courses")
    public String myCourses(Principal principal, HttpSession session, Model model) {
        User learner = getCurrentLearner(principal, session);
        List<CourseRegistration> registrations = registrationService.getUserRegistrations(learner.getId());
        courseService.populateVisibleLessonCounts(
                registrations.stream().map(CourseRegistration::getCourse).toList());

        long inProgressCount = registrations.stream()
                .filter(r -> !"COMPLETED".equalsIgnoreCase(r.getStatus())
                        && (r.getProgressPercent() == null || r.getProgressPercent() < 100))
                .count();

        long completedCount = registrations.stream()
                .filter(r -> "COMPLETED".equalsIgnoreCase(r.getStatus())
                        || (r.getProgressPercent() != null && r.getProgressPercent() == 100))
                .count();

        model.addAttribute("learner", learner);
        model.addAttribute("registrations", registrations);
        model.addAttribute("totalCount", registrations.size());
        model.addAttribute("inProgressCount", inProgressCount);
        model.addAttribute("completedCount", completedCount);
        model.addAttribute("activeMenu", "my-courses");
        return "pages/learning/my-courses";
    }

    private boolean ensureCourseAccess(Long userId, Course course) {
        if (registrationService.isUserEnrolled(userId, course.getId())) {
            return true;
        }
        return registrationService.ensureFreeRegistrationForAccess(userId, course.getId()).isPresent();
    }
}
