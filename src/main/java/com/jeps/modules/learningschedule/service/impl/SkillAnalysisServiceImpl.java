package com.jeps.modules.learningschedule.service.impl;

import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.*;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.QuestionDto;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.learningschedule.service.SkillAnalysisService;
import com.jeps.modules.exam.service.AssessmentScoringService;
import com.jeps.modules.exam.service.impl.AssessmentScoringServiceImpl;
import com.jeps.modules.quiz.entity.ExerciseResult;
import com.jeps.modules.quiz.repository.ExerciseResultRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZonedDateTime;
import java.util.*;

@Slf4j
@Service
public class SkillAnalysisServiceImpl implements SkillAnalysisService {

    private final ExamService examService;
    private final AssessmentScoringService scoringService;
    private final ExamRepository examRepository;
    private final CourseRepository courseRepository;
    private final LessonRepository lessonRepository;

    @Autowired(required = false)
    private ExerciseResultRepository exerciseResultRepository;

    /**
     * Constructor rút gọn cho unit test: dùng bộ chấm điểm mặc định, không truy vấn repository.
     */
    public SkillAnalysisServiceImpl(ExamService examService) {
        this(examService, new AssessmentScoringServiceImpl(), null, null, null);
    }

    /**
     * Constructor rút gọn cho unit test: truyền bộ chấm điểm, không truy vấn repository.
     */
    public SkillAnalysisServiceImpl(ExamService examService, AssessmentScoringService scoringService) {
        this(examService, scoringService, null, null, null);
    }

    /**
     * Constructor rút gọn cho unit test: có ExamRepository để đối chiếu cấp độ bài thi.
     */
    public SkillAnalysisServiceImpl(ExamService examService, AssessmentScoringService scoringService, ExamRepository examRepository) {
        this(examService, scoringService, examRepository, null, null);
    }

    /**
     * Constructor chính do Spring inject đầy đủ các repository.
     */
    @Autowired
    public SkillAnalysisServiceImpl(ExamService examService, AssessmentScoringService scoringService,
                                   ExamRepository examRepository, CourseRepository courseRepository,
                                   LessonRepository lessonRepository) {
        this.examService = examService;
        this.scoringService = scoringService;
        this.examRepository = examRepository;
        this.courseRepository = courseRepository;
        this.lessonRepository = lessonRepository;
    }

    // Ngưỡng độ chính xác (%) để xếp loại kỹ năng: dưới 50 là yếu, từ 70 trở lên là mạnh
    public static final double WEAK_THRESHOLD = 50.0;
    public static final double STRONG_THRESHOLD = 70.0;

    /**
     * Phân tích năng lực theo bài kiểm tra đầu vào, không giới hạn khóa học.
     */
    @Override
    public SkillProfileDto analyzeLearnerSkills(Long userId, Long resultId) {
        return analyzeLearnerSkills(userId, resultId, null, null);
    }

    /**
     * Phân tích năng lực theo bài kiểm tra đầu vào phù hợp với khóa học.
     */
    @Override
    public SkillProfileDto analyzeLearnerSkills(Long userId, Long resultId, Long courseId) {
        return analyzeLearnerSkills(userId, resultId, courseId, null);
    }

    /**
     * Phân tích năng lực 5 kỹ năng: dùng resultId nếu đúng cấp độ khóa học,
     * nếu không thì lấy bài kiểm tra đầu vào mới nhất cùng cấp độ; không có dữ liệu thì trả về hồ sơ rỗng.
     */
    @Override
    public SkillProfileDto analyzeLearnerSkills(Long userId, Long resultId, Long courseId, String courseLevel) {
        if (userId == null) {
            return buildEmptyProfile(null, null);
        }

        String standardLevel = resolveCourseLevel(courseId, courseLevel);

        Long targetResultId = resultId;
        // resultId truyền vào phải đúng cấp độ khóa học, nếu không thì bỏ qua để tìm bài khác
        if (targetResultId != null && standardLevel != null) {
            try {
                ExamResultResponse checkResult = examService.getHistoricalResult(targetResultId, userId);
                if (checkResult != null) {
                    boolean matches = isExamMatchingLevel(checkResult.getExamId(), checkResult.getExamTitle(), checkResult.getJlptLevel(), courseId, standardLevel);
                    if (!matches) {
                        log.info("ResultId={} does not match level {}. Discarding and searching for level-matching placement result.", targetResultId, standardLevel);
                        targetResultId = null;
                    }
                }
            } catch (Exception e) {
                log.warn("Could not verify historical resultId={} against level {}: {}", targetResultId, standardLevel, e.getMessage());
            }
        }

        if (targetResultId == null) {
            targetResultId = findLatestPlacementResultId(userId, courseId, standardLevel);
        }

        if (targetResultId == null) {
            log.info("No placement assessment record found matching level {} for userId={}, courseId={}. Returning standard/unknown profile.",
                    standardLevel, userId, courseId);
            return buildEmptyProfile(userId, null);
        }

        try {
            ExamResultResponse examResult = examService.getHistoricalResult(targetResultId, userId);
            if (examResult == null) {
                return buildEmptyProfile(userId, targetResultId);
            }
            return buildProfileFromResult(userId, targetResultId, examResult);
        } catch (Exception e) {
            log.warn("Could not load placement exam result for userId={}, resultId={}: {}",
                    userId, targetResultId, e.getMessage());
            return buildEmptyProfile(userId, targetResultId);
        }
    }

    /**
     * Tái hiệu chỉnh năng lực theo bài thi cột mốc, không truyền cấp độ khóa học.
     */
    @Override
    public SkillProfileDto analyzeAndRecalibrateSkills(Long userId, Long courseId, Long fallbackResultId) {
        return analyzeAndRecalibrateSkills(userId, courseId, null, fallbackResultId);
    }

    /**
     * Tái hiệu chỉnh năng lực theo bài thi cột mốc mới nhất của khóa học và so sánh với bài kiểm tra đầu vào
     * để tính mức tiến bộ; chưa thi cột mốc thì dùng lại kết quả bài kiểm tra đầu vào.
     */
    @Override
    public SkillProfileDto analyzeAndRecalibrateSkills(Long userId, Long courseId, String courseLevel, Long fallbackResultId) {
        if (userId == null) {
            return buildEmptyProfile(null, null);
        }

        String standardLevel = resolveCourseLevel(courseId, courseLevel);

        Long latestMilestoneResultId = findLatestMilestoneResultId(userId, courseId, standardLevel);

        if (latestMilestoneResultId != null) {
            try {
                ExamResultResponse milestoneResult = examService.getHistoricalResult(latestMilestoneResultId, userId);
                if (milestoneResult != null) {
                    SkillProfileDto recalibratedProfile = buildProfileFromResult(userId, latestMilestoneResultId, milestoneResult);
                    recalibratedProfile.setRecalibratedFromMilestone(true);
                    recalibratedProfile.setMilestoneExamTitle(milestoneResult.getExamTitle() != null ? milestoneResult.getExamTitle() : "Bài kiểm tra Cột mốc");
                    recalibratedProfile.setMilestoneCompletionDate(milestoneResult.getCompletionDate());
                    recalibratedProfile.setMilestoneScore(milestoneResult.getPercentage() != null ? milestoneResult.getPercentage().intValue() : null);
                    recalibratedProfile.setRecalibrationNote(
                            String.format("Đã tái hiệu chỉnh theo Bài thi Cột mốc: %s",
                                    recalibratedProfile.getMilestoneExamTitle()));

                    // So với bài kiểm tra đầu vào cùng cấp độ để tính mức tiến bộ (accuracyDelta)
                    SkillProfileDto baselineProfile = analyzeLearnerSkills(userId, fallbackResultId, courseId, standardLevel);
                    if (baselineProfile != null && baselineProfile.isAssessmentTaken()) {
                        for (Map.Entry<String, SkillMetricDto> entry : recalibratedProfile.getSkills().entrySet()) {
                            String skillKey = entry.getKey();
                            SkillMetricDto metric = entry.getValue();
                            SkillMetricDto baseMetric = baselineProfile.getSkill(skillKey);
                            if (baseMetric != null && baseMetric.getAccuracyPercentage() != null && metric.getAccuracyPercentage() != null) {
                                metric.setPreviousAccuracy(baseMetric.getAccuracyPercentage());
                                BigDecimal delta = metric.getAccuracyPercentage().subtract(baseMetric.getAccuracyPercentage());
                                metric.setAccuracyDelta(delta);
                                metric.setImproved(delta.compareTo(BigDecimal.ZERO) > 0);
                            }
                        }
                    }

                    log.info("Successfully recalibrated skills from Milestone Exam resultId={} for userId={}, courseId={}, level={}",
                            latestMilestoneResultId, userId, courseId, standardLevel);
                    return applyWeeklyQuizRecalibration(recalibratedProfile, userId, courseId);
                }
            } catch (Exception ex) {
                log.warn("Failed to load milestone exam resultId={} for recalibration: {}", latestMilestoneResultId, ex.getMessage());
            }
        }

        // Chưa có bài thi cột mốc: dùng kết quả bài kiểm tra đầu vào đúng cấp độ, kết hợp quiz 7 ngày qua
        SkillProfileDto placementProfile = analyzeLearnerSkills(userId, fallbackResultId, courseId, standardLevel);
        return applyWeeklyQuizRecalibration(placementProfile, userId, courseId);
    }

    /**
     * Cập nhật lại năng lực 5 kỹ năng dựa trên các bài quiz học viên đã làm trong 7 ngày gần nhất.
     * Nếu đã có điểm đánh giá đầu vào/cột mốc: pha trộn 40% nền tảng + 60% kết quả quiz tuần qua.
     */
    private SkillProfileDto applyWeeklyQuizRecalibration(SkillProfileDto profile, Long userId, Long courseId) {
        if (profile == null || userId == null || exerciseResultRepository == null) {
            return profile;
        }
        try {
            ZonedDateTime since = ZonedDateTime.now().minusDays(7);
            List<Object[]> rows = exerciseResultRepository.findWeeklyQuizResultsWithSkill(userId, courseId, since);
            if ((rows == null || rows.isEmpty()) && courseId != null) {
                rows = exerciseResultRepository.findWeeklyQuizResultsWithSkill(userId, null, since);
            }
            if (rows == null || rows.isEmpty()) {
                return profile;
            }

            Map<String, List<Double>> quizScoresBySkill = new LinkedHashMap<>();
            for (Object[] row : rows) {
                if (row == null || row.length < 2 || !(row[0] instanceof ExerciseResult er)) continue;
                if (er.getPercentage() == null) continue;
                String rawSkill = row[1] != null ? String.valueOf(row[1]) : "";
                String skillKey = normalizeSkillForQuiz(rawSkill);
                if (skillKey == null) continue;
                quizScoresBySkill.computeIfAbsent(skillKey, k -> new ArrayList<>())
                        .add(er.getPercentage().doubleValue());
            }

            if (quizScoresBySkill.isEmpty()) {
                return profile;
            }

            Map<String, SkillMetricDto> skills = profile.getSkills();
            if (skills == null) {
                skills = new LinkedHashMap<>();
                profile.setSkills(skills);
            }

            List<String> summaryParts = new ArrayList<>();
            for (Map.Entry<String, List<Double>> entry : quizScoresBySkill.entrySet()) {
                String skillKey = entry.getKey();
                double quizAvg = entry.getValue().stream().mapToDouble(Double::doubleValue).average().orElse(0.0);

                SkillMetricDto metric = skills.get(skillKey);
                BigDecimal baselinePct = (metric != null && metric.isEvidenceAvailable() && metric.getAccuracyPercentage() != null)
                        ? metric.getAccuracyPercentage()
                        : null;

                double blended = (baselinePct != null)
                        ? (0.4 * baselinePct.doubleValue() + 0.6 * quizAvg)
                        : quizAvg;
                BigDecimal newPct = BigDecimal.valueOf(blended).setScale(1, RoundingMode.HALF_UP);

                SkillProficiency newProf = newPct.doubleValue() < WEAK_THRESHOLD
                        ? SkillProficiency.WEAK
                        : (newPct.doubleValue() >= STRONG_THRESHOLD ? SkillProficiency.STRONG : SkillProficiency.MEDIUM);

                if (metric == null) {
                    metric = SkillMetricDto.builder()
                            .skillKey(skillKey)
                            .skillName(getDisplayName(skillKey))
                            .build();
                    skills.put(skillKey, metric);
                }

                if (baselinePct != null) {
                    metric.setPreviousAccuracy(baselinePct);
                    BigDecimal delta = newPct.subtract(baselinePct);
                    metric.setAccuracyDelta(delta);
                    metric.setImproved(delta.compareTo(BigDecimal.ZERO) > 0);
                }
                metric.setAccuracyPercentage(newPct);
                metric.setProficiency(newProf);
                metric.setEvidenceAvailable(true);

                summaryParts.add(getDisplayName(skillKey) + " (" + entry.getValue().size() + " quiz, TB "
                        + BigDecimal.valueOf(quizAvg).setScale(0, RoundingMode.HALF_UP) + "%)");
            }

            // Cập nhật lại các danh sách weak/medium/strong và kỹ năng mạnh/yếu nhất
            List<String> weakList = new ArrayList<>();
            List<String> mediumList = new ArrayList<>();
            List<String> strongList = new ArrayList<>();
            String weakest = null;
            String strongest = null;
            BigDecimal low = BigDecimal.valueOf(101);
            BigDecimal high = BigDecimal.valueOf(-1);

            for (SkillMetricDto m : skills.values()) {
                if (m == null || !m.isEvidenceAvailable() || m.getAccuracyPercentage() == null) continue;
                String name = m.getSkillName() != null ? m.getSkillName() : getDisplayName(m.getSkillKey());
                if (m.getProficiency() == SkillProficiency.WEAK) weakList.add(name);
                else if (m.getProficiency() == SkillProficiency.STRONG) strongList.add(name);
                else if (m.getProficiency() == SkillProficiency.MEDIUM) mediumList.add(name);

                if (m.getAccuracyPercentage().compareTo(low) < 0) {
                    low = m.getAccuracyPercentage();
                    weakest = name;
                }
                if (m.getAccuracyPercentage().compareTo(high) > 0) {
                    high = m.getAccuracyPercentage();
                    strongest = name;
                }
            }

            profile.setWeakSkills(weakList);
            profile.setMediumSkills(mediumList);
            profile.setStrongSkills(strongList);
            if (weakest != null) profile.setWeakestSkillName(weakest);
            if (strongest != null) profile.setStrongestSkillName(strongest);
            profile.setWeeklyQuizUpdated(true);
            profile.setWeeklyQuizCount(rows.size());
            profile.setWeeklyQuizSummary("Đã tự động cập nhật lộ trình tuần này từ " + rows.size()
                    + " bài quiz trong 7 ngày qua: " + String.join(", ", summaryParts) + ".");
        } catch (Exception ex) {
            log.warn("Could not apply weekly quiz recalibration for userId={}: {}", userId, ex.getMessage());
        }
        return profile;
    }

    private String normalizeSkillForQuiz(String rawSkill) {
        if (rawSkill == null || rawSkill.isBlank()) return null;
        String upper = rawSkill.trim().toUpperCase();
        if (upper.contains("KANJI") || upper.contains("HÁN")) return "KANJI";
        if (upper.contains("VOCAB") || upper.contains("TỪ VỰNG")) return "VOCABULARY";
        if (upper.contains("GRAMMAR") || upper.contains("NGỮ PHÁP")) return "GRAMMAR";
        if (upper.contains("READ") || upper.contains("ĐỌC")) return "READING";
        if (upper.contains("LISTEN") || upper.contains("NGHE")) return "LISTENING";
        return null;
    }

    /**
     * Tìm resultId của bài thi cột mốc mới nhất thuộc khóa học (theo bài học cột mốc, courseId hoặc cấp độ JLPT).
     */
    private Long findLatestMilestoneResultId(Long userId, Long courseId, String targetCourseLevel) {
        try {
            List<ExamHistoryDto> history = examService.getLearnerExamHistory(userId);
            if (history == null || history.isEmpty()) {
                return null;
            }

            String standardLevel = resolveCourseLevel(courseId, targetCourseLevel);

            // Gom examId của các bài thi cột mốc thuộc khóa học từ bài học, courseId và cấp độ JLPT
            Set<Long> courseMilestoneExamIds = new HashSet<>();

            if (courseId != null && lessonRepository != null) {
                try {
                    List<Lesson> lessons = lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId);
                    if (lessons != null) {
                        for (Lesson l : lessons) {
                            if (l.isMilestoneExam() && l.getExamId() != null) {
                                courseMilestoneExamIds.add(l.getExamId());
                            }
                        }
                    }
                } catch (Exception ex) {
                    log.warn("Could not query milestone lessons for courseId={}: {}", courseId, ex.getMessage());
                }
            }

            if (courseId != null && examRepository != null) {
                try {
                    List<Exam> byCourse = examRepository.findByCourseIdAndExamTypeIgnoreCase(courseId, "MILESTONE");
                    if (byCourse != null) {
                        for (Exam e : byCourse) {
                            courseMilestoneExamIds.add(e.getExamId());
                        }
                    }
                } catch (Exception ex) {
                    log.warn("Could not query milestone exams by courseId={}: {}", courseId, ex.getMessage());
                }
            }

            if (standardLevel != null && !standardLevel.isBlank() && examRepository != null) {
                try {
                    List<Exam> byLevel = examRepository.findByExamTypeIgnoreCaseAndJlptLevelIgnoreCase("MILESTONE", standardLevel);
                    if (byLevel != null) {
                        for (Exam e : byLevel) {
                            courseMilestoneExamIds.add(e.getExamId());
                        }
                    }
                } catch (Exception ex) {
                    log.warn("Could not query milestone exams by level={}: {}", standardLevel, ex.getMessage());
                }
            }

            final String targetLevel = standardLevel;

            return history.stream()
                    .filter(h -> {
                        boolean isMilestone = "MILESTONE".equalsIgnoreCase(h.getExamType())
                                || (h.getExamTitle() != null && (
                                        h.getExamTitle().toLowerCase().contains("cột mốc") ||
                                        h.getExamTitle().toLowerCase().contains("milestone")));
                        if (!isMilestone) {
                            return false;
                        }

                        if (!courseMilestoneExamIds.isEmpty() && h.getExamId() != null && courseMilestoneExamIds.contains(h.getExamId())) {
                            return true;
                        }

                        if (targetLevel != null && !targetLevel.isBlank()) {
                            return isExamMatchingLevel(h.getExamId(), h.getExamTitle(), h.getJlptLevel(), courseId, targetLevel);
                        }

                        // Không có ngữ cảnh khóa học thì nhận mọi bài thi cột mốc
                        return courseMilestoneExamIds.isEmpty();
                    })
                    .max(Comparator.comparing(ExamHistoryDto::getResultId))
                    .map(ExamHistoryDto::getResultId)
                    .orElse(null);
        } catch (Exception e) {
            log.warn("Error finding latest milestone result for userId={}, courseId={}: {}", userId, courseId, e.getMessage());
            return null;
        }
    }

    /**
     * Tìm resultId của bài kiểm tra đầu vào (Placement Test) mới nhất; nếu khóa học có cấp độ thì bài thi phải cùng cấp độ.
     */
    private Long findLatestPlacementResultId(Long userId, Long courseId, String targetCourseLevel) {
        try {
            List<ExamHistoryDto> history = examService.getLearnerExamHistory(userId);
            if (history == null || history.isEmpty()) {
                return null;
            }

            String standardLevel = resolveCourseLevel(courseId, targetCourseLevel);

            return history.stream()
                    .filter(h -> {
                        boolean isPlacement = "PLACEMENT_TEST".equalsIgnoreCase(h.getExamType())
                                || (h.getExamTitle() != null && (
                                        h.getExamTitle().toLowerCase().contains("đánh giá năng lực") ||
                                        h.getExamTitle().toLowerCase().contains("placement")));
                        if (!isPlacement) {
                            return false;
                        }

                        if (standardLevel != null) {
                            return isExamMatchingLevel(h.getExamId(), h.getExamTitle(), h.getJlptLevel(), courseId, standardLevel);
                        }

                        return true;
                    })
                    .max(Comparator.comparing(ExamHistoryDto::getResultId))
                    .map(ExamHistoryDto::getResultId)
                    .orElse(null);
        } catch (Exception e) {
            log.warn("Error finding latest placement result for userId={}, courseId={}, level={}: {}", userId, courseId, targetCourseLevel, e.getMessage());
            return null;
        }
    }

    /**
     * Tách cấp độ JLPT (N1–N5) từ một chuỗi bất kỳ, không tìm thấy thì trả về null.
     */
    private String extractStandardLevel(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String upper = text.toUpperCase();
        for (String lvl : List.of("N1", "N2", "N3", "N4", "N5")) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<![A-Z0-9])" + lvl + "(?![A-Z0-9])").matcher(upper);
            if (m.find()) {
                return lvl;
            }
        }
        return null;
    }

    /**
     * Xác định cấp độ JLPT: ưu tiên giá trị truyền vào, sau đó lấy theo level, tiêu đề hoặc mã của khóa học.
     */
    private String resolveCourseLevel(Long courseId, String explicitLevel) {
        String lvl = extractStandardLevel(explicitLevel);
        if (lvl != null) {
            return lvl;
        }
        if (courseId != null && courseRepository != null) {
            try {
                Course course = courseRepository.findById(courseId).orElse(null);
                if (course != null) {
                    lvl = extractStandardLevel(course.getLevel());
                    if (lvl != null) return lvl;
                    lvl = extractStandardLevel(course.getTitle());
                    if (lvl != null) return lvl;
                    lvl = extractStandardLevel(course.getCode());
                    if (lvl != null) return lvl;
                }
            } catch (Exception ex) {
                log.warn("Could not query Course for courseId={}: {}", courseId, ex.getMessage());
            }
        }
        return null;
    }

    /**
     * Kiểm tra bài thi có đúng cấp độ khóa học không, lần lượt xét jlptLevel, tiêu đề và dữ liệu Exam trong DB.
     */
    private boolean isExamMatchingLevel(Long examId, String examTitle, String jlptLevel, Long courseId, String targetCourseLevel) {
        String standardTarget = extractStandardLevel(targetCourseLevel);
        if (standardTarget == null) {
            return true;
        }

        String examLvl = extractStandardLevel(jlptLevel);
        if (examLvl != null) {
            return standardTarget.equalsIgnoreCase(examLvl);
        }

        String titleLvl = extractStandardLevel(examTitle);
        if (titleLvl != null) {
            return standardTarget.equalsIgnoreCase(titleLvl);
        }

        if (examId != null && examRepository != null) {
            try {
                Exam exam = examRepository.findById(examId).orElse(null);
                if (exam != null) {
                    String entityLvl = extractStandardLevel(exam.getJlptLevel());
                    if (entityLvl != null) {
                        return standardTarget.equalsIgnoreCase(entityLvl);
                    }
                    String entityTitleLvl = extractStandardLevel(exam.getTitle() != null ? exam.getTitle() : exam.getExamTitle());
                    if (entityTitleLvl != null) {
                        return standardTarget.equalsIgnoreCase(entityTitleLvl);
                    }
                    if (exam.getCourseId() != null && courseId != null && exam.getCourseId().equals(courseId)) {
                        return true;
                    }
                }
            } catch (Exception ex) {
                log.warn("Error checking exam entity for examId={}: {}", examId, ex.getMessage());
            }
        }

        return false;
    }

    /**
     * Tạo hồ sơ năng lực từ kết quả bài thi: tính số câu đúng/tổng theo từng kỹ năng rồi xếp loại WEAK, MEDIUM, STRONG.
     * Nếu không có chi tiết từng câu hỏi thì dùng bảng điểm theo nhóm kỹ năng của bài thi.
     */
    private SkillProfileDto buildProfileFromResult(Long userId, Long resultId, ExamResultResponse result) {
        Map<String, int[]> accumulators = new LinkedHashMap<>();
        // Mỗi kỹ năng lưu [số câu đúng, tổng số câu]
        accumulators.put("KANJI", new int[]{0, 0});
        accumulators.put("VOCABULARY", new int[]{0, 0});
        accumulators.put("GRAMMAR", new int[]{0, 0});
        accumulators.put("READING", new int[]{0, 0});
        accumulators.put("LISTENING", new int[]{0, 0});

        List<QuestionDto> questions = result.getQuestions();
        boolean hasGranularQuestions = questions != null && !questions.isEmpty();

        if (hasGranularQuestions) {
            for (QuestionDto q : questions) {
                String normalizedSkill = mapQuestionToSkill(q);
                int[] acc = accumulators.get(normalizedSkill);
                if (acc != null) {
                    acc[1]++;
                    if (Boolean.TRUE.equals(q.getIsUserCorrect())) {
                        acc[0]++;
                    }
                }
            }
        }

        // Câu hỏi không gán được kỹ năng thì dùng bảng điểm theo nhóm kỹ năng
        boolean anyGranularMeasured = accumulators.values().stream().anyMatch(a -> a[1] > 0);
        if (!anyGranularMeasured) {
            List<ExamResultResponse.SkillScoreDto> sourceBreakdown = (result.getCanonicalSkills() != null && !result.getCanonicalSkills().isEmpty())
                    ? result.getCanonicalSkills()
                    : result.getSkillBreakdown();

            if (sourceBreakdown != null) {
                for (ExamResultResponse.SkillScoreDto score : sourceBreakdown) {
                    // Kỹ năng không được kiểm tra thì bỏ qua để giữ trạng thái UNKNOWN
                    if ("NOT_ASSESSED".equalsIgnoreCase(score.getStatus()) || score.getTotalQuestions() == 0) {
                        continue;
                    }
                    String group = score.getSkillGroup();
                    int total = score.getTotalQuestions();
                    int correct = score.getCorrectCount();
                    if ("READING".equalsIgnoreCase(group)) {
                        accumulators.put("READING", new int[]{correct, total});
                    } else if ("LISTENING".equalsIgnoreCase(group)) {
                        accumulators.put("LISTENING", new int[]{correct, total});
                    } else if ("KANJI".equalsIgnoreCase(group)) {
                        accumulators.put("KANJI", new int[]{correct, total});
                    } else if ("VOCABULARY".equalsIgnoreCase(group)) {
                        accumulators.put("VOCABULARY", new int[]{correct, total});
                    } else if ("GRAMMAR".equalsIgnoreCase(group)) {
                        accumulators.put("GRAMMAR", new int[]{correct, total});
                    } else if ("VOCAB_GRAMMAR".equalsIgnoreCase(group)) {
                        // Nhóm gộp Từ vựng - Ngữ pháp: dùng chung điểm cho cả hai kỹ năng
                        accumulators.put("VOCABULARY", new int[]{correct, total});
                        accumulators.put("GRAMMAR", new int[]{correct, total});
                    }
                }
            }
        }

        Map<String, SkillMetricDto> skillMetrics = new LinkedHashMap<>();
        List<String> weakList = new ArrayList<>();
        List<String> mediumList = new ArrayList<>();
        List<String> strongList = new ArrayList<>();

        String weakestSkill = null;
        String strongestSkill = null;
        BigDecimal lowestPct = BigDecimal.valueOf(101);
        BigDecimal highestPct = BigDecimal.valueOf(-1);

        for (Map.Entry<String, int[]> entry : accumulators.entrySet()) {
            String skillKey = entry.getKey();
            int correct = entry.getValue()[0];
            int total = entry.getValue()[1];

            SkillProficiency prof;
            BigDecimal pct = null;
            boolean evidence = total > 0;

            if (evidence) {
                pct = BigDecimal.valueOf((correct * 100.0) / total).setScale(1, RoundingMode.HALF_UP);
                if (pct.doubleValue() < WEAK_THRESHOLD) {
                    prof = SkillProficiency.WEAK;
                    weakList.add(getDisplayName(skillKey));
                } else if (pct.doubleValue() >= STRONG_THRESHOLD) {
                    prof = SkillProficiency.STRONG;
                    strongList.add(getDisplayName(skillKey));
                } else {
                    prof = SkillProficiency.MEDIUM;
                    mediumList.add(getDisplayName(skillKey));
                }

                if (pct.compareTo(lowestPct) < 0) {
                    lowestPct = pct;
                    weakestSkill = getDisplayName(skillKey);
                }
                if (pct.compareTo(BigDecimal.ZERO) > 0 && pct.compareTo(highestPct) > 0) {
                    highestPct = pct;
                    strongestSkill = getDisplayName(skillKey);
                }
            } else {
                prof = SkillProficiency.UNKNOWN;
            }

            skillMetrics.put(skillKey, SkillMetricDto.builder()
                    .skillKey(skillKey)
                    .skillName(getDisplayName(skillKey))
                    .totalQuestions(total)
                    .correctCount(correct)
                    .accuracyPercentage(pct)
                    .proficiency(prof)
                    .evidenceAvailable(evidence)
                    .build());
        }

        BigDecimal overallAcc = result.getPercentage() != null
                ? result.getPercentage()
                : (result.getTotalQuestions() > 0
                    ? BigDecimal.valueOf((result.getCorrectCount() * 100.0) / result.getTotalQuestions()).setScale(1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO);

        return SkillProfileDto.builder()
                .userId(userId)
                .resultId(resultId)
                .assessmentTitle(result.getExamTitle() != null ? result.getExamTitle() : "Bài đánh giá năng lực đầu vào")
                .jlptLevel(result.getJlptLevel())
                .overallAccuracy(overallAcc)
                .weakestSkillName(weakestSkill)
                .strongestSkillName(strongestSkill)
                .assessmentTaken(true)
                .skills(skillMetrics)
                .weakSkills(weakList)
                .mediumSkills(mediumList)
                .strongSkills(strongList)
                .build();
    }

    /**
     * Xác định kỹ năng chuẩn của một câu hỏi.
     */
    private String mapQuestionToSkill(QuestionDto q) {
        return scoringService.resolveCanonicalSkill(q);
    }

    /**
     * Lấy tên hiển thị tiếng Việt của kỹ năng.
     */
    private String getDisplayName(String skillKey) {
        return scoringService.getSkillDisplayName(skillKey);
    }

    /**
     * Tạo hồ sơ năng lực rỗng (5 kỹ năng UNKNOWN) khi học viên chưa làm bài đánh giá.
     */
    private SkillProfileDto buildEmptyProfile(Long userId, Long resultId) {
        Map<String, SkillMetricDto> map = new LinkedHashMap<>();
        for (String key : List.of("KANJI", "VOCABULARY", "GRAMMAR", "READING", "LISTENING")) {
            map.put(key, SkillMetricDto.builder()
                    .skillKey(key)
                    .skillName(getDisplayName(key))
                    .totalQuestions(0)
                    .correctCount(0)
                    .accuracyPercentage(null)
                    .proficiency(SkillProficiency.UNKNOWN)
                    .evidenceAvailable(false)
                    .build());
        }

        return SkillProfileDto.builder()
                .userId(userId)
                .resultId(resultId)
                .assessmentTitle("Chưa thực hiện bài đánh giá")
                .overallAccuracy(BigDecimal.ZERO)
                .assessmentTaken(false)
                .skills(map)
                .weakSkills(Collections.emptyList())
                .mediumSkills(Collections.emptyList())
                .strongSkills(Collections.emptyList())
                .build();
    }
}
