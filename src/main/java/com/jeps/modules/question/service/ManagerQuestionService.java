package com.jeps.modules.question.service;

import com.jeps.common.constants.*;
import com.jeps.modules.question.dto.ManagerQuestionForm;
import com.jeps.modules.question.dto.QuestionListRow;
import com.jeps.modules.question.dto.QuestionUsageStats;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.*;

@Service
public class ManagerQuestionService {

    private final QuestionRepository questionRepository;
    private final QuestionOptionRepository questionOptionRepository;
    private final ObjectMapper objectMapper;

    public ManagerQuestionService(QuestionRepository questionRepository,
                                  QuestionOptionRepository questionOptionRepository,
                                  ObjectMapper objectMapper) {
        this.questionRepository = questionRepository;
        this.questionOptionRepository = questionOptionRepository;
        this.objectMapper = objectMapper;
    }

    public static final int PAGE_SIZE = 20;

    @Transactional(readOnly = true)
    public List<Long> searchAllIds(String search, String questionType,
                                   String jlptLevel, String skillType, String status) {
        return questionRepository.searchIdsForManager(
                norm(search), norm(questionType),
                norm(jlptLevel), norm(skillType), norm(status));
    }

    @Transactional(readOnly = true)
    public Page<QuestionListRow> search(String search, String questionType,
                                        String jlptLevel, String skillType, String status, int page) {
        Page<Question> questions = questionRepository.searchForManager(
                norm(search), norm(questionType),
                norm(jlptLevel), norm(skillType), norm(status),
                PageRequest.of(Math.max(page, 0), PAGE_SIZE));
        if (questions.isEmpty()) return new PageImpl<>(List.of(), questions.getPageable(), questions.getTotalElements());

        List<Long> ids = questions.stream().map(Question::getId).toList();
        Map<Long, Long> examCounts = toBatchMap(questionRepository.batchCountExamUsages(ids));
        Map<Long, Long> quizCounts = toBatchMap(questionRepository.batchCountQuizUsages(ids));
        Map<Long, Long> childCounts = toBatchMap(questionRepository.batchCountChildren(ids));

        return questions.map(q -> new QuestionListRow(
                q.getId(), q.getContent(), q.getQuestionType(),
                q.getJlptLevel(), q.getSkillType(), q.getStatus(),
                examCounts.getOrDefault(q.getId(), 0L),
                quizCounts.getOrDefault(q.getId(), 0L),
                childCounts.getOrDefault(q.getId(), 0L),
                q.getOptions(), q.getAnswerKey()));
    }

    @Transactional(readOnly = true)
    public Question findById(long id) {
        return questionRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy câu hỏi."));
    }

    @Transactional(readOnly = true)
    public List<Question> findChildren(long parentId) {
        return questionRepository.findByParentIdOrderById(parentId);
    }

    @Transactional(readOnly = true)
    public long count() {
        return questionRepository.countTopLevel();
    }

    @Transactional
    public Question create(ManagerQuestionForm form) {
        validateDomain(form, null, null);
        validateBankKey(form, null);
        Question saved = saveNew(form);
        if (!"PASSAGE".equals(saved.getQuestionType())) {
            questionOptionRepository.saveAll(buildOptions(saved, form, Map.of()));
        }
        return saved;
    }

    // Import owns the transaction and writes the options together after row validation.
    public Question createImported(ManagerQuestionForm form, Question parent, List<QuestionOption> pendingOptions) {
        validateDomain(form, parent, null);
        Question saved = saveNew(form);
        if (!"PASSAGE".equals(saved.getQuestionType())) {
            pendingOptions.addAll(buildOptions(saved, form, Map.of()));
        }
        return saved;
    }

    record BankKey(String content, String type, String level, String skill, Long parentId) {
        BankKey {
            content = Objects.toString(content, "").trim().toLowerCase(Locale.ROOT);
            level = Objects.toString(level, "").trim();
            skill = Objects.toString(skill, "").trim();
        }

        static BankKey of(ManagerQuestionForm form) {
            return new BankKey(form.getContent(), form.getQuestionType(), form.getJlptLevel(),
                    form.getSkillType(), form.getParentId());
        }

        static BankKey of(QuestionRepository.ImportedKey key) {
            return new BankKey(key.getContent(), key.getQuestionType(), key.getJlptLevel(),
                    key.getSkillType(), key.getParentId());
        }
    }

    private void validateBankKey(ManagerQuestionForm form, Question current) {
        BankKey key = BankKey.of(form);
        if (key.content().isEmpty()) return;
        if (current != null && key.equals(new BankKey(current.getContent(), current.getQuestionType(),
                current.getJlptLevel(), current.getSkillType(), current.getParentId()))) return;
        for (var candidate : questionRepository.findImportedKeys(Set.of(key.content()))) {
            if (current != null && Objects.equals(current.getId(), candidate.getId())) continue;
            if (key.equals(BankKey.of(candidate))) {
                throw new IllegalArgumentException("Câu hỏi trùng với câu hỏi trong ngân hàng.");
            }
        }
    }

    private Question saveNew(ManagerQuestionForm form) {
        if ("PASSAGE".equals(form.getQuestionType()) && "ACTIVE".equals(form.getStatus())) {
            throw new IllegalArgumentException("Bài đọc/nghe phải có ít nhất một câu hỏi con trước khi chuyển sang ACTIVE.");
        }
        Question question = new Question();
        applyForm(question, form);
        return questionRepository.save(question);
    }

    @Transactional
    public Question update(long id, ManagerQuestionForm form) {
        Question question = findById(id);
        validateDomain(form, null, question);
        validatePlacementUnchanged(question, form);
        validateBankKey(form, question);
        if ("PASSAGE".equals(question.getQuestionType())
                && ("ACTIVE".equals(form.getStatus()) || !question.getStatus().equals(form.getStatus()))) {
            cascadeStatusToChildren(id, form.getStatus());
        }
        String oldAudio = question.getAudioUrl();
        applyForm(question, form);
        Question saved = questionRepository.save(question);
        syncQuestionOptions(saved, form);
        if ("PASSAGE".equals(saved.getQuestionType()) && !isBlank(saved.getAudioUrl())
                && !saved.getAudioUrl().equals(oldAudio)) {
            questionRepository.copyAudioToChildren(id, saved.getAudioUrl(), oldAudio);
        }
        return saved;
    }

    /** Exams place a question by its level and skill, so those cannot drift once it is linked to an exam. */
    private void validatePlacementUnchanged(Question question, ManagerQuestionForm form) {
        if (!Objects.equals(question.getQuestionType(), form.getQuestionType())) {
            throw new IllegalArgumentException("Không thể đổi loại câu hỏi sau khi đã tạo.");
        }
        if (!Objects.equals(question.getParentId(), form.getParentId())) {
            throw new IllegalArgumentException("Không thể đổi bài đọc/nghe cha của câu hỏi sau khi đã tạo.");
        }
        boolean levelChanged = !Objects.equals(question.getJlptLevel(), optional(form.getJlptLevel()));
        boolean sectionChanged = !examSection(question.getSkillType()).equals(examSection(optional(form.getSkillType())));
        if ((levelChanged || sectionChanged) && questionRepository.countExamUsages(question.getId()) > 0) {
            throw new IllegalArgumentException("Câu hỏi đang nằm trong đề thi nên không đổi được cấp độ hoặc phần thi "
                    + "(Ngôn ngữ/Đọc/Nghe). Hãy gỡ khỏi đề trước.");
        }
    }

    private static String examSection(String skillType) {
        if ("READING".equals(skillType) || "LISTENING".equals(skillType)) return skillType;
        return "LANGUAGE";
    }

    public record BulkUpdateResult(int updated, int skipped) {}

    @Transactional
    public BulkUpdateResult bulkUpdateStatus(List<Long> ids, String newStatus) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất một câu hỏi.");
        }
        if (Arrays.stream(QuestionStatusEnum.values()).noneMatch(v -> v.name().equals(newStatus))) {
            throw new IllegalArgumentException("Trạng thái không hợp lệ.");
        }
        int totalRequested = ids.size();

        if ("ACTIVE".equals(newStatus)) {
            Set<Long> excluded = new HashSet<>();
            excluded.addAll(questionRepository.findIdsWithIncompleteInfo(ids));
            excluded.addAll(questionRepository.findIdsWithMissingAnswers(ids));
            excluded.addAll(questionRepository.findPassageIdsWithoutChildren(ids));

            List<Long> childIds = questionRepository.findChildIdsByParentIds(ids);
            if (!childIds.isEmpty()) {
                List<Long> badChildIds = new ArrayList<>();
                badChildIds.addAll(questionRepository.findIdsWithIncompleteInfo(childIds));
                badChildIds.addAll(questionRepository.findIdsWithMissingAnswers(childIds));
                if (!badChildIds.isEmpty()) {
                    excluded.addAll(questionRepository.findParentIdsOfChildren(badChildIds));
                }
            }

            ids = ids.stream().filter(id -> !excluded.contains(id)).toList();
            if (ids.isEmpty()) {
                throw new IllegalArgumentException("Không có câu hỏi nào đủ điều kiện để chuyển sang ACTIVE (thiếu cấp độ JLPT, kỹ năng, đáp án, audio hoặc câu hỏi con).");
            }
        }

        if (!"ACTIVE".equals(newStatus)) {
            List<Long> allIdsToCheck = new ArrayList<>(ids);
            List<Long> childIds = questionRepository.findChildIdsByParentIds(ids);
            allIdsToCheck.addAll(childIds);

            List<Long> blockedByExam = questionRepository.findIdsUsedInActiveExams(allIdsToCheck);
            List<Long> blockedByQuiz = questionRepository.findIdsUsedInActiveQuizzes(allIdsToCheck);
            Set<Long> blocked = new HashSet<>(blockedByExam);
            blocked.addAll(blockedByQuiz);
            Set<Long> blockedParents = questionRepository.findParentIdsOfChildren(new ArrayList<>(blocked));
            blocked.addAll(blockedParents);
            ids = ids.stream().filter(id -> !blocked.contains(id)).toList();
            if (ids.isEmpty()) {
                throw new IllegalArgumentException("Không có câu hỏi nào đủ điều kiện chuyển sang " + newStatus
                        + ". Các câu đang được sử dụng trong đề thi/quiz đang hoạt động.");
            }
        }

        int updated = questionRepository.bulkSetStatus(ids, newStatus);
        questionRepository.bulkSetStatusByParentIds(ids, newStatus);
        int skipped = totalRequested - updated;
        return new BulkUpdateResult(updated, skipped);
    }

    @Transactional
    public void delete(long id) {
        Question question = findById(id);
        if (question.getParentId() != null) {
            Question parent = questionRepository.findById(question.getParentId()).orElse(null);
            if (parent != null && "ACTIVE".equals(parent.getStatus())
                    && questionRepository.findByParentIdOrderById(parent.getId()).size() == 1) {
                throw new IllegalArgumentException("Không thể xóa câu hỏi con cuối của bài đọc/nghe đang ACTIVE. Hãy chuyển bài cha sang DRAFT trước.");
            }
        }
        if (questionRepository.isUsedAnywhere(id)) {
            throw new IllegalArgumentException("Không thể xóa câu hỏi đang được sử dụng trong đề thi hoặc quiz. Hãy gỡ câu hỏi khỏi tất cả đề thi/quiz trước.");
        }
        List<Question> children = questionRepository.findByParentIdOrderById(id);
        if (!children.isEmpty()) {
            for (Question child : children) {
                if (questionRepository.isUsedAnywhere(child.getId())) {
                    throw new IllegalArgumentException("Không thể xóa: câu hỏi con #" + child.getId() + " đang được sử dụng trong đề thi hoặc quiz.");
                }
            }
            List<Long> childIds = children.stream().map(Question::getId).toList();
            questionOptionRepository.deleteByQuestionIdIn(childIds);
            questionRepository.deleteAll(children);
        }
        questionOptionRepository.deleteByQuestionId(id);
        questionRepository.delete(question);
        try {
            questionRepository.flush();
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            // exam_result_details keeps learner answers and blocks deleting the question (ON DELETE RESTRICT).
            throw new IllegalArgumentException("Câu hỏi đã có kết quả làm bài của học viên nên không thể xóa. "
                    + "Hãy chuyển câu hỏi sang ARCHIVED thay vì xóa.");
        }
    }

    @Transactional(readOnly = true)
    public QuestionUsageStats getUsageStats(long questionId) {
        return new QuestionUsageStats(
                questionRepository.countExamUsages(questionId),
                questionRepository.countQuizUsages(questionId),
                questionRepository.countActiveExamUsages(questionId),
                questionRepository.countActiveQuizUsages(questionId));
    }

    public ManagerQuestionForm toForm(Question question) {
        ManagerQuestionForm form = new ManagerQuestionForm();
        form.setId(question.getId());
        form.setQuestionType(question.getQuestionType());
        form.setContent(question.getContent());
        form.setAudioUrl(question.getAudioUrl());
        form.setExplanation(question.getExplanation());
        form.setJlptLevel(question.getJlptLevel());
        form.setSkillType(question.getSkillType());
        form.setStatus(question.getStatus());
        form.setParentId(question.getParentId());

        if (question.getOptions() != null) {
            List<Map<String, String>> opts = parseOptions(question.getOptions());
            for (Map<String, String> opt : opts) {
                switch (opt.getOrDefault("key", "")) {
                    case "A" -> form.setOptionA(opt.get("text"));
                    case "B" -> form.setOptionB(opt.get("text"));
                    case "C" -> form.setOptionC(opt.get("text"));
                    case "D" -> form.setOptionD(opt.get("text"));
                }
            }
        }
        if (question.getAnswerKey() != null) {
            form.setAnswerKeys(parseAnswerKey(question.getAnswerKey()));
        }
        return form;
    }

    public ManagerQuestionOptions options() {
        return new ManagerQuestionOptions(
                Arrays.stream(QuestionTypeEnum.values()).map(Enum::name).toList(),
                Arrays.stream(JlptLevelEnum.values()).map(Enum::name).toList(),
                SkillTypeEnum.questionSkillNames(),
                Arrays.stream(QuestionStatusEnum.values()).map(Enum::name).toList()
        );
    }

    private void applyForm(Question question, ManagerQuestionForm form) {
        question.setQuestionType(form.getQuestionType());
        question.setContent(clean(form.getContent()));
        question.setAudioUrl(optional(form.getAudioUrl()));
        question.setExplanation(optional(form.getExplanation()));
        question.setJlptLevel(optional(form.getJlptLevel()));
        question.setSkillType(optional(form.getSkillType()));
        question.setStatus(form.getStatus());
        question.setParentId(form.getParentId());

        if ("PASSAGE".equals(form.getQuestionType())) {
            question.setOptions(null);
            question.setAnswerKey(null);
        } else {
            question.setOptions(buildOptionsJson(form));
            question.setAnswerKey(buildAnswerKeyJson(form));
        }
    }

    private void cascadeStatusToChildren(long parentId, String newStatus) {
        List<Question> children = questionRepository.findByParentIdOrderById(parentId);
        if ("ACTIVE".equals(newStatus) && children.isEmpty()) {
            throw new IllegalArgumentException("Bài đọc/nghe phải có ít nhất một câu hỏi con trước khi chuyển sang ACTIVE.");
        }
        if ("ACTIVE".equals(newStatus)) {
            List<Long> childIds = children.stream().map(Question::getId).toList();
            Set<Long> incomplete = new TreeSet<>(questionRepository.findIdsWithIncompleteInfo(childIds));
            incomplete.addAll(questionRepository.findIdsWithMissingAnswers(childIds));
            if (!incomplete.isEmpty()) {
                throw new IllegalArgumentException("Câu hỏi con #" + incomplete.iterator().next()
                        + " chưa đủ cấp độ, kỹ năng hoặc đáp án nên không thể chuyển sang ACTIVE.");
            }
        }
        List<Question> changing = children.stream().filter(child -> !child.getStatus().equals(newStatus)).toList();
        if (!"ACTIVE".equals(newStatus) && !changing.isEmpty()) {
            List<Long> changingIds = changing.stream().map(Question::getId).toList();
            Set<Long> inActiveUse = new HashSet<>(questionRepository.findIdsUsedInActiveExams(changingIds));
            inActiveUse.addAll(questionRepository.findIdsUsedInActiveQuizzes(changingIds));
            changingIds.stream().filter(inActiveUse::contains).findFirst().ifPresent(id -> {
                throw new IllegalArgumentException("Câu hỏi con #" + id
                        + " đang được sử dụng trong đề thi/quiz đang hoạt động. Không thể chuyển sang " + newStatus + ".");
            });
        }
        changing.forEach(child -> child.setStatus(newStatus));
        if (!children.isEmpty()) {
            questionRepository.saveAll(children);
        }
    }

    private void validateStatusTransition(Question current, String newStatus) {
        if (!"ACTIVE".equals(newStatus) && !newStatus.equals(current.getStatus())) {
            long activeExams = questionRepository.countActiveExamUsages(current.getId());
            long activeQuizzes = questionRepository.countActiveQuizUsages(current.getId());
            if (activeExams > 0 || activeQuizzes > 0) {
                StringBuilder msg = new StringBuilder("Không thể chuyển sang " + newStatus + ": câu hỏi đang được sử dụng trong ");
                if (activeExams > 0) msg.append(activeExams).append(" đề thi đang hoạt động");
                if (activeExams > 0 && activeQuizzes > 0) msg.append(" và ");
                if (activeQuizzes > 0) msg.append(activeQuizzes).append(" quiz đang hoạt động");
                msg.append(". Hãy gỡ câu hỏi hoặc chuyển đề thi/quiz sang trạng thái khác trước.");
                throw new IllegalArgumentException(msg.toString());
            }
        }
    }

    private List<String> choices(ManagerQuestionForm form) {
        return Arrays.asList(optional(form.getOptionA()), optional(form.getOptionB()),
                optional(form.getOptionC()), optional(form.getOptionD()));
    }

    private List<String> trimmedKeys(ManagerQuestionForm form) {
        return form.getAnswerKeys() == null ? List.of() : form.getAnswerKeys().stream().map(this::optional).toList();
    }

    private void validateChoices(ManagerQuestionForm form, Question current) {
        List<String> values = choices(form);
        ManagerQuestionForm stored = current == null ? null : toForm(current);
        List<String> previous = stored == null ? List.of() : choices(stored);
        if (stored != null && (!previous.equals(values) || !trimmedKeys(stored).equals(trimmedKeys(form)))
                && (questionRepository.countActiveExamUsages(current.getId()) > 0
                    || questionRepository.countActiveQuizUsages(current.getId()) > 0)) {
            throw new IllegalArgumentException("Hãy chuyển đề thi hoặc quiz đang sử dụng câu hỏi về DRAFT trước khi đổi lựa chọn hoặc đáp án đúng.");
        }
        if (isBlank(form.getOptionA()) || isBlank(form.getOptionB())) {
            throw new IllegalArgumentException("Cần ít nhất đáp án A và B.");
        }
        Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < values.size(); i++) {
            if (values.get(i) == null) continue;
            String value = Normalizer.normalize(values.get(i), Normalizer.Form.NFKC)
                    .replaceAll("(?U)\\s+", " ").trim().toLowerCase(Locale.ROOT);
            if (value.isEmpty()) continue;
            Integer first = seen.putIfAbsent(value, i);
            if (first == null) continue;
            if (current != null && values.get(first).equals(previous.get(first))
                    && values.get(i).equals(previous.get(i))) continue;
            throw new IllegalArgumentException("Lựa chọn " + (char) ('A' + first) + " và " + (char) ('A' + i)
                    + " trùng nội dung.");
        }
    }

    private void validateDomain(ManagerQuestionForm form, Question parent, Question current) {
        for (String text : Arrays.asList(form.getContent(), form.getExplanation(), form.getOptionA(),
                form.getOptionB(), form.getOptionC(), form.getOptionD())) {
            if (text != null && java.util.regex.Pattern.compile("<[\\s]*[a-zA-Z!/?]").matcher(text).find()) {
                throw new IllegalArgumentException("Nội dung câu hỏi, giải thích và đáp án chỉ được chứa văn bản, không chứa thẻ HTML.");
            }
        }
        if (Arrays.stream(QuestionTypeEnum.values()).noneMatch(v -> v.name().equals(form.getQuestionType()))) {
            throw new IllegalArgumentException("Loại câu hỏi không hợp lệ.");
        }
        if (Arrays.stream(QuestionStatusEnum.values()).noneMatch(v -> v.name().equals(form.getStatus()))) {
            throw new IllegalArgumentException("Trạng thái không hợp lệ.");
        }
        if (form.getJlptLevel() != null && !form.getJlptLevel().isBlank()
                && Arrays.stream(JlptLevelEnum.values()).noneMatch(v -> v.name().equals(form.getJlptLevel()))) {
            throw new IllegalArgumentException("Cấp độ JLPT không hợp lệ.");
        }
        if (form.getSkillType() != null && !form.getSkillType().isBlank()
                && !SkillTypeEnum.questionSkillNames().contains(form.getSkillType())) {
            throw new IllegalArgumentException("Loại kỹ năng không hợp lệ.");
        }
        boolean listeningPassage = "PASSAGE".equals(form.getQuestionType()) && "LISTENING".equals(form.getSkillType());
        if (!listeningPassage && isBlank(form.getContent())) {
            throw new IllegalArgumentException("Nội dung câu hỏi không được để trống.");
        }
        if (current != null) validateStatusTransition(current, form.getStatus());
        if (!"PASSAGE".equals(form.getQuestionType())) {
            validateChoices(form, current);
            if (form.getAnswerKeys() == null || form.getAnswerKeys().isEmpty()) {
                throw new IllegalArgumentException("Vui lòng chọn đáp án đúng.");
            }
            form.setAnswerKeys(trimmedKeys(form));
            List<String> validKeys = new ArrayList<>(List.of("A", "B"));
            if (!isBlank(form.getOptionC())) validKeys.add("C");
            if (!isBlank(form.getOptionD())) validKeys.add("D");
            for (String key : form.getAnswerKeys()) {
                if (!validKeys.contains(key)) {
                    throw new IllegalArgumentException("Đáp án đúng '" + key + "' không có trong danh sách đáp án.");
                }
            }
            if (form.getAnswerKeys().size() > 1) {
                throw new IllegalArgumentException("Câu hỏi trắc nghiệm chỉ được chọn 1 đáp án đúng.");
            }
        }
        if ("ACTIVE".equals(form.getStatus())) {
            if (isBlank(form.getJlptLevel())) {
                throw new IllegalArgumentException("Câu hỏi ACTIVE phải có cấp độ JLPT.");
            }
            if (isBlank(form.getSkillType())) {
                throw new IllegalArgumentException("Câu hỏi ACTIVE phải có loại kỹ năng.");
            }
        }
        if (form.getParentId() != null) {
            if ("PASSAGE".equals(form.getQuestionType())) {
                throw new IllegalArgumentException("Câu hỏi con không được là loại PASSAGE.");
            }
            if (parent == null) parent = questionRepository.findById(form.getParentId()).orElse(null);
            if (parent == null || !form.getParentId().equals(parent.getId()) || !"PASSAGE".equals(parent.getQuestionType())) {
                throw new IllegalArgumentException("Câu hỏi cha phải là loại PASSAGE.");
            }
            if (isBlank(form.getAudioUrl()) && !isBlank(parent.getAudioUrl())) {
                form.setAudioUrl(parent.getAudioUrl());
            }
        }
        if ("ACTIVE".equals(form.getStatus()) && "LISTENING".equals(form.getSkillType())
                && isBlank(form.getAudioUrl())) {
            throw new IllegalArgumentException("Bài nghe ACTIVE phải có file audio.");
        }
        if ("LISTENING".equals(form.getSkillType()) && !isBlank(form.getAudioUrl())
                && !QuestionAudioUrl.isValid(form.getAudioUrl())) {
            throw new IllegalArgumentException(QuestionAudioUrl.INVALID_MESSAGE);
        }
    }

    /** validateDomain has already required options A and B. */
    private String buildOptionsJson(ManagerQuestionForm form) {
        List<Map<String, String>> opts = new ArrayList<>();
        opts.add(Map.of("key", "A", "text", form.getOptionA().trim()));
        opts.add(Map.of("key", "B", "text", form.getOptionB().trim()));
        if (!isBlank(form.getOptionC())) opts.add(Map.of("key", "C", "text", form.getOptionC().trim()));
        if (!isBlank(form.getOptionD())) opts.add(Map.of("key", "D", "text", form.getOptionD().trim()));
        return toJson(opts);
    }

    private String buildAnswerKeyJson(ManagerQuestionForm form) {
        return toJson(form.getAnswerKeys());
    }

    private List<Map<String, String>> parseOptions(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private List<String> parseAnswerKey(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private String toJson(Object value) {
        return objectMapper.valueToTree(value).toString();
    }

    private Map<Long, Long> toBatchMap(List<Object[]> rows) {
        Map<Long, Long> map = new HashMap<>();
        for (Object[] row : rows) {
            map.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        return map;
    }

    private void syncQuestionOptions(Question saved, ManagerQuestionForm form) {
        if ("PASSAGE".equals(saved.getQuestionType())) return;

        List<QuestionOption> existing = questionOptionRepository.findByQuestionIdOrderByLabelAsc(saved.getId());
        Map<String, QuestionOption> byLabel = new LinkedHashMap<>();
        for (QuestionOption opt : existing) byLabel.put(opt.getLabel(), opt);

        List<QuestionOption> toSave = buildOptions(saved, form, byLabel);
        Set<String> labels = new HashSet<>();
        for (QuestionOption option : toSave) labels.add(option.getLabel());
        List<QuestionOption> toDelete = existing.stream().filter(o -> !labels.contains(o.getLabel())).toList();
        if (!toDelete.isEmpty()) questionOptionRepository.deleteAll(toDelete);
        questionOptionRepository.saveAll(toSave);
    }

    private List<QuestionOption> buildOptions(Question saved, ManagerQuestionForm form,
                                              Map<String, QuestionOption> byLabel) {
        // validateDomain has already required options A and B and an answer key for choice questions.
        Set<String> validAnswers = new HashSet<>(form.getAnswerKeys());
        Map<String, String> formOptions = new LinkedHashMap<>();
        formOptions.put("A", form.getOptionA().trim());
        formOptions.put("B", form.getOptionB().trim());
        if (!isBlank(form.getOptionC())) formOptions.put("C", form.getOptionC().trim());
        if (!isBlank(form.getOptionD())) formOptions.put("D", form.getOptionD().trim());

        List<QuestionOption> toSave = new ArrayList<>();
        for (Map.Entry<String, String> entry : formOptions.entrySet()) {
            String label = entry.getKey();
            QuestionOption opt = byLabel.getOrDefault(label, new QuestionOption());
            opt.setQuestionId(saved.getId());
            opt.setLabel(label);
            opt.setOptionText(entry.getValue());
            opt.setIsCorrect(validAnswers.contains(label));
            toSave.add(opt);
        }
        return toSave;
    }

    private String norm(String v) { return v == null ? "" : v.trim(); }
    private String clean(String v) { return v == null ? "" : v.trim(); }
    private String optional(String v) { return v == null || v.isBlank() ? null : v.trim(); }
    private boolean isBlank(String v) { return v == null || v.isBlank(); }

    public record ManagerQuestionOptions(
            List<String> questionTypes,
            List<String> jlptLevels,
            List<String> skillTypes,
            List<String> statuses
    ) {}
}
