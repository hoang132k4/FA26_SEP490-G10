package com.jeps.modules.course.service.impl;

import com.jeps.modules.course.dto.ExamRecommendationDto;
import com.jeps.modules.course.dto.RecommendedCourseItem;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CourseRecommendationServiceImpl implements CourseRecommendationService {

    private final CourseRepository courseRepository;
    private final CourseRegistrationRepository registrationRepository;
    private final UserRepository userRepository;

    @Override
    public List<RecommendedCourseItem> getRecommendationsForLearner(Long userId) {
        String currentLevel = "N5";
        String targetLevel = "N4";

        if (userId != null) {
            User user = userRepository.findById(userId).orElse(null);
            if (user != null) {
                if (user.getCurrentJlptLevel() != null && !user.getCurrentJlptLevel().isBlank()) {
                    currentLevel = user.getCurrentJlptLevel();
                }
                if (user.getTargetJlptLevel() != null && !user.getTargetJlptLevel().isBlank()) {
                    targetLevel = user.getTargetJlptLevel();
                }
            }
        }

        List<RecommendedCourseItem> items = new ArrayList<>();

        // Fetch enrolled course IDs once instead of querying DB in a loop
        java.util.Set<Long> enrolledCourseIds = new java.util.HashSet<>();
        if (userId != null) {
            List<com.jeps.modules.course.entity.CourseRegistration> userRegs = registrationRepository.findByUserIdWithCourse(userId);
            for (var r : userRegs) {
                String status = r.getStatus();
                boolean eligible = CourseRegistration.STATUS_ACTIVE.equalsIgnoreCase(status)
                        || CourseRegistration.STATUS_COMPLETED.equalsIgnoreCase(status);
                if (r.getCourse() != null && eligible) {
                    enrolledCourseIds.add(r.getCourse().getId());
                }
            }
        }

        // 1. Primary Recommendation: Target Level Course
        List<Course> targetCourses = courseRepository.findByLevelAndStatus(targetLevel, "PUBLISHED");
        for (Course c : targetCourses) {
            boolean enrolled = enrolledCourseIds.contains(c.getId());
            items.add(RecommendedCourseItem.builder()
                    .course(c)
                    .matchPercentage(98)
                    .matchReason("Phù hợp 100% với mục tiêu đỗ JLPT " + targetLevel + " trong lịch trình học tập của bạn.")
                    .tag("Mục tiêu trọng tâm")
                    .isEnrolled(enrolled)
                    .build());
        }

        // 2. Secondary Recommendation: Current Level Foundation Course (if different from target)
        if (!currentLevel.equalsIgnoreCase(targetLevel)) {
            List<Course> currentCourses = courseRepository.findByLevelAndStatus(currentLevel, "PUBLISHED");
            for (Course c : currentCourses) {
                boolean enrolled = enrolledCourseIds.contains(c.getId());
                items.add(RecommendedCourseItem.builder()
                        .course(c)
                        .matchPercentage(92)
                        .matchReason("Củng cố nền tảng cấp độ " + currentLevel + " vững chắc trước khi tiến lên cấp độ cao hơn.")
                        .tag("Nền tảng bổ trợ")
                        .isEnrolled(enrolled)
                        .build());
            }
        }

        // Fallback if none found
        if (items.isEmpty()) {
            List<Course> all = courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED");
            for (Course c : all) {
                boolean enrolled = enrolledCourseIds.contains(c.getId());
                items.add(RecommendedCourseItem.builder()
                        .course(c)
                        .matchPercentage(85)
                        .matchReason("Khóa học phổ biến được nhiều học viên đánh giá cao tại JEPS.")
                        .tag("Khóa học nổi bật")
                        .isEnrolled(enrolled)
                        .build());
                if (items.size() >= 3) break;
            }
        }

        return items;
    }

    @Override
    public List<Course> getOtherAvailableCourses(Long userId) {
        return courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED");
    }

    @Override
    public ExamRecommendationDto getRecommendationsFromExamResult(ExamResultResponse examResult, Long userId, String targetLevel, String hasStudied, String assignedLevel) {
        if (examResult == null) {
            return null;
        }

        // 1. Resolve effective levels
        if (assignedLevel == null || assignedLevel.isBlank()) {
            assignedLevel = (examResult.getJlptLevel() != null && !examResult.getJlptLevel().isBlank()) 
                    ? examResult.getJlptLevel().trim().toUpperCase() : "N5";
        } else {
            assignedLevel = assignedLevel.trim().toUpperCase();
        }

        if (targetLevel == null || targetLevel.isBlank()) {
            if ("YES".equalsIgnoreCase(hasStudied)) {
                targetLevel = assignedLevel;
            } else {
                targetLevel = switch (assignedLevel) {
                    case "N5" -> "N4";
                    case "N4" -> "N3";
                    case "N3" -> "N2";
                    case "N2" -> "N1";
                    default -> assignedLevel;
                };
            }
        } else {
            targetLevel = targetLevel.trim().toUpperCase();
        }

        int percentage = (examResult.getPercentage() != null) ? examResult.getPercentage().intValue() : 0;
        boolean isAssessmentOk = percentage >= 60;
        String weakestSkill = (examResult.getWeakestSkill() != null && !examResult.getWeakestSkill().isBlank()) 
                ? examResult.getWeakestSkill() : "Ngữ pháp";
        String strongestSkill = (examResult.getStrongestSkill() != null && !examResult.getStrongestSkill().isBlank()) 
                ? examResult.getStrongestSkill() : "Từ vựng";

        // 2. Determine Evaluation Tier & Messaging
        String evalTitle;
        String evalSummary;
        String badgeText;
        String badgeClass;
        String primaryRecommendedLevel;

        if (percentage >= 80) {
            evalTitle = "Xuất sắc! Nền tảng " + assignedLevel + " vững chắc, sẵn sàng bứt phá lên " + targetLevel;
            evalSummary = "Bạn đạt kết quả rất ấn tượng (" + percentage + "%). Nền móng kiến thức ngữ pháp và từ vựng của bạn hoàn toàn đạt chuẩn để theo học ngay chương trình mục tiêu " + targetLevel + ".";
            badgeText = "Nền tảng xuất sắc (" + percentage + "%)";
            badgeClass = "bg-success text-white shadow-sm";
            primaryRecommendedLevel = targetLevel;
        } else if (percentage >= 60) {
            evalTitle = "Đạt yêu cầu đầu vào! Bước đệm tốt để học JLPT " + targetLevel;
            evalSummary = "Bạn đã hoàn thành tốt bài kiểm tra với " + percentage + "%. Bạn đủ điều kiện để học thẳng " + targetLevel + ", tuy nhiên nên chú ý bồi dưỡng thêm kỹ năng " + weakestSkill + ".";
            badgeText = "Đạt chuẩn đầu vào (" + percentage + "%)";
            badgeClass = "bg-success-subtle text-success border border-success-subtle";
            primaryRecommendedLevel = targetLevel;
        } else if (percentage >= 40) {
            evalTitle = "Cần củng cố nền tảng " + assignedLevel + " trước khi bước vào " + targetLevel;
            evalSummary = "Kết quả bài kiểm tra đạt " + percentage + "%, trong đó kỹ năng " + weakestSkill + " còn chưa đạt yêu cầu. Để tránh bị quá tải kiến thức khi lên " + targetLevel + ", bạn nên hoàn thiện khóa học nền tảng " + assignedLevel + " trước.";
            badgeText = "Cần củng cố thêm (" + percentage + "%)";
            badgeClass = "bg-warning-subtle text-warning-emphasis border border-warning-subtle";
            primaryRecommendedLevel = assignedLevel;
        } else {
            evalTitle = "Khuyến nghị xây dựng lại nền móng kiến thức " + assignedLevel;
            evalSummary = "Điểm số hiện tại (" + percentage + "%) cho thấy bạn bị hổng khá nhiều kiến thức cơ bản ở phần " + weakestSkill + ". Hãy bắt đầu với khóa học cốt lõi " + assignedLevel + " để tích lũy từ vựng và ngữ pháp trước.";
            badgeText = "Chưa đạt chuẩn (" + percentage + "%)";
            badgeClass = "bg-danger-subtle text-danger border border-danger-subtle";
            primaryRecommendedLevel = assignedLevel;
        }

        // 3. Find Candidate Courses from Database
        List<Course> allPublished = courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED");
        List<RecommendedCourseItem> recommendations = new ArrayList<>();
        List<Long> addedCourseIds = new ArrayList<>();

        // Tier 1: Primary Course
        Course primaryCourse = findBestCourseForLevel(allPublished, primaryRecommendedLevel, null);
        if (primaryCourse == null) {
            primaryCourse = findBestCourseForLevel(allPublished, assignedLevel, null);
        }
        if (primaryCourse != null) {
            addedCourseIds.add(primaryCourse.getId());
            boolean enrolled = userId != null
                    && registrationRepository.existsEligibleByUserIdAndCourseId(userId, primaryCourse.getId());
            String reason = percentage >= 60 
                    ? "Khóa học mục tiêu trọng tâm giúp bạn chinh phục JLPT " + primaryRecommendedLevel + " theo lộ trình chuẩn."
                    : "Củng cố toàn diện nền móng kiến thức " + primaryRecommendedLevel + " trước khi tiến lên cấp độ cao hơn.";
            recommendations.add(RecommendedCourseItem.builder()
                    .course(primaryCourse)
                    .matchPercentage(percentage >= 80 ? 98 : (percentage >= 60 ? 95 : 92))
                    .matchReason(reason)
                    .tag(percentage >= 60 ? "Lộ trình tối ưu" : "Nền tảng cốt lõi")
                    .isEnrolled(enrolled)
                    .build());
        }

        // Tier 2: Skill-gap Courses (chuyên sâu theo từng kỹ năng yếu thực tế từ bài đánh giá đầu vào)
        List<ExamResultResponse.SkillScoreDto> assessedSkills = new ArrayList<>();
        if (examResult.getCanonicalSkills() != null && !examResult.getCanonicalSkills().isEmpty()) {
            assessedSkills.addAll(examResult.getCanonicalSkills());
        } else if (examResult.getSkillBreakdown() != null) {
            assessedSkills.addAll(examResult.getSkillBreakdown());
        }

        List<ExamResultResponse.SkillScoreDto> weakSkills = assessedSkills.stream()
                .filter(s -> s.getTotalQuestions() > 0 && !"NOT_ASSESSED".equalsIgnoreCase(s.getStatus()))
                .filter(s -> Boolean.TRUE.equals(s.getBelowMinimum()) || (s.getPercentage() != null && s.getPercentage().doubleValue() < 65.0))
                .sorted(Comparator.comparing(s -> s.getPercentage() != null ? s.getPercentage().doubleValue() : 100.0))
                .toList();

        int skillRecAdded = 0;
        for (var ws : weakSkills) {
            if (skillRecAdded >= 2) break;
            String sLabel = ws.getSkillName() != null && !ws.getSkillName().isBlank() ? ws.getSkillName() : ws.getSkillGroup();
            Course gapCourse = findSkillGapCourse(allPublished, primaryRecommendedLevel, assignedLevel, sLabel, addedCourseIds);
            if (gapCourse != null) {
                addedCourseIds.add(gapCourse.getId());
                boolean enrolled = userId != null
                        && registrationRepository.existsEligibleByUserIdAndCourseId(userId, gapCourse.getId());
                String pctText = ws.getPercentage() != null ? ws.getPercentage().intValue() + "%" : "thấp";
                recommendations.add(RecommendedCourseItem.builder()
                        .course(gapCourse)
                        .matchPercentage(89 - skillRecAdded * 2)
                        .matchReason("Kỹ năng " + sLabel + " trong bài đầu vào chỉ đạt " + pctText + ". Khóa chuyên sâu này giúp bù đắp trực tiếp lỗ hổng trước khi học lên cao.")
                        .tag("Chuyên sâu " + sLabel)
                        .isEnrolled(enrolled)
                        .build());
                skillRecAdded++;
            }
        }
        if (skillRecAdded == 0) {
            Course skillGapCourse = findSkillGapCourse(allPublished, primaryRecommendedLevel, assignedLevel, weakestSkill, addedCourseIds);
            if (skillGapCourse != null) {
                addedCourseIds.add(skillGapCourse.getId());
                boolean enrolled = userId != null
                        && registrationRepository.existsEligibleByUserIdAndCourseId(userId, skillGapCourse.getId());
                recommendations.add(RecommendedCourseItem.builder()
                        .course(skillGapCourse)
                        .matchPercentage(88)
                        .matchReason("Tập trung bồi dưỡng chuyên sâu kỹ năng " + weakestSkill + " để không bị điểm liệt và cân bằng năng lực.")
                        .tag("Khắc phục điểm yếu")
                        .isEnrolled(enrolled)
                        .build());
            }
        }

        // Tier 3: Progression (từ cơ bản tới nâng cao) hoặc Luyện đề thực chiến
        if (percentage >= 80) {
            String nextLvl = switch (targetLevel) {
                case "N5" -> "N4";
                case "N4" -> "N3";
                case "N3" -> "N2";
                case "N2" -> "N1";
                default -> null;
            };
            if (nextLvl != null) {
                Course nextStepCourse = findBestCourseForLevel(allPublished, nextLvl, addedCourseIds);
                if (nextStepCourse != null) {
                    addedCourseIds.add(nextStepCourse.getId());
                    boolean enrolled = userId != null
                            && registrationRepository.existsEligibleByUserIdAndCourseId(userId, nextStepCourse.getId());
                    recommendations.add(RecommendedCourseItem.builder()
                            .course(nextStepCourse)
                            .matchPercentage(87)
                            .matchReason("Bạn đạt kết quả xuất sắc (" + percentage + "%). Sau khi hoàn thành " + targetLevel + ", đây là bước nâng cao tiếp theo lên " + nextLvl + ".")
                            .tag("Lộ trình nâng cao")
                            .isEnrolled(enrolled)
                            .build());
                }
            }
        }

        Course practiceCourse = findPracticeCourse(allPublished, primaryRecommendedLevel, targetLevel, addedCourseIds);
        if (practiceCourse != null) {
            addedCourseIds.add(practiceCourse.getId());
            boolean enrolled = userId != null
                    && registrationRepository.existsEligibleByUserIdAndCourseId(userId, practiceCourse.getId());
            recommendations.add(RecommendedCourseItem.builder()
                    .course(practiceCourse)
                    .matchPercentage(85)
                    .matchReason("Luyện giải đề thi chuẩn format quốc tế giúp rèn luyện phản xạ và kỹ năng quản trị thời gian.")
                    .tag("Luyện thi thực chiến")
                    .isEnrolled(enrolled)
                    .build());
        }

        // Fallback: If less than 2 courses, add other high quality courses of target or assigned level
        if (recommendations.size() < 2) {
            for (Course c : allPublished) {
                if (!addedCourseIds.contains(c.getId())) {
                    if (targetLevel.equalsIgnoreCase(c.getLevel()) || assignedLevel.equalsIgnoreCase(c.getLevel())) {
                        addedCourseIds.add(c.getId());
                        boolean enrolled = userId != null
                                && registrationRepository.existsEligibleByUserIdAndCourseId(userId, c.getId());
                        recommendations.add(RecommendedCourseItem.builder()
                                .course(c)
                                .matchPercentage(80)
                                .matchReason("Khóa học chất lượng cao được nhiều học viên đánh giá 5 sao.")
                                .tag("Khóa học bổ trợ")
                                .isEnrolled(enrolled)
                                .build());
                        if (recommendations.size() >= 3) break;
                    }
                }
            }
        }

        RecommendedCourseItem primaryItem = recommendations.isEmpty() ? null : recommendations.get(0);
        RecommendedCourseItem skillGapItem = recommendations.size() > 1 ? recommendations.get(1) : null;
        RecommendedCourseItem practiceItem = recommendations.size() > 2 ? recommendations.get(2) : null;

        return ExamRecommendationDto.builder()
                .evaluationTitle(evalTitle)
                .evaluationSummary(evalSummary)
                .assessmentBadgeText(badgeText)
                .assessmentBadgeClass(badgeClass)
                .targetLevel(targetLevel)
                .currentAssessedLevel(assignedLevel)
                .weakestSkill(weakestSkill)
                .strongestSkill(strongestSkill)
                .percentage(percentage)
                .isAssessmentOk(isAssessmentOk)
                .primaryCourse(primaryItem)
                .skillGapCourse(skillGapItem)
                .practiceCourse(practiceItem)
                .allRecommendations(recommendations)
                .build();
    }

    private Course findBestCourseForLevel(List<Course> courses, String level, List<Long> excludeIds) {
        if (courses == null || level == null) return null;
        return courses.stream()
                .filter(c -> level.equalsIgnoreCase(c.getLevel()))
                .filter(c -> excludeIds == null || !excludeIds.contains(c.getId()))
                .sorted((a, b) -> {
                    boolean aComp = buildSearchableText(a).contains("toàn diện");
                    boolean bComp = buildSearchableText(b).contains("toàn diện");
                    if (aComp != bComp) return aComp ? -1 : 1;
                    boolean aFeatured = Boolean.TRUE.equals(a.getFeatured());
                    boolean bFeatured = Boolean.TRUE.equals(b.getFeatured());
                    if (aFeatured != bFeatured) return aFeatured ? -1 : 1;
                    return Long.compare(b.getId(), a.getId());
                })
                .findFirst()
                .orElse(null);
    }

    private Course findSkillGapCourse(List<Course> courses, String primaryLevel, String fallbackLevel, String weakestSkill, List<Long> excludeIds) {
        if (courses == null || weakestSkill == null) return null;
        String wLower = weakestSkill.toLowerCase();
        List<String> keywords = new ArrayList<>();
        if (wLower.contains("kanji") || wLower.contains("hán tự") || wLower.contains("chữ hán")) {
            keywords.add("hán tự");
            keywords.add("kanji");
        } else if (wLower.contains("từ vựng") || wLower.contains("vocab")) {
            keywords.add("từ vựng");
        } else if (wLower.contains("ngữ pháp") || wLower.contains("grammar")) {
            keywords.add("ngữ pháp");
        } else if (wLower.contains("đọc") || wLower.contains("reading")) {
            keywords.add("đọc");
        } else if (wLower.contains("nghe") || wLower.contains("listening")) {
            keywords.add("nghe");
        }

        Course matched = courses.stream()
                .filter(c -> primaryLevel.equalsIgnoreCase(c.getLevel()))
                .filter(c -> excludeIds == null || !excludeIds.contains(c.getId()))
                .filter(c -> keywords.stream().anyMatch(kw -> matchesKeyword(c, kw)))
                .findFirst()
                .orElse(null);

        if (matched == null && fallbackLevel != null && !fallbackLevel.equalsIgnoreCase(primaryLevel)) {
            matched = courses.stream()
                    .filter(c -> fallbackLevel.equalsIgnoreCase(c.getLevel()))
                    .filter(c -> excludeIds == null || !excludeIds.contains(c.getId()))
                    .filter(c -> keywords.stream().anyMatch(kw -> matchesKeyword(c, kw)))
                    .findFirst()
                    .orElse(null);
        }

        return matched;
    }

    private Course findPracticeCourse(List<Course> courses, String primaryLevel, String targetLevel, List<Long> excludeIds) {
        if (courses == null) return null;
        return courses.stream()
                .filter(c -> primaryLevel.equalsIgnoreCase(c.getLevel()) || (targetLevel != null && targetLevel.equalsIgnoreCase(c.getLevel())))
                .filter(c -> excludeIds == null || !excludeIds.contains(c.getId()))
                .filter(this::matchesPracticeKeyword)
                .findFirst()
                .orElse(null);
    }

    private boolean matchesKeyword(Course c, String keyword) {
        if (keyword == null || keyword.isBlank()) return false;
        return buildSearchableText(c).contains(keyword);
    }

    private boolean matchesPracticeKeyword(Course c) {
        String text = buildSearchableText(c);
        return text.contains("đề") || text.contains("luyện") || text.contains("thực chiến") || text.contains("format");
    }

    private String buildSearchableText(Course c) {
        return (c.getTitle() + " "
                + (c.getShortDescription() != null ? c.getShortDescription() : "") + " "
                + (c.getCoveredSkills() != null ? c.getCoveredSkills() : "")).toLowerCase();
    }
}
