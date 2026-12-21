package com.jeps.modules.exam.service;

import com.jeps.common.constants.*;
import com.jeps.common.util.QuestionOptionsCodec;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseBatchPreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphrasePreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseResult;
import com.jeps.modules.exam.dto.AiParaphraseDtos.BatchParaphraseItem;
import com.jeps.modules.exam.dto.AiParaphraseDtos.GeneratedVariant;
import com.jeps.modules.exam.dto.ExamQuestionForm;
import com.jeps.modules.exam.dto.ExamQuestionRow;
import com.jeps.modules.exam.dto.GeneratePreview;
import com.jeps.modules.exam.dto.ManagerExamForm;
import com.jeps.modules.exam.dto.SectionProgress;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.entity.ExamQuestion;
import com.jeps.modules.exam.entity.ExamQuestionId;
import com.jeps.modules.exam.repository.ExamQuestionRepository;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.question.service.QuestionImportService;
import com.jeps.modules.question.service.QuestionAudioUrl;
import com.jeps.modules.question.service.QuestionAudioDatabaseService;
import com.jeps.modules.question.service.QuestionPicker;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.hibernate.Session;
import org.springframework.beans.factory.annotation.Autowired;
import com.jeps.modules.manager.courses.service.CourseService;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

import static com.jeps.modules.exam.service.JlptExamStructure.LISTENING;
import static com.jeps.modules.exam.service.JlptExamStructure.READING;
import static com.jeps.modules.exam.service.JlptExamStructure.SECTIONS;
import static com.jeps.modules.exam.service.JlptExamStructure.SECTION_LABELS;

@Service
public class ManagerExamService {

    @Autowired
    private CourseService courseService;

    private final EntityManager entityManager;

    private static final List<String> WRITABLE_STATUSES = List.of("DRAFT", "PUBLISHED", "ARCHIVED");
    private static final List<String> JLPT_LEVELS = Arrays.stream(JlptLevelEnum.values()).map(Enum::name).toList();
    private static final List<String> LANGUAGE_SKILL_ORDER = List.of(
            SkillTypeEnum.KANJI.name(), SkillTypeEnum.VOCABULARY.name(), SkillTypeEnum.GRAMMAR.name());

    private final ExamRepository examRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final QuestionRepository questionRepository;
    private final QuestionImportService questionImportService;
    private final QuestionAudioDatabaseService audioDatabaseService;
    private final AiQuestionGeneratorClient aiQuestionGeneratorClient;
    private final Random random = new Random();

    public ManagerExamService(ExamRepository examRepository,
                              ExamQuestionRepository examQuestionRepository,
                              QuestionRepository questionRepository,
                              EntityManager entityManager,
                              QuestionImportService questionImportService,
                              QuestionAudioDatabaseService audioDatabaseService) {
        this(examRepository, examQuestionRepository, questionRepository, entityManager,
                questionImportService, audioDatabaseService, null);
    }

    @Autowired
    public ManagerExamService(ExamRepository examRepository,
                              ExamQuestionRepository examQuestionRepository,
                              QuestionRepository questionRepository,
                              EntityManager entityManager,
                              QuestionImportService questionImportService,
                              QuestionAudioDatabaseService audioDatabaseService,
                              @Autowired(required = false) AiQuestionGeneratorClient aiQuestionGeneratorClient) {
        this.examRepository = examRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.questionRepository = questionRepository;
        this.entityManager = entityManager;
        this.questionImportService = questionImportService;
        this.audioDatabaseService = audioDatabaseService;
        this.aiQuestionGeneratorClient = aiQuestionGeneratorClient;
    }

    // ── Exam CRUD ──

    @Transactional(readOnly = true)
    public Page<Exam> search(String search, String examType, String jlptLevel, String status, int page) {
        return examRepository.searchForManager(norm(search), norm(examType), norm(jlptLevel), norm(status),
                PageRequest.of(Math.max(page, 0), PAGE_SIZE));
    }

    @Transactional(readOnly = true)
    public Exam findById(long examId) {
        return examRepository.findById(examId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đề thi."));
    }

    @Transactional
    @CacheEvict(value = "exams", allEntries = true)
    public Exam create(ManagerExamForm form) {
        validateDomainValues(form);
        validateSectionCounts(form);
        validatePublishReady(null, form);
        validateUniqueTitle(form, null);
        JlptExamStructure jlpt = JlptExamStructure.of(form.getJlptLevel());
        int passingScore = jlpt.passingScore();
        int totalPoints = JlptExamStructure.TOTAL_SCORE;
        Exam exam = new Exam(null, clean(form.getExamTitle()), form.getExamType(), form.getJlptLevel(),
                jlpt.durationMinutes(), totalQuestions(form), passingScore,
                form.getStatus(), optional(form.getDescription()));
        exam.setTotalPoints(totalPoints);
        applySectionCounts(exam, form);
        return examRepository.save(exam);
    }

    @Transactional
    @CacheEvict(value = "exams", allEntries = true)
    public Exam update(long examId, ManagerExamForm form) {
        validateDomainValues(form);
        validateSectionCounts(form);
        Exam exam = findById(examId);
        if (ExamStatusEnum.isPublished(exam.getStatus())) {
            throw new IllegalArgumentException(lockedEditMessage(exam.getStatus()));
        }
        boolean levelChanged = !form.getJlptLevel().equals(exam.getJlptLevel());
        boolean typeChanged = !form.getExamType().equalsIgnoreCase(exam.getExamType());
        boolean courseExam = isCourseExamType(exam.getExamType());
        if (courseExam && (typeChanged || levelChanged)
                && (exam.getCourseId() != null || !courseService.linkedCourseIds(examId).isEmpty())) {
            throw new IllegalArgumentException("Đề đang được gắn vào khóa học. Hãy gỡ đề khỏi khóa học trước khi đổi loại đề hoặc cấp độ.");
        }
        if (typeChanged && isCourseExamType(form.getExamType())
                && (!courseExam || !"DRAFT".equals(exam.getStatus()))) {
            throw new IllegalArgumentException("Hãy tạo đề mới để sử dụng cho kỳ thi giữa kỳ hoặc cuối kỳ.");
        }
        validatePublishReady(examId, form);
        if (levelChanged && examQuestionRepository.countByExamId(examId) > 0) {
            throw new IllegalArgumentException("Không thể đổi cấp độ khi đề thi đã có câu hỏi. Hãy gỡ hết câu hỏi trước.");
        }
        if ("DRAFT".equals(exam.getStatus()) && !levelChanged
                && !ExamStatusEnum.isPublished(form.getStatus())) {
            Map<String, Long> counts = linkedCounts(examId);
            for (String section : SECTIONS) {
                long linked = counts.getOrDefault(section, 0L);
                int required = formQuestions(form, section);
                if (linked > required) {
                    throw new IllegalArgumentException("Phần " + SECTION_LABELS.get(section) + " đang có " + linked
                            + " câu nhưng cấu hình mới chỉ cho phép " + required + " câu. Hãy gỡ bớt "
                            + (linked - required) + " câu trước khi thay đổi cấu hình.");
                }
            }
        }
        validateUniqueTitle(form, exam);
        // Keep an exam's stored duration unless its level changes or no duration has been set.
        JlptExamStructure jlpt = JlptExamStructure.of(form.getJlptLevel());
        if (levelChanged || exam.getDurationMinutes() == null) exam.setDurationMinutes(jlpt.durationMinutes());
        exam.setTotalPoints(JlptExamStructure.TOTAL_SCORE);
        if (levelChanged || exam.getPassingScore() == null) {
            exam.setPassingScore(jlpt.passingScore());
        }
        exam.setExamTitle(clean(form.getExamTitle()));
        exam.setExamType(form.getExamType());
        exam.setJlptLevel(form.getJlptLevel());
        exam.setTotalQuestions(totalQuestions(form));
        exam.setStatus(form.getStatus());
        exam.setDescription(optional(form.getDescription()));
        applySectionCounts(exam, form);
        return examRepository.save(exam);
    }

    private List<Long> affectedCourses(List<Exam> exams, String status) {
        if (ExamStatusEnum.isPublished(status)) return List.of();
        Set<Long> ids = new LinkedHashSet<>();
        for (Exam exam : exams) {
            if (status.equals(exam.getStatus())) continue;
            if (exam.getCourseId() != null) ids.add(exam.getCourseId());
            if (isCourseExamType(exam.getExamType())) ids.addAll(courseService.linkedCourseIds(exam.getExamId()));
        }
        return List.copyOf(ids);
    }

    @Transactional(readOnly = true)
    public List<String> maintenanceCourses(List<Long> ids, String status) {
        return affectedCourses(examRepository.findAllById(ids), status).stream()
                .map(courseService::findCourse).flatMap(java.util.Optional::stream)
                .filter(c -> CourseService.isPublicStatus(c.status())).map(c -> c.title() + " (#" + c.id() + ")").toList();
    }

    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons", "exams"}, allEntries = true)
    public int bulkUpdateStatus(List<Long> ids, String newStatus, boolean confirmMaintenance) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất một đề thi.");
        }
        if (newStatus == null || !WRITABLE_STATUSES.contains(newStatus)) {
            throw new IllegalArgumentException("Trạng thái không hợp lệ.");
        }
        List<Exam> exams = examRepository.findAllById(ids);
        if (exams.size() != ids.size()) {
            throw new IllegalArgumentException("Một số đề thi không tồn tại.");
        }
        List<Long> affected = affectedCourses(exams, newStatus);
        if (!affected.isEmpty()) courseService.prepareExamChange(affected, confirmMaintenance);
        List<Exam> updated = new ArrayList<>();
        for (Exam exam : exams) {
            if (newStatus.equals(exam.getStatus())) continue;
            if ("PUBLISHED".equals(newStatus)) {
                if ("ACTIVE".equals(exam.getStatus())) continue;
                Map<String, Long> counts = linkedCounts(exam.getExamId());
                for (String section : SECTIONS) {
                    long linked = counts.getOrDefault(section, 0L);
                    int required = requiredQuestions(exam, section);
                    if (linked != required) {
                        throw new IllegalArgumentException("Đề thi #" + exam.getExamId()
                                + ": số câu chưa khớp cấu trúc. Không thể chuyển sang " + newStatus + ".");
                    }
                }
                List<Long> inactive = validateListeningAndFindInactive(exam.getExamId());
                if (!inactive.isEmpty()) {
                    throw new IllegalArgumentException("Đề thi #" + exam.getExamId()
                            + " còn câu hỏi không ACTIVE. Không thể chuyển sang " + newStatus + ".");
                }
            }
            exam.setStatus(newStatus);
            updated.add(exam);
        }
        if (!updated.isEmpty()) examRepository.saveAll(updated);
        return updated.size();
    }

    @Transactional(readOnly = true)
    public ManagerExamOptions options() {
        return new ManagerExamOptions(
                Arrays.stream(ExamTypeEnum.values()).map(Enum::name).toList(),
                JLPT_LEVELS,
                WRITABLE_STATUSES);
    }

    /** Number of exams per upper-cased exam type, read in one query. */
    @Transactional(readOnly = true)
    public Map<String, Long> countsByType() {
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : examRepository.countPerType()) {
            counts.put((String) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    public ManagerExamForm newForm() {
        JlptExamStructure jlpt = JlptExamStructure.of(JLPT_LEVELS.get(0));
        ManagerExamForm form = new ManagerExamForm();
        form.setJlptLevel(jlpt.level());
        form.setStatus(ExamStatusEnum.DRAFT.name());
        form.setLanguageQuestions(jlpt.languageQuestions());
        form.setReadingQuestions(jlpt.readingQuestions());
        form.setListeningQuestions(jlpt.listeningQuestions());
        return form;
    }

    public ManagerExamForm toForm(Exam exam) {
        ManagerExamForm form = new ManagerExamForm();
        form.setExamId(exam.getExamId());
        form.setExamTitle(exam.getExamTitle());
        form.setExamType(exam.getExamType());
        form.setJlptLevel(exam.getJlptLevel());
        boolean noStoredCounts = exam.getLanguageQuestions() == null && exam.getReadingQuestions() == null
                && exam.getListeningQuestions() == null;
        Map<String, Long> counts = noStoredCounts ? linkedCounts(exam.getExamId()) : Map.of();
        if (!counts.isEmpty()) {
            // Older course exams never stored per-section counts; show what is actually linked instead of JLPT defaults.
            form.setLanguageQuestions(counts.getOrDefault(JlptExamStructure.LANGUAGE, 0L).intValue());
            form.setReadingQuestions(counts.getOrDefault(READING, 0L).intValue());
            form.setListeningQuestions(counts.getOrDefault(LISTENING, 0L).intValue());
        } else {
            form.setLanguageQuestions(requiredQuestions(exam, JlptExamStructure.LANGUAGE));
            form.setReadingQuestions(requiredQuestions(exam, READING));
            form.setListeningQuestions(requiredQuestions(exam, LISTENING));
        }
        // ACTIVE là trạng thái cũ, tương đương PUBLISHED.
        form.setStatus("ACTIVE".equals(exam.getStatus()) ? "PUBLISHED" : exam.getStatus());
        form.setDescription(exam.getDescription());
        return form;
    }

    @Transactional(readOnly = true)
    public List<SectionProgress> sectionProgress(long examId) {
        return sectionProgress(findById(examId));
    }

    private Map<String, Long> linkedCounts(long examId) {
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : examQuestionRepository.countPerSection(examId)) {
            counts.put((String) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    /** Linked counts of all sections come from one grouped query. */
    @Transactional(readOnly = true)
    public List<SectionProgress> sectionProgress(Exam exam) {
        Map<String, Long> linked = linkedCounts(exam.getExamId());
        return SECTIONS.stream()
                .map(section -> new SectionProgress(section, SECTION_LABELS.get(section),
                        linked.getOrDefault(section, 0L), requiredQuestions(exam, section)))
                .toList();
    }

    // ── Exam-Question Management ──

    @Transactional(readOnly = true)
    public List<ExamQuestionRow> getExamQuestions(long examId) {
        return examQuestionRepository.findByExamIdWithQuestion(examId).stream()
                .map(eq -> {
                    Question q = eq.getQuestion();
                    return new ExamQuestionRow(
                            q.getId(), q.getContent(), q.getQuestionType(),
                            q.getJlptLevel(), q.getSkillType(),
                            eq.getSection(), eq.getOrderIndex(),
                            q.getOptions(), q.getAnswerKey(), q.getParentId());
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public long countExamQuestions(long examId) {
        return examQuestionRepository.countByExamId(examId);
    }

    public static final int PAGE_SIZE = 20;

    /** A full JLPT exam has at most 107 questions; batching sends their inserts in a few round trips. */
    public static final int INSERT_BATCH_SIZE = 50;

    @Transactional(readOnly = true)
    public Page<Question> findAvailableQuestions(long examId, String jlptLevel, String skillType, int page) {
        return questionRepository.findAvailableForExam(examId, norm(jlptLevel), norm(skillType),
                PageRequest.of(Math.max(page, 0), PAGE_SIZE));
    }

    /** Lấy danh sách câu hỏi gốc MULTI_CHOICE (tối đa 100 câu) cùng cấp JLPT để AI Paraphrase. */
    public List<Question> findAiSourceQuestions(String jlptLevel, String skillType) {
        return questionRepository.findAvailableForExam(0L, norm(jlptLevel), norm(skillType)).stream()
                .filter(q -> "MULTI_CHOICE".equalsIgnoreCase(q.getQuestionType()))
                .limit(100)
                .toList();
    }

    /** Gắn câu hỏi vào đề; mỗi phần không được vượt số câu đã cấu hình. */
    @Transactional
    @CacheEvict(value = "exams", allEntries = true)
    public void addQuestionsToExam(long examId, ExamQuestionForm form) {
        addQuestionsToExam(editableContent(examId), form, null);
    }

    private Exam editableContent(long examId) {
        Exam exam = findById(examId);
        if (ExamStatusEnum.isPublished(exam.getStatus())) {
            throw new IllegalArgumentException("Đề thi đang PUBLISHED nên không thể thay đổi câu hỏi. Hãy chuyển đề về DRAFT trước.");
        }
        return exam;
    }

    private void addQuestionsToExam(Exam exam, ExamQuestionForm form, Map<String, Long> knownCounts) {
        long examId = exam.getExamId();
        if (form.getQuestionIds() == null || form.getQuestionIds().isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất một câu hỏi.");
        }
        String forcedSection = form.getSection() == null || form.getSection().isBlank() ? null : form.getSection();
        if (forcedSection != null && !SECTIONS.contains(forcedSection)) {
            throw new IllegalArgumentException("Section không hợp lệ.");
        }

        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(form.getQuestionIds()));
        Map<Long, Question> found = new HashMap<>();
        questionRepository.findAllById(ids).forEach(q -> found.put(q.getId(), q));
        Set<Long> alreadyLinked = new HashSet<>(examQuestionRepository.findLinkedQuestionIds(examId, ids));

        Map<String, List<Question>> bySection = new LinkedHashMap<>();
        for (Long questionId : ids) {
            Question question = found.get(questionId);
            if (question == null) {
                throw new IllegalArgumentException("Câu hỏi #" + questionId + " không tồn tại.");
            }
            if (!"ACTIVE".equals(question.getStatus())) {
                throw new IllegalArgumentException("Câu hỏi #" + questionId + " chưa được kích hoạt (ACTIVE).");
            }
            if (!Objects.equals(question.getJlptLevel(), exam.getJlptLevel())) {
                throw new IllegalArgumentException("Câu hỏi #" + questionId + " thuộc cấp " + question.getJlptLevel()
                        + ", không khớp cấp độ đề thi (" + exam.getJlptLevel() + ").");
            }
            if (alreadyLinked.contains(questionId)) {
                continue;
            }
            String section = forcedSection != null ? forcedSection : sectionOf(question.getSkillType());
            bySection.computeIfAbsent(section, k -> new ArrayList<>()).add(question);
        }

        if (bySection.isEmpty()) return;
        Map<String, Long> counts = knownCounts != null ? knownCounts : linkedCounts(examId);
        for (Map.Entry<String, List<Question>> entry : bySection.entrySet()) {
            String section = entry.getKey();
            long linked = counts.getOrDefault(section, 0L);
            int required = requiredQuestions(exam, section);
            if (linked + entry.getValue().size() > required) {
                throw new IllegalArgumentException(quotaMessage(section, required, linked, entry.getValue().size()));
            }
        }

        for (Map.Entry<String, List<Question>> entry : bySection.entrySet()) {
            String section = entry.getKey();
            int order = examQuestionRepository.maxOrderIndex(examId, section);
            List<ExamQuestion> links = new ArrayList<>();
            for (Question question : entry.getValue()) {
                links.add(ExamQuestion.builder()
                        .id(new ExamQuestionId(examId, question.getId()))
                        .exam(exam)
                        .question(question)
                        .section(section)
                        .orderIndex(++order)
                        .points(1)
                        .build());
            }
            saveLinks(links);
        }
    }

    @Transactional
    public void reorderSection(long examId, String section, List<Long> orderedQuestionIds) {
        editableContent(examId);
        if (!SECTIONS.contains(section)) {
            throw new IllegalArgumentException("Phần đề thi không hợp lệ.");
        }
        List<ExamQuestion> current = examQuestionRepository.findByExamIdAndSectionOrdered(examId, section);
        List<Long> currentIds = current.stream().map(eq -> eq.getId().getQuestionId()).toList();
        if (orderedQuestionIds == null
                || orderedQuestionIds.size() != currentIds.size()
                || !new LinkedHashSet<>(orderedQuestionIds).equals(new LinkedHashSet<>(currentIds))) {
            throw new IllegalArgumentException("Danh sách câu hỏi của phần này đã thay đổi. Hãy tải lại trang rồi kéo thả lại.");
        }
        // Two passes so no intermediate row breaks CHECK(order_index > 0) or UNIQUE(exam_id, section, order_index):
        // first park every row above the current max, then write the final 1..n. Each pass is one statement.
        int offset = current.stream().mapToInt(ExamQuestion::getOrderIndex).max().orElse(0);
        writeSectionOrder(examId, section, orderedQuestionIds, offset);
        writeSectionOrder(examId, section, orderedQuestionIds, 0);
    }

    /** The ids were checked to be exactly the section's questions, so the CASE covers every updated row. */
    private void writeSectionOrder(long examId, String section, List<Long> orderedQuestionIds, int offset) {
        StringBuilder sql = new StringBuilder("UPDATE exam_questions SET order_index = CASE question_id");
        for (int i = 0; i < orderedQuestionIds.size(); i++) sql.append(" WHEN ? THEN CAST(? AS INTEGER)");
        sql.append(" END WHERE exam_id = ? AND section = ?");
        Query query = entityManager.createNativeQuery(sql.toString());
        int position = 1;
        for (int i = 0; i < orderedQuestionIds.size(); i++) {
            query.setParameter(position++, orderedQuestionIds.get(i));
            query.setParameter(position++, offset + i + 1);
        }
        query.setParameter(position++, examId);
        query.setParameter(position, section);
        query.executeUpdate();
    }

    /** Preview: chọn câu ngẫu nhiên nhưng chưa lưu. */
    @Transactional(readOnly = true)
    public GeneratePreview previewQuestions(long examId) {
        Exam exam = findById(examId);
        requireDraft(exam);
        Map<Long, Question> bank = loadBank(examId, exam.getJlptLevel());
        Map<String, Map<String, List<Long>>> unitsBySection = buildUnits(bank);

        Map<String, List<GeneratePreview.PreviewQuestion>> sections = new LinkedHashMap<>();
        Map<String, Long> counts = linkedCounts(examId);
        for (String section : SECTIONS) {
            List<Long> ids = pickSection(exam, section, unitsBySection, bank, counts.getOrDefault(section, 0L));
            sections.put(section, ids.stream().map(id -> toPreviewQuestion(bank.get(id))).toList());
        }
        int total = sections.values().stream().mapToInt(List::size).sum();
        if (total == 0) throw new IllegalArgumentException("Đề thi đã đủ số câu từng phần theo cấu hình.");
        return new GeneratePreview(examId, exam.getJlptLevel(), sections);
    }

    /** Chọn lại một phần duy nhất; phần còn lại giữ nguyên từ preview trước. */
    @Transactional(readOnly = true)
    public GeneratePreview regenerateSection(long examId, String section, GeneratePreview current) {
        if (!SECTIONS.contains(section)) throw new IllegalArgumentException("Section không hợp lệ.");
        Exam exam = findById(examId);
        requireDraft(exam);
        Map<Long, Question> bank = loadBank(examId, exam.getJlptLevel());
        Map<String, Map<String, List<Long>>> unitsBySection = buildUnits(bank);

        List<Long> ids = pickSection(exam, section, unitsBySection, bank,
                examQuestionRepository.countByExamIdAndSection(examId, section));
        Map<String, List<GeneratePreview.PreviewQuestion>> sections = new LinkedHashMap<>(current.sections());
        sections.put(section, ids.stream().map(id -> toPreviewQuestion(bank.get(id))).toList());
        return new GeneratePreview(examId, exam.getJlptLevel(), sections);
    }

    /** Sinh biến thể câu hỏi bằng Gemini AI & Semantic để Manager xem trước trước khi lưu DB. */
    public AiParaphrasePreview previewAiParaphrase(long examId, long sourceQuestionId, int numVariants) {
        if (aiQuestionGeneratorClient == null) {
            throw new IllegalArgumentException("AI Question Generator chưa được cấu hình.");
        }
        Exam exam = findById(examId);
        requireDraft(exam);
        Question source = questionRepository.findById(sourceQuestionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy câu hỏi gốc #" + sourceQuestionId + "."));
        if ("PASSAGE".equalsIgnoreCase(source.getQuestionType())) {
            throw new IllegalArgumentException("Không hỗ trợ AI Paraphrase trực tiếp cho cụm bài đọc/nghe (PASSAGE). Hãy chọn câu hỏi trắc nghiệm đơn.");
        }

        AiParaphraseResult result = aiQuestionGeneratorClient.paraphraseQuestion(source, numVariants, List.of());
        if (!result.aiReachable()) {
            throw new IllegalArgumentException(result.errorMessage());
        }
        if (result.errorMessage() != null && result.acceptedVariants().isEmpty() && result.rejectedVariants().isEmpty()) {
            throw new IllegalArgumentException(result.errorMessage());
        }

        return new AiParaphrasePreview(
                examId,
                source.getId(),
                source.getContent(),
                source.getJlptLevel() != null ? source.getJlptLevel() : exam.getJlptLevel(),
                source.getSkillType(),
                sectionOf(source.getSkillType()),
                result.acceptedVariants(),
                result.rejectedVariants()
        );
    }

    /** Lưu các biến thể AI đã được Manager duyệt vào bảng questions và gắn vào đề thi. */
    @Transactional
    @CacheEvict(value = "exams", allEntries = true)
    public int confirmAiParaphrase(long examId, AiParaphrasePreview preview, List<Integer> selectedIndices) {
        return confirmAiParaphrase(examId, preview, selectedIndices, false);
    }

    /** Lưu các biến thể AI đã được Manager duyệt, hỗ trợ tùy chọn thay thế câu gốc trong đề. */
    @Transactional
    @CacheEvict(value = "exams", allEntries = true)
    public int confirmAiParaphrase(long examId, AiParaphrasePreview preview, List<Integer> selectedIndices, boolean replaceSource) {
        if (preview == null || selectedIndices == null || selectedIndices.isEmpty()) {
            throw new IllegalArgumentException("Hãy chọn ít nhất 1 biến thể câu hỏi để thêm vào đề.");
        }
        Exam exam = findById(examId);
        requireDraft(exam);

        String targetSection = preview.targetSection() != null ? preview.targetSection() : JlptExamStructure.LANGUAGE;
        ExamQuestionId oldLinkId = new ExamQuestionId(examId, preview.sourceQuestionId());
        boolean willRemoveOld = replaceSource && examQuestionRepository.existsById(oldLinkId);
        int insertOrder = examQuestionRepository.maxOrderIndex(examId, targetSection);
        if (willRemoveOld) {
            var oldLinkOpt = examQuestionRepository.findById(oldLinkId);
            if (oldLinkOpt.isPresent()) {
                insertOrder = oldLinkOpt.get().getOrderIndex() != null ? oldLinkOpt.get().getOrderIndex() - 1 : insertOrder;
            }
        }

        long linked = examQuestionRepository.countByExamIdAndSection(examId, targetSection) - (willRemoveOld ? 1 : 0);
        int required = requiredQuestions(exam, targetSection);
        if (linked + selectedIndices.size() > required) {
            throw new IllegalArgumentException("Số câu được chọn vượt quá giới hạn phần "
                    + JlptExamStructure.SECTION_LABELS.getOrDefault(targetSection, targetSection)
                    + " (" + linked + "/" + required + ").");
        }

        if (willRemoveOld) {
            examQuestionRepository.deleteById(oldLinkId);
            entityManager.flush();
        }

        int order = insertOrder;
        List<ExamQuestion> links = new ArrayList<>();
        int savedCount = 0;

        for (Integer idx : selectedIndices) {
            if (idx == null || idx < 0 || idx >= preview.acceptedVariants().size()) {
                continue;
            }
            GeneratedVariant v = preview.acceptedVariants().get(idx);
            Question saved = buildAndSaveParaphrasedQuestion(
                    v, preview.sourceQuestionId(), preview.jlptLevel(), preview.skillType());
            if (saved == null) {
                continue;
            }
            links.add(ExamQuestion.builder()
                    .id(new ExamQuestionId(examId, saved.getId()))
                    .exam(exam)
                    .question(saved)
                    .section(targetSection)
                    .orderIndex(++order)
                    .points(1)
                    .build());
            savedCount++;
        }

        if (!links.isEmpty()) {
            saveLinks(links);
        }
        return savedCount;
    }

    /** Mức 2: Xem trước Paraphrase hàng loạt các câu trắc nghiệm đã chọn trong đề thi (để nhân bản hoặc làm mới đề). */
    public AiParaphraseBatchPreview previewBatchAiParaphrase(long examId, List<Long> sourceQuestionIds,
                                                             String newExamTitle, boolean cloneToNewExam) {
        if (aiQuestionGeneratorClient == null) {
            throw new IllegalArgumentException("AI Question Generator chưa được cấu hình.");
        }
        if (sourceQuestionIds == null || sourceQuestionIds.isEmpty()) {
            throw new IllegalArgumentException("Hãy chọn ít nhất 1 câu trắc nghiệm trong đề để Paraphrase.");
        }
        Exam exam = findById(examId);
        if (!cloneToNewExam) {
            requireDraft(exam);
        }

        List<ExamQuestion> examLinks = examQuestionRepository.findByExamIdWithQuestion(examId);
        Map<Long, ExamQuestion> linkByQid = new LinkedHashMap<>();
        for (ExamQuestion eq : examLinks) {
            linkByQid.put(eq.getId().getQuestionId(), eq);
        }

        List<Question> sources = new ArrayList<>();
        for (Long qid : sourceQuestionIds) {
            if (qid == null) continue;
            ExamQuestion link = linkByQid.get(qid);
            if (link == null || link.getQuestion() == null) continue;
            Question q = link.getQuestion();
            if (!"PASSAGE".equalsIgnoreCase(q.getQuestionType())
                    && !QuestionOptionsCodec.parse(q.getId(), q.getOptions(), q.getAnswerKey()).isEmpty()) {
                sources.add(q);
            }
        }
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("Không có câu trắc nghiệm (MULTI_CHOICE) hợp lệ được chọn.");
        }

        Map<Long, AiParaphraseResult> batchResults = aiQuestionGeneratorClient.paraphraseQuestionBatch(sources, 2, true, 1);
        List<BatchParaphraseItem> items = new ArrayList<>();
        for (Question src : sources) {
            ExamQuestion link = linkByQid.get(src.getId());
            String section = link != null && link.getSection() != null ? link.getSection() : sectionOf(src.getSkillType());
            AiParaphraseResult res = batchResults.get(src.getId());
            GeneratedVariant best = null;
            String err = null;
            if (res == null || !res.aiReachable()) {
                err = res != null && res.errorMessage() != null ? res.errorMessage() : "Không kết nối được Gemini API.";
            } else if (res.acceptedVariants() != null && !res.acceptedVariants().isEmpty()) {
                best = res.acceptedVariants().get(0);
            } else {
                err = "AI không sinh được biến thể hợp lệ.";
            }
            items.add(new BatchParaphraseItem(
                    src.getId(),
                    src.getContent(),
                    section,
                    src.getJlptLevel() != null ? src.getJlptLevel() : exam.getJlptLevel(),
                    src.getSkillType(),
                    best,
                    err
            ));
        }

        String resolvedTitle = (newExamTitle != null && !newExamTitle.isBlank())
                ? newExamTitle.trim()
                : exam.getExamTitle() + " (Phiên bản mới)";

        return new AiParaphraseBatchPreview(examId, exam.getExamTitle(), resolvedTitle, cloneToNewExam, items);
    }

    /** Mức 2: Xác nhận nhân bản đề mới hoặc thay thế trực tiếp các câu đã duyệt trong đề hiện tại. */
    @Transactional
    @CacheEvict(value = "exams", allEntries = true)
    public long confirmBatchAiParaphrase(long examId, AiParaphraseBatchPreview preview, List<Long> approvedSourceIds) {
        if (preview == null || approvedSourceIds == null || approvedSourceIds.isEmpty()) {
            throw new IllegalArgumentException("Hãy chọn ít nhất 1 biến thể để xác nhận.");
        }
        Exam sourceExam = findById(examId);
        if (!preview.cloneToNewExam()) {
            requireDraft(sourceExam);
        }

        Set<Long> approvedSet = new HashSet<>(approvedSourceIds);
        Map<Long, BatchParaphraseItem> itemMap = new LinkedHashMap<>();
        for (BatchParaphraseItem item : preview.items()) {
            if (approvedSet.contains(item.sourceQuestionId()) && item.bestVariant() != null) {
                itemMap.put(item.sourceQuestionId(), item);
            }
        }
        if (itemMap.isEmpty()) {
            throw new IllegalArgumentException("Không có biến thể hợp lệ nào được chọn.");
        }

        List<ExamQuestion> existingLinks = examQuestionRepository.findByExamIdWithQuestion(examId);

        if (preview.cloneToNewExam()) {
            Exam cloned = new Exam(
                    null,
                    preview.newExamTitle(),
                    sourceExam.getExamType(),
                    sourceExam.getJlptLevel(),
                    sourceExam.getDurationMinutes(),
                    sourceExam.getTotalQuestions(),
                    sourceExam.getPassingScore(),
                    "DRAFT",
                    sourceExam.getDescription()
            );
            cloned.setTotalPoints(sourceExam.getTotalPoints());
            cloned.setLanguageQuestions(sourceExam.getLanguageQuestions());
            cloned.setReadingQuestions(sourceExam.getReadingQuestions());
            cloned.setListeningQuestions(sourceExam.getListeningQuestions());
            Exam savedExam = examRepository.save(cloned);

            List<ExamQuestion> newLinks = new ArrayList<>();
            for (ExamQuestion eq : existingLinks) {
                Long oldQid = eq.getId().getQuestionId();
                BatchParaphraseItem rep = itemMap.get(oldQid);
                Question targetQ = eq.getQuestion();
                if (rep != null) {
                    Question created = buildAndSaveParaphrasedQuestion(
                            rep.bestVariant(), oldQid, rep.jlptLevel(), rep.skillType());
                    if (created != null) {
                        targetQ = created;
                    }
                }
                newLinks.add(ExamQuestion.builder()
                        .id(new ExamQuestionId(savedExam.getExamId(), targetQ.getId()))
                        .exam(savedExam)
                        .question(targetQ)
                        .section(eq.getSection())
                        .orderIndex(eq.getOrderIndex())
                        .points(eq.getPoints())
                        .build());
            }
            saveLinks(newLinks);
            return savedExam.getExamId();
        } else {
            List<ExamQuestion> replacementLinks = new ArrayList<>();
            for (ExamQuestion eq : existingLinks) {
                Long oldQid = eq.getId().getQuestionId();
                BatchParaphraseItem rep = itemMap.get(oldQid);
                if (rep == null) continue;
                Question created = buildAndSaveParaphrasedQuestion(
                        rep.bestVariant(), oldQid, rep.jlptLevel(), rep.skillType());
                if (created == null) continue;
                examQuestionRepository.deleteById(eq.getId());
                replacementLinks.add(ExamQuestion.builder()
                        .id(new ExamQuestionId(examId, created.getId()))
                        .exam(sourceExam)
                        .question(created)
                        .section(eq.getSection())
                        .orderIndex(eq.getOrderIndex())
                        .points(eq.getPoints())
                        .build());
            }
            entityManager.flush();
            if (!replacementLinks.isEmpty()) {
                saveLinks(replacementLinks);
            }
            return examId;
        }
    }

    private Question buildAndSaveParaphrasedQuestion(GeneratedVariant v, long sourceQuestionId,
                                                     String jlptLevel, String skillType) {
        if (v == null || v.content() == null || v.content().isBlank() || v.options() == null || v.options().size() < 2) {
            return null;
        }
        List<QuestionOptionsCodec.OptionInput> optionInputs = new ArrayList<>();
        String correctKey = "A";
        for (int i = 0; i < v.options().size(); i++) {
            String key = String.valueOf((char) ('A' + i));
            String text = v.options().get(i);
            optionInputs.add(new QuestionOptionsCodec.OptionInput(key, text));
            if (v.correctAnswer() != null && v.correctAnswer().trim().equalsIgnoreCase(text.trim())) {
                correctKey = key;
            }
        }
        Question newQ = Question.builder()
                .content(v.content().trim())
                .questionType("MULTI_CHOICE")
                .jlptLevel(jlptLevel)
                .skillType(skillType)
                .category(skillType)
                .explanation(v.explanation() != null && !v.explanation().isBlank()
                        ? v.explanation().trim()
                        : "Sinh từ câu #" + sourceQuestionId)
                .options(QuestionOptionsCodec.toOptionsJson(optionInputs))
                .answerKey(QuestionOptionsCodec.toAnswerKeyJson(List.of(correctKey)))
                .status("ACTIVE")
                .build();
        return questionRepository.save(newQ);
    }

    public boolean isQuestionInExam(long examId, long questionId) {
        return examQuestionRepository.existsById(new ExamQuestionId(examId, questionId));
    }

    /** Lưu kết quả preview đã xác nhận. */
    @Transactional
    @CacheEvict(value = "exams", allEntries = true)
    public int confirmGenerate(long examId, GeneratePreview preview) {
        Exam exam = findById(examId);
        requireDraft(exam);
        // The preview lives in the session; questions may have been linked by hand or archived since it was made.
        Map<Long, Question> bank = loadBank(examId, exam.getJlptLevel());
        Map<String, List<Long>> idMap = preview.toIdMap();
        Map<String, Long> counts = linkedCounts(examId);
        for (Map.Entry<String, List<Long>> entry : idMap.entrySet()) {
            long linked = counts.getOrDefault(entry.getKey(), 0L);
            if (linked + entry.getValue().size() > requiredQuestions(exam, entry.getKey())
                    || !bank.keySet().containsAll(entry.getValue())) {
                throw new IllegalArgumentException(STALE_PREVIEW);
            }
        }

        idMap.forEach((section, ids) -> {
            if (ids.isEmpty()) return;
            int order = examQuestionRepository.maxOrderIndex(examId, section);
            List<ExamQuestion> links = new ArrayList<>();
            for (Long id : ids) {
                links.add(ExamQuestion.builder()
                        .id(new ExamQuestionId(examId, id))
                        .exam(exam)
                        .question(bank.get(id))
                        .section(section)
                        .orderIndex(++order)
                        .points(1)
                        .build());
            }
            saveLinks(links);
        });
        return preview.totalAdded();
    }

    private void saveLinks(List<ExamQuestion> links) {
        entityManager.unwrap(Session.class).setJdbcBatchSize(INSERT_BATCH_SIZE);
        examQuestionRepository.saveAll(links);
    }

    private static final String STALE_PREVIEW =
            "Kết quả xem trước đã cũ vì câu hỏi trong đề hoặc ngân hàng vừa thay đổi. Hãy bấm Tự động chọn câu để chọn lại.";

    static String idList(List<Long> ids) {
        return String.join(", ", ids.stream().map(id -> "#" + id).toList());
    }

    private static void requireDraft(Exam exam) {
        if (!ExamStatusEnum.DRAFT.name().equals(exam.getStatus())) {
            throw new IllegalArgumentException("Chỉ tự động chọn câu cho đề thi ở trạng thái DRAFT.");
        }
    }

    private Map<Long, Question> loadBank(long examId, String level) {
        Map<Long, Question> bank = new HashMap<>();
        for (Question q : questionRepository.findAvailableForExam(examId, level, "")) {
            bank.put(q.getId(), q);
        }
        return bank;
    }

    private Map<String, Map<String, List<Long>>> buildUnits(Map<Long, Question> bank) {
        Map<String, Map<String, List<Long>>> unitsBySection = new LinkedHashMap<>();
        for (Question q : bank.values()) {
            String unitKey = q.getParentId() != null ? "p" + q.getParentId() : "q" + q.getId();
            unitsBySection.computeIfAbsent(sectionOf(q.getSkillType()), k -> new LinkedHashMap<>())
                    .computeIfAbsent(unitKey, k -> new ArrayList<>()).add(q.getId());
        }
        return unitsBySection;
    }

    private List<Long> pickSection(Exam exam, String section,
                                    Map<String, Map<String, List<Long>>> unitsBySection,
                                    Map<Long, Question> bank, long linked) {
        String level = exam.getJlptLevel();
        String label = SECTION_LABELS.get(section);
        int required = requiredQuestions(exam, section);
        if (linked > required) {
            throw new IllegalArgumentException("Phần " + label + " đã gán " + linked + " câu, vượt số câu đã cấu hình ("
                    + required + " câu). Hãy gỡ bớt trước.");
        }
        int missing = (int) (required - linked);
        if (missing == 0) return List.of();
        List<List<Long>> units = unitsBySection.getOrDefault(section, Map.of()).values().stream()
                .map(unit -> unit.stream().sorted().toList()).toList();
        int available = units.stream().mapToInt(List::size).sum();
        if (available < missing) {
            throw new IllegalArgumentException("Phần " + label + " cần thêm " + missing + " câu cấp " + level
                    + " nhưng ngân hàng chỉ còn " + available + " câu ACTIVE phù hợp.");
        }
        return QuestionPicker.pickBalanced(groupBySkill(units, bank), missing, random)
                .orElseThrow(() -> new IllegalArgumentException("Phần " + label + " không ghép được đúng " + missing
                        + " câu vì số câu con của các bài đọc/nghe không khớp. Hãy chọn tay hoặc bổ sung câu đơn lẻ."));
    }

    private static GeneratePreview.PreviewQuestion toPreviewQuestion(Question q) {
        return new GeneratePreview.PreviewQuestion(q.getId(), q.getContent(), q.getQuestionType(), q.getJlptLevel(), q.getSkillType());
    }

    /** Nhóm unit theo skill_type, thứ tự giống đề JLPT: Hán tự → Từ vựng → Ngữ pháp → còn lại. */
    private static Map<String, List<List<Long>>> groupBySkill(List<List<Long>> units, Map<Long, Question> bank) {
        Map<String, List<List<Long>>> groups = new TreeMap<>(Comparator.comparingInt(ManagerExamService::skillRank)
                .thenComparing(Comparator.naturalOrder()));
        for (List<Long> unit : units) {
            String skill = Objects.requireNonNullElse(bank.get(unit.get(0)).getSkillType(), "");
            groups.computeIfAbsent(skill, k -> new ArrayList<>()).add(unit);
        }
        return groups;
    }

    private static int skillRank(String skill) {
        int rank = LANGUAGE_SKILL_ORDER.indexOf(skill);
        return rank < 0 ? LANGUAGE_SKILL_ORDER.size() : rank;
    }

    @Transactional
    public int importQuestions(long examId, MultipartFile file) {
        return importQuestions(examId, file, List.of());
    }

    @Transactional
    public int importQuestions(long examId, MultipartFile file, List<MultipartFile> audioFiles) {
        Exam exam = editableContent(examId);
        String filename = file.getOriginalFilename();
        if (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            var archive = ExamImportArchive.read(file);
            file = archive.workbook();
            audioFiles = archive.audioFiles();
        }
        Map<String, MultipartFile> audioByName = new HashMap<>();
        if (audioFiles != null) {
            for (MultipartFile audio : audioFiles) {
                if (audio == null || audio.isEmpty()) continue;
                String name = audio.getOriginalFilename();
                if (name == null || name.isBlank() || name.contains("/") || name.contains("\\")) {
                    throw new QuestionImportException(List.of("Tên file audio không hợp lệ."));
                }
                if (audioByName.putIfAbsent(name.toLowerCase(Locale.ROOT), audio) != null) {
                    throw new QuestionImportException(List.of("Tên file audio bị trùng: " + name));
                }
            }
        }
        Map<String, String> uploadedUrls = new HashMap<>();
        UnaryOperator<String> audioUrlResolver = audioByName.isEmpty() ? UnaryOperator.identity() : source -> {
            String name = source.substring(Math.max(source.lastIndexOf('/'), source.lastIndexOf('\\')) + 1);
            String key = name.toLowerCase(Locale.ROOT);
            MultipartFile audio = audioByName.get(key);
            if (audio == null) {
                throw new IllegalArgumentException("Thiếu file audio '" + name + "' trong danh sách upload.");
            }
            return uploadedUrls.computeIfAbsent(key, ignored -> audioDatabaseService.store(audio));
        };
        List<QuestionImportService.ImportedRow> rows =
                questionImportService.importExamFile(file, exam.getJlptLevel(), audioUrlResolver);
        if (uploadedUrls.size() != audioByName.size()) {
            List<String> unused = audioByName.keySet().stream().filter(name -> !uploadedUrls.containsKey(name)).toList();
            throw new QuestionImportException(List.of("File audio không được tham chiếu trong Excel: " + String.join(", ", unused)));
        }
        List<String> errors = new ArrayList<>();
        Map<String, List<Long>> bySection = new LinkedHashMap<>();
        for (QuestionImportService.ImportedRow row : rows) {
            Question question = row.question();
            if ("PASSAGE".equals(question.getQuestionType())) continue;
            String section = row.values().getOrDefault("section", "").trim().toUpperCase(Locale.ROOT);
            if (section.isEmpty()) section = sectionOf(question.getSkillType());
            if (!SECTIONS.contains(section)) {
                errors.add("Dòng " + row.rowNumber() + ": section '" + section + "' không hợp lệ (LANGUAGE, READING, LISTENING).");
                continue;
            }
            bySection.computeIfAbsent(section, k -> new ArrayList<>()).add(question.getId());
        }
        if (!errors.isEmpty()) throw new QuestionImportException(errors);
        if (bySection.isEmpty()) throw new QuestionImportException(List.of("File không có câu hỏi trắc nghiệm nào để gắn vào đề thi."));

        Map<String, Long> counts = linkedCounts(examId);
        for (String section : SECTIONS) {
            long linked = counts.getOrDefault(section, 0L);
            int required = requiredQuestions(exam, section);
            int adding = bySection.getOrDefault(section, List.of()).size();
            if (linked + adding > required) {
                errors.add(quotaMessage(section, required, linked, adding));
            } else if (linked + adding < required) {
                errors.add("Phần " + SECTION_LABELS.get(section) + " cần " + required + " câu, đã gắn " + linked
                        + ", file có " + adding + " câu. Hãy bổ sung " + (required - linked - adding) + " câu.");
            }
        }
        if (!errors.isEmpty()) throw new QuestionImportException(errors);

        int linkedCount = 0;
        for (Map.Entry<String, List<Long>> entry : bySection.entrySet()) {
            ExamQuestionForm form = new ExamQuestionForm();
            form.setQuestionIds(entry.getValue());
            form.setSection(entry.getKey());
            addQuestionsToExam(exam, form, counts);
            linkedCount += entry.getValue().size();
        }
        return linkedCount;
    }

    public byte[] importTemplate() {
        return questionImportService.buildTemplate(true);
    }

    @Transactional
    @CacheEvict(value = "exams", allEntries = true)
    public void removeQuestionFromExam(long examId, long questionId) {
        ExamQuestionId eqId = new ExamQuestionId(examId, questionId);
        if (!examQuestionRepository.existsById(eqId)) {
            throw new IllegalArgumentException("Câu hỏi này không nằm trong đề thi.");
        }
        String status = findById(examId).getStatus();
        if (ExamStatusEnum.isPublished(status)) {
            throw new IllegalArgumentException("Không thể gỡ câu hỏi khỏi đề thi đang " + status + ". Hãy chuyển đề về DRAFT trước.");
        }
        examQuestionRepository.deleteById(eqId);
    }

    // ── Private helpers ──

    private List<Long> validateListeningAndFindInactive(long examId) {
        List<Long> inactive = new ArrayList<>();
        List<Long> missingAudio = new ArrayList<>();
        for (var question : examQuestionRepository.findPublicationChecks(examId)) {
            if (!"ACTIVE".equals(question.getStatus())) {
                inactive.add(question.getId());
            } else if (!QuestionAudioUrl.isValid(question.getAudioUrl())) {
                missingAudio.add(question.getId());
            }
        }
        if (inactive.isEmpty() && !missingAudio.isEmpty()) {
            throw new IllegalArgumentException("Không thể xuất bản đề #" + examId
                    + ". Các câu nghe thiếu audio hoặc có đường dẫn không hợp lệ: " + idList(missingAudio)
                    + ". Hãy bổ sung file nghe trước khi xuất bản.");
        }
        return inactive;
    }

    private void validatePublishReady(Long examId, ManagerExamForm form) {
        String status = form.getStatus();
        if (!ExamStatusEnum.isPublished(status)) return;
        if (examId == null) {
            throw new IllegalArgumentException("Không thể tạo đề thi với trạng thái " + status + ". Hãy tạo ở trạng thái DRAFT trước, gắn câu hỏi, rồi chuyển trạng thái.");
        }
        List<String> mismatched = new ArrayList<>();
        Map<String, Long> counts = linkedCounts(examId);
        for (String section : SECTIONS) {
            long linked = counts.getOrDefault(section, 0L);
            int required = formQuestions(form, section);
            if (linked != required) {
                mismatched.add(SECTION_LABELS.get(section) + " " + linked + "/" + required);
            }
        }
        if (!mismatched.isEmpty()) {
            throw new IllegalArgumentException("Không thể chuyển sang " + status + ": số câu đã gán chưa khớp cấu trúc đề ("
                    + String.join(", ", mismatched) + "). Hãy gắn đủ câu hoặc chỉnh lại số câu từng phần.");
        }
        // A question used only by DRAFT exams may be archived, so re-check before learners can see the exam.
        List<Long> inactive = validateListeningAndFindInactive(examId);
        if (!inactive.isEmpty()) {
            throw new IllegalArgumentException("Không thể chuyển sang " + status + ": đề còn câu hỏi không ở trạng thái ACTIVE ("
                    + idList(inactive) + "). Hãy gỡ các câu này khỏi đề hoặc kích hoạt lại trước.");
        }
    }

    private static final int SECTION_FLEX = 5;

    private void validateSectionCounts(ManagerExamForm form) {
        JlptExamStructure jlpt = JlptExamStructure.of(form.getJlptLevel());
        for (String section : SECTIONS) {
            Integer count = formCount(form, section);
            if (count == null || count < 0) {
                throw new IllegalArgumentException("Số câu phần " + SECTION_LABELS.get(section) + " không hợp lệ.");
            }
            int defaultCount = jlpt.questions(section);
            int min = Math.max(0, defaultCount - SECTION_FLEX);
            int max = defaultCount + SECTION_FLEX;
            if (count < min || count > max) {
                throw new IllegalArgumentException("Số câu phần " + SECTION_LABELS.get(section)
                        + " phải từ " + min + " đến " + max + " câu (mặc định " + defaultCount + " ± " + SECTION_FLEX + ").");
            }
        }
        if (totalQuestions(form) == 0) {
            throw new IllegalArgumentException("Đề thi phải có ít nhất 1 câu hỏi.");
        }
    }

    private void validateUniqueTitle(ManagerExamForm form, Exam current) {
        String title = clean(form.getExamTitle());
        if (current != null && title.equalsIgnoreCase(clean(current.getExamTitle()))
                && form.getJlptLevel().equalsIgnoreCase(current.getJlptLevel())
                && form.getExamType().equalsIgnoreCase(current.getExamType())) return;

        boolean duplicate = examRepository.findByExamTypeIgnoreCaseAndJlptLevelIgnoreCase(
                        form.getExamType(), form.getJlptLevel()).stream()
                .filter(other -> current == null || !Objects.equals(current.getExamId(), other.getExamId()))
                .anyMatch(other -> title.equalsIgnoreCase(clean(other.getExamTitle())));
        if (duplicate) {
            throw new IllegalArgumentException("Tên đề thi trùng với một đề cùng cấp độ và loại đề. Hãy chọn tên khác.");
        }
    }

    private void validateDomainValues(ManagerExamForm form) {
        if (form.getExamType() == null || Arrays.stream(ExamTypeEnum.values()).map(Enum::name).noneMatch(form.getExamType()::equals)) {
            throw new IllegalArgumentException("Loại đề thi không hợp lệ.");
        }
        if (form.getJlptLevel() == null || !JLPT_LEVELS.contains(form.getJlptLevel())) {
            throw new IllegalArgumentException("Cấp độ JLPT không hợp lệ.");
        }
        if (form.getStatus() == null || !WRITABLE_STATUSES.contains(form.getStatus())) {
            throw new IllegalArgumentException("Trạng thái đề thi không hợp lệ.");
        }
    }

    private static String quotaMessage(String section, int required, long linked, int adding) {
        long remaining = Math.max(0, required - linked);
        return "Phần " + SECTION_LABELS.get(section) + " chỉ cần " + required + " câu, đã gán " + linked
                + " nên chỉ thêm được " + remaining + " câu nữa (đang thêm " + adding
                + "). Hãy bớt câu hoặc tăng số câu phần này trong cấu hình đề.";
    }

    /** Đề cũ chưa lưu số câu theo phần thì dùng mặc định của cấp độ. */
    private static int requiredQuestions(Exam exam, String section) {
        Integer value = switch (section) {
            case READING -> exam.getReadingQuestions();
            case LISTENING -> exam.getListeningQuestions();
            default -> exam.getLanguageQuestions();
        };
        return value != null ? value : JlptExamStructure.of(exam.getJlptLevel()).questions(section);
    }

    private static Integer formCount(ManagerExamForm form, String section) {
        return switch (section) {
            case READING -> form.getReadingQuestions();
            case LISTENING -> form.getListeningQuestions();
            default -> form.getLanguageQuestions();
        };
    }

    /** Only called after validateSectionCounts, so the count is never null. */
    private static int formQuestions(ManagerExamForm form, String section) {
        return formCount(form, section);
    }

    private static int totalQuestions(ManagerExamForm form) {
        return SECTIONS.stream().mapToInt(section -> formQuestions(form, section)).sum();
    }

    private static void applySectionCounts(Exam exam, ManagerExamForm form) {
        exam.setLanguageQuestions(form.getLanguageQuestions());
        exam.setReadingQuestions(form.getReadingQuestions());
        exam.setListeningQuestions(form.getListeningQuestions());
    }

    private static String sectionOf(String skillType) {
        if (READING.equals(skillType)) return READING;
        if (LISTENING.equals(skillType)) return LISTENING;
        return JlptExamStructure.LANGUAGE;
    }

    /** Loại đề gắn với khóa học (giữa kỳ, cuối kỳ). */
    private static boolean isCourseExamType(String examType) {
        return "MIDTERM".equalsIgnoreCase(examType) || "FINAL".equalsIgnoreCase(examType);
    }

    private String norm(String v) { return v == null ? "" : v.trim(); }
    private String clean(String v) { return v == null ? "" : v.trim(); }
    private String optional(String v) { return v == null || v.isBlank() ? null : v.trim(); }

    public record ManagerExamOptions(List<String> examTypes, List<String> jlptLevels, List<String> statuses) {
        public String statusLabel(String status) {
            return ExamStatusEnum.label(status);
        }
    }

    public static String lockedEditMessage(String status) {
        return "PUBLISHED".equals(status)
                ? "Đề thi đã được công bố nên không thể lưu thay đổi."
                : "Đề thi đang hoạt động nên không thể lưu thay đổi.";
    }
}
