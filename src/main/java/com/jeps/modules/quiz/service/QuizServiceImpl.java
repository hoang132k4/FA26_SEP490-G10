package com.jeps.modules.quiz.service;

import com.jeps.common.util.QuestionOptionsCodec;
import com.jeps.common.util.QuestionOptionsCodec.OptionInput;
import com.jeps.common.util.QuestionOptionsCodec.ParsedOption;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.quiz.dto.QuestionOptionDto;
import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizQuestionReviewDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.*;
import com.jeps.modules.quiz.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;

@Slf4j
@Service
@RequiredArgsConstructor
public class QuizServiceImpl implements QuizService {

        private final QuizRepository quizRepository;
        private final QuizQuestionRepository questionRepository;
        private final QuizQuestionLinkRepository quizQuestionLinkRepository;
        private final QuizResultRepository quizResultRepository;
        private final QuizResultDetailRepository quizResultDetailRepository;
        private final LessonRepository lessonRepository;

    @Autowired(required = false)
    private com.jeps.modules.coin.service.CoinService coinService;

    @Override
    @Transactional
    public Quiz getOrCreateQuizForLesson(Long lessonId) {
        if (lessonId == null) {
            throw new IllegalArgumentException("lessonId không được để trống.");
        }

                Optional<Quiz> existing = quizRepository.findByLessonId(lessonId);
                if (existing.isPresent()) {
                        Quiz ex = existing.get();
                        List<QuizQuestion> eqs = quizQuestionLinkRepository
                                        .findByQuizIdOrderByQuestionOrderAsc(ex.getQuizId());
                        if (eqs.isEmpty()) {
                                seedQuizQuestionsForLesson(lessonId);
                        }
                        return ex;
                }

                Lesson lesson = lessonRepository.findById(lessonId).orElse(null);
                String title = (lesson != null)
                                ? "Bài tập trắc nghiệm: " + lesson.getTitle()
                                : "Bài tập trắc nghiệm bài #" + lessonId;

                Quiz newQuiz = Quiz.builder()
                                .lessonId(lessonId)
                                .quizTitle(title)
                                .totalQuestions(5)
                                .passingScore(60)
                                .status("PUBLISHED")
                                .build();

                Quiz saved = quizRepository.save(newQuiz);
                seedQuizQuestionsForLesson(lessonId);
                return saved;
        }

        @Override
        @Transactional(readOnly = true)
        public Quiz getQuiz(Long quizId) {
                return quizRepository.findById(quizId)
                                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                                                "Không tìm thấy bài tập."));
        }

        @Override
        @Transactional(readOnly = true)
        public List<QuizQuestionDto> getQuestionsForQuiz(Long quizId) {
                List<QuizQuestion> eqs = quizQuestionLinkRepository
                                .findByQuizIdOrderByQuestionOrderAsc(quizId);
                if (eqs.isEmpty()) {
                        return Collections.emptyList();
                }

                List<Long> qIds = eqs.stream().map(QuizQuestion::getQuestionId).collect(Collectors.toList());
                Map<Long, Question> questionMap = questionRepository.findByIdIn(qIds).stream()
                                .collect(Collectors.toMap(Question::getId, q -> q));

                List<QuizQuestionDto> result = new ArrayList<>();
                int order = 1;
                for (QuizQuestion eq : eqs) {
                        Long qId = eq.getQuestionId();
                        Question q = questionMap.get(qId);
                        if (q == null)
                                continue;

                        ResolvedQuestionMeta meta = resolveQuestionMeta(q);
                        List<QuestionOptionDto> optDtos = resolveOptionDtos(qId, q, "quiz " + quizId);

                        result.add(QuizQuestionDto.builder()
                                        .questionId(qId)
                                        .orderIndex(order++)
                                        .content(meta.content())
                                        .explanation(meta.explanation())
                                        .category(meta.category())
                                        .jlptLevel(meta.jlptLevel())
                                        .audioUrl(meta.audioUrl())
                                        .options(optDtos)
                                        .build());
                }

                return result;
        }

        @Override
        @Transactional
        public QuizResultDto submitQuiz(Long quizId, Long userId, Map<Long, String> answers) {
                Quiz quiz = quizRepository.findById(quizId)
                                .orElseThrow(() -> new IllegalArgumentException(
                                                "Không tìm thấy bài tập ID: " + quizId));

                List<QuizQuestion> eqs = quizQuestionLinkRepository
                                .findByQuizIdOrderByQuestionOrderAsc(quizId);
                List<Long> qIds = eqs.stream().map(QuizQuestion::getQuestionId).collect(Collectors.toList());

                Map<Long, Question> questionMap = questionRepository.findByIdIn(qIds).stream()
                                .collect(Collectors.toMap(Question::getId, q -> q));

                int totalQuestions = eqs.size();
                int correctCount = 0;
                List<QuizQuestionReviewDto> reviews = new ArrayList<>();
                List<QuizResultDetail> detailsToSave = new ArrayList<>();

                int order = 1;
                for (QuizQuestion eq : eqs) {
                        Long qId = eq.getQuestionId();
                        Question q = questionMap.get(qId);
                        if (q == null)
                                continue;

                        ResolvedQuestionMeta meta = resolveQuestionMeta(q);
                        List<QuestionOptionDto> optDtos = resolveOptionDtos(qId, q, "submit quiz " + quizId);
                        String selected = answers != null ? answers.get(qId) : null;
                        if (selected != null)
                                selected = selected.trim();

                        List<QuestionOptionDto> correctOpts = optDtos.stream()
                                        .filter(o -> Boolean.TRUE.equals(o.getIsCorrect()))
                                        .collect(Collectors.toList());
                        String correctLabel = resolveCorrectLabel(correctOpts, qId, "submit quiz " + quizId);

                        boolean isCorrect = false;
                        if (selected != null && !selected.isEmpty() && !correctOpts.isEmpty()) {
                                isCorrect = isAnswerMatchingAnyCorrect(selected, correctOpts);
                        }

                        if (isCorrect)
                                correctCount++;

                        reviews.add(QuizQuestionReviewDto.builder()
                                        .questionId(qId)
                                        .orderIndex(order++)
                                        .content(meta.content())
                                        .explanation(meta.explanation())
                                        .category(meta.category())
                                        .jlptLevel(meta.jlptLevel())
                                        .options(optDtos)
                                        .userSelectedLabel(selected)
                                        .correctLabel(correctLabel)
                                        .isUserCorrect(isCorrect)
                                        .build());
                }

                int score = correctCount * 10;
                BigDecimal percentage = (totalQuestions > 0)
                                ? BigDecimal.valueOf((correctCount * 100.0) / totalQuestions).setScale(1,
                                                RoundingMode.HALF_UP)
                                : BigDecimal.ZERO;

                int passingThreshold = quiz.getPassingScore() != null ? quiz.getPassingScore() : 60;
                boolean passed = percentage.doubleValue() >= passingThreshold;
                String status = passed ? "PASSED" : "FAILED";

                String feedback = passed
                                ? "Xuất sắc! Bạn đã vượt qua bài trắc nghiệm với điểm số ấn tượng. Hãy tiếp tục phát huy ở các bài học tiếp theo!"
                                : "Bạn chưa đạt điểm chuẩn tối thiểu (" + passingThreshold
                                                + "%). Hãy xem lại các câu giải thích bên dưới và thử làm lại nhé!";

                int attemptNumber = (int) quizResultRepository.countByQuizIdAndUserId(quizId, userId) + 1;

                QuizResult qResult = QuizResult.builder()
                                .quizId(quizId)
                                .userId(userId)
                                .attemptNumber(attemptNumber)
                                .score(score)
                                .percentage(percentage)
                                .resultStatus(status)
                                .submittedDate(ZonedDateTime.now())
                                .feedback(feedback)
                                .build();

                QuizResult savedResult = quizResultRepository.save(qResult);

                for (QuizQuestionReviewDto rev : reviews) {
                        QuizResultDetail detail = QuizResultDetail.builder()
                                        .quizResultId(savedResult.getQuizResultId())
                                        .questionId(rev.getQuestionId())
                                        .selectedOption(rev.getUserSelectedLabel() != null ? rev.getUserSelectedLabel()
                                                        : "NONE")
                                        .isCorrect(rev.isUserCorrect())
                                        .build();
                        detailsToSave.add(detail);
                }
                quizResultDetailRepository.saveAll(detailsToSave);

                if (passed && coinService != null) {
                        try {
                                coinService.processVerifiedRewardByActivity(
                                                userId, "QUIZ", "QUIZ_RESULT",
                                                String.valueOf(savedResult.getQuizResultId()), percentage);
                        } catch (Exception ex) {
                                log.warn("Could not process quiz Coin reward: {}", ex.getMessage());
                        }
                }

                Lesson lesson = quiz.getLessonId() != null
                                ? lessonRepository.findById(quiz.getLessonId()).orElse(null)
                                : null;

                return QuizResultDto.builder()
                                .resultId(savedResult.getQuizResultId())
                                .quizId(quizId)
                                .userId(userId)
                                .lessonId(quiz.getLessonId())
                                .quizTitle(quiz.getQuizTitle())
                                .lessonTitle(lesson != null ? lesson.getTitle() : "Bài học")
                                .totalQuestions(totalQuestions)
                                .correctCount(correctCount)
                                .score(score)
                                .percentage(percentage)
                                .passed(passed)
                                .resultStatus(status)
                                .feedback(feedback)
                                .submittedDate(savedResult.getSubmittedDate())
                                .questions(reviews)
                                .build();
        }

        @Override
        @Transactional(readOnly = true)
        public QuizResultDto getResult(Long resultId) {
                QuizResult result = quizResultRepository.findById(resultId)
                                .orElseThrow(() -> new IllegalArgumentException(
                                                "Không tìm thấy kết quả làm bài ID: " + resultId));

                Quiz quiz = quizRepository.findById(result.getQuizId()).orElse(null);
                Lesson lesson = (quiz != null && quiz.getLessonId() != null)
                                ? lessonRepository.findById(quiz.getLessonId()).orElse(null)
                                : null;

                List<QuizResultDetail> details = quizResultDetailRepository.findByQuizResultId(resultId);
                List<Long> qIds = details.stream().map(QuizResultDetail::getQuestionId)
                                .collect(Collectors.toList());

                Map<Long, Question> qMap = questionRepository.findByIdIn(qIds).stream()
                                .collect(Collectors.toMap(Question::getId, q -> q));

                List<QuizQuestionReviewDto> reviews = new ArrayList<>();
                int order = 1;
                int correctCount = 0;
                for (QuizResultDetail d : details) {
                        Long qId = d.getQuestionId();
                        Question q = qMap.get(qId);
                        if (q == null)
                                continue;

                        if (Boolean.TRUE.equals(d.getIsCorrect()))
                                correctCount++;

                        ResolvedQuestionMeta meta = resolveQuestionMeta(q);

                        List<QuestionOptionDto> optDtos = resolveOptionDtos(qId, q, "result " + resultId);
                        List<QuestionOptionDto> correctOpts = optDtos.stream()
                                        .filter(o -> Boolean.TRUE.equals(o.getIsCorrect()))
                                        .collect(Collectors.toList());
                        String correctLabel = resolveCorrectLabel(correctOpts, qId, "result " + resultId);

                        reviews.add(QuizQuestionReviewDto.builder()
                                        .questionId(qId)
                                        .orderIndex(order++)
                                        .content(meta.content())
                                        .explanation(meta.explanation())
                                        .category(meta.category())
                                        .jlptLevel(meta.jlptLevel())
                                        .options(optDtos)
                                        .userSelectedLabel(d.getSelectedOption())
                                        .correctLabel(correctLabel)
                                        .isUserCorrect(Boolean.TRUE.equals(d.getIsCorrect()))
                                        .build());
                }

                return QuizResultDto.builder()
                                .resultId(result.getQuizResultId())
                                .quizId(result.getQuizId())
                                .userId(result.getUserId())
                                .lessonId(quiz != null ? quiz.getLessonId() : null)
                                .quizTitle(quiz != null ? quiz.getQuizTitle() : "Bài tập trắc nghiệm")
                                .lessonTitle(lesson != null ? lesson.getTitle() : "Bài học")
                                .totalQuestions(details.size())
                                .correctCount(correctCount)
                                .score(result.getScore() != null ? result.getScore() : 0)
                                .percentage(result.getPercentage() != null ? result.getPercentage() : BigDecimal.ZERO)
                                .passed("PASSED".equalsIgnoreCase(result.getResultStatus()))
                                .resultStatus(result.getResultStatus())
                                .feedback(result.getFeedback())
                                .submittedDate(result.getSubmittedDate())
                                .questions(reviews)
                                .build();
        }

        @Override
        @Transactional(readOnly = true)
        public QuizResultDto getLatestResult(Long quizId, Long userId) {
                if (quizId == null || userId == null) {
                        return null;
                }
                List<QuizResult> results = quizResultRepository
                                .findByUserIdAndQuizIdOrderBySubmittedDateDesc(userId, quizId);
                if (results.isEmpty()) {
                        return null;
                }
                return getResult(results.get(0).getQuizResultId());
        }

        @Override
        @Transactional(readOnly = true)
        public QuizResultDto getLatestResultSummary(Long quizId, Long userId) {
                if (quizId == null || userId == null) {
                        return null;
                }
                QuizResult result = quizResultRepository
                                .findFirstByUserIdAndQuizIdOrderBySubmittedDateDescQuizResultIdDesc(userId, quizId)
                                .orElse(null);
                if (result == null) {
                        return null;
                }
                List<QuizResultDetail> details = quizResultDetailRepository.findByQuizResultId(result.getQuizResultId());
                List<QuizQuestionReviewDto> answers = new ArrayList<>();
                int correctCount = 0;
                int order = 1;
                for (QuizResultDetail d : details) {
                        if (Boolean.TRUE.equals(d.getIsCorrect())) correctCount++;
                        answers.add(QuizQuestionReviewDto.builder()
                                        .questionId(d.getQuestionId())
                                        .orderIndex(order++)
                                        .userSelectedLabel(d.getSelectedOption())
                                        .isUserCorrect(Boolean.TRUE.equals(d.getIsCorrect()))
                                        .build());
                }
                return QuizResultDto.builder()
                                .resultId(result.getQuizResultId())
                                .quizId(result.getQuizId())
                                .userId(result.getUserId())
                                .totalQuestions(details.size())
                                .correctCount(correctCount)
                                .score(result.getScore() != null ? result.getScore() : 0)
                                .percentage(result.getPercentage() != null ? result.getPercentage() : BigDecimal.ZERO)
                                .passed("PASSED".equalsIgnoreCase(result.getResultStatus()))
                                .resultStatus(result.getResultStatus())
                                .submittedDate(result.getSubmittedDate())
                                .questions(answers)
                                .build();
        }

        private static boolean isAutoGeneratedQuiz(Quiz quiz) {
                String title = quiz.getQuizTitle();
                return title != null && (title.startsWith("Bài tập trắc nghiệm: ") || title.startsWith("Bài tập trắc nghiệm bài #"));
        }

        @Override
        @Transactional(readOnly = true)
        public List<Long> getRequiredPracticeQuizIds(Long lessonId) {
                if (lessonId == null) {
                        return List.of();
                }
                List<Long> ids = new ArrayList<>();
                for (Quiz quiz : quizRepository.findAllByLessonId(lessonId)) {
                        if (quiz == null || quiz.getQuizId() == null || isAutoGeneratedQuiz(quiz)) {
                                continue;
                        }
                        if (!quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(quiz.getQuizId()).isEmpty()) {
                                ids.add(quiz.getQuizId());
                        }
                }
                return ids;
        }

        @Override
        @Transactional(readOnly = true)
        public boolean hasPassedRequiredPractice(Long lessonId, Long userId) {
                List<Long> required = getRequiredPracticeQuizIds(lessonId);
                if (required.isEmpty()) {
                        return true;
                }
                if (userId == null) {
                        return false;
                }
                for (Long quizId : required) {
                        if (!quizResultRepository.existsByUserIdAndQuizIdAndResultStatus(userId, quizId, "PASSED")) {
                                return false;
                        }
                }
                return true;
        }

        private ResolvedQuestionMeta resolveQuestionMeta(Question q) {
                return new ResolvedQuestionMeta(q.getContent(), q.getExplanation(), q.getCategory(),
                                q.getJlptLevel(), q.getAudioUrl());
        }

        private record ResolvedQuestionMeta(
                        String content,
                        String explanation,
                        String category,
                        String jlptLevel,
                        String audioUrl) {
        }

        private List<QuestionOptionDto> resolveOptionDtos(Long qId, Question q, String context) {
                if (q == null) {
                        log.warn("Question {} missing in questions table during {}; cannot resolve options", qId,
                                        context);
                        return Collections.emptyList();
                }
                List<ParsedOption> parsed = QuestionOptionsCodec.parse(qId, q.getOptions(), q.getAnswerKey());
                if (parsed.isEmpty()) {
                        log.warn("Question {} has no valid options in questions.options during {}", qId, context);
                        return Collections.emptyList();
                }
                return parsed.stream()
                                .map(po -> QuestionOptionDto.builder()
                                                .id(po.id())
                                                .label(po.label())
                                                .optionText(po.text())
                                                .isCorrect(po.isCorrect())
                                                .build())
                                .collect(Collectors.toList());
        }

        private String resolveCorrectLabel(List<QuestionOptionDto> correctOpts, Long qId, String context) {
                if (correctOpts == null || correctOpts.isEmpty()) {
                        log.warn("Question {} has no valid answer_key matching options during {}", qId, context);
                        return null;
                }
                return correctOpts.stream()
                                .map(QuestionOptionDto::getLabel)
                                .collect(Collectors.joining(", "));
        }

        private boolean isAnswerMatchingAnyCorrect(String selected, List<QuestionOptionDto> correctOpts) {
                return correctOpts.stream().anyMatch(correctOpt -> selected.equalsIgnoreCase(correctOpt.getLabel())
                                || (correctOpt.getId() != null
                                                && selected.equalsIgnoreCase(String.valueOf(correctOpt.getId())))
                                || (correctOpt.getOptionText() != null
                                                && selected.equalsIgnoreCase(correctOpt.getOptionText())));
        }

        @Override
        @Transactional
        public void seedQuizQuestionsForLesson(Long lessonId) {
                Lesson lesson = lessonRepository.findById(lessonId).orElse(null);
                String level = (lesson != null && lesson.getCourse() != null && lesson.getCourse().getLevel() != null)
                                ? lesson.getCourse().getLevel()
                                : "N4";

                Quiz quiz = quizRepository.findByLessonId(lessonId).orElseGet(() -> {
                        Quiz e = Quiz.builder()
                                        .lessonId(lessonId)
                                        .quizTitle(lesson != null ? "Trắc nghiệm: " + lesson.getTitle()
                                                        : "Bài tập trắc nghiệm #" + lessonId)
                                        .totalQuestions(5)
                                        .passingScore(60)
                                        .status("PUBLISHED")
                                        .build();
                        return quizRepository.save(e);
                });

                List<QuizQuestion> existingEqs = quizQuestionLinkRepository
                                .findByQuizIdOrderByQuestionOrderAsc(quiz.getQuizId());
                if (!existingEqs.isEmpty()) {
                        return;
                }

                List<QuestionSeed> seeds = generateSeedsForLesson(lessonId, level,
                                lesson != null ? lesson.getTitle() : "");
                int order = 1;
                for (QuestionSeed seed : seeds) {
                        List<String> correctKeys = seed.options.stream()
                                        .filter(o -> o.isCorrect)
                                        .map(o -> o.label)
                                        .toList();
                        if (correctKeys.isEmpty()) {
                                throw new IllegalStateException(
                                                "Seed quiz question missing correct option: " + seed.content);
                        }
                        List<OptionInput> optionInputs = seed.options.stream()
                                        .map(o -> new OptionInput(o.label, o.text))
                                        .toList();

                        Question q = Question.builder()
                                        .content(seed.content)
                                        .explanation(seed.explanation)
                                        .category(seed.category)
                                        .jlptLevel(level)
                                        .questionType("MULTI_CHOICE")
                                        .difficulty("MEDIUM")
                                        .status("ACTIVE")
                                        .options(QuestionOptionsCodec.toOptionsJson(optionInputs))
                                        .answerKey(QuestionOptionsCodec.toAnswerKeyJson(correctKeys))
                                        .createdAt(LocalDateTime.now())
                                        .updatedAt(LocalDateTime.now())
                                        .build();
                        Question savedQ = questionRepository.save(q);

                        quizQuestionLinkRepository
                                        .save(new QuizQuestion(quiz.getQuizId(), savedQ.getId(), order++));
                }

                quiz.setTotalQuestions(seeds.size());
                quizRepository.save(quiz);
                log.info("Seeded {} quiz questions for lesson {}", seeds.size(), lessonId);
        }

        private List<QuestionSeed> generateSeedsForLesson(Long lessonId, String level, String title) {
                List<QuestionSeed> list = new ArrayList<>();

                if ("N2".equalsIgnoreCase(level) || (title != null && title.contains("N2"))) {
                        list.add(new QuestionSeed(
                                        "どんな困難があっても、チーム全員の努力によって必ず____できると信じている。",
                                        "Từ vựng 克服 (こくふく - Khắc phục) mang ý nghĩa vượt qua khó khăn, trở ngại bằng ý chí và nỗ lực.",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "克服（こくふく）", true),
                                                        new OptionSeed("B", "妥協（だきょう）", false),
                                                        new OptionSeed("C", "曖昧（あいまい）", false),
                                                        new OptionSeed("D", "慎重（しんちょう）", false))));

                        list.add(new QuestionSeed(
                                        "会議での彼の発言は論点が____で、賛成なのか反対なのかよく分からなかった。",
                                        "曖昧（あいまい）: Mơ hồ, không rõ ràng, lập lờ nước đôi.",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "顕著", false),
                                                        new OptionSeed("B", "曖昧", true),
                                                        new OptionSeed("C", "把握", false),
                                                        new OptionSeed("D", "克服", false))));

                        list.add(new QuestionSeed(
                                        "現状の課題を正確に____しない限り、適切な解決策を見出すことはできない。",
                                        "把握（はあく）: Nắm bắt, thấu suốt tường tận tình hình thực tế.",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "妥協", false),
                                                        new OptionSeed("B", "把握", true),
                                                        new OptionSeed("C", "慎重", false),
                                                        new OptionSeed("D", "顕著", false))));

                        list.add(new QuestionSeed(
                                        "景気回復の兆しがデータ上に____に現れ始めた。",
                                        "顕著（けんちょ）: Rõ rệt, nổi bật, đáng chú ý (thường đi với phó từ 顕著に現れる).",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "曖昧", false),
                                                        new OptionSeed("B", "克服", false),
                                                        new OptionSeed("C", "顕著", true),
                                                        new OptionSeed("D", "把握", false))));

                        list.add(new QuestionSeed(
                                        "将来の進路を選択するにあたっては、様々な可能性を考慮して____に判断すべきだ。",
                                        "慎重（しんちょう）: Cẩn trọng, dè dặt, kỹ lưỡng (慎重に判断する: phán đoán cẩn trọng).",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "慎重", true),
                                                        new OptionSeed("B", "妥協", false),
                                                        new OptionSeed("C", "克服", false),
                                                        new OptionSeed("D", "曖昧", false))));
                } else {
                        list.add(new QuestionSeed(
                                        "来週の旅行の____はもう全部終わりましたか。",
                                        "準備（じゅんび - Chuẩn bị): Đi cùng danh từ 旅行の準備 (chuẩn bị cho chuyến du lịch).",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "準備（じゅんび）", true),
                                                        new OptionSeed("B", "約束（やくそく）", false),
                                                        new OptionSeed("C", "案内（あんない）", false),
                                                        new OptionSeed("D", "習慣（しゅうかん）", false))));

                        list.add(new QuestionSeed(
                                        "今度の土曜日に友達と映画を見に行く____があります。",
                                        "約束（やくそく - Hẹn, lời hứa): 約束がある mang nghĩa 'có cuộc hẹn với ai'.",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "経験", false),
                                                        new OptionSeed("B", "約束", true),
                                                        new OptionSeed("C", "案内", false),
                                                        new OptionSeed("D", "説明", false))));

                        list.add(new QuestionSeed(
                                        "先生が東京の有名な場所を親切に____してくれました。",
                                        "案内する（あんないする - Hướng dẫn, dẫn đường cho người khác).",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "案内", true),
                                                        new OptionSeed("B", "準備", false),
                                                        new OptionSeed("C", "複雑", false),
                                                        new OptionSeed("D", "簡単", false))));

                        list.add(new QuestionSeed(
                                        "この文法のルールは少し____ですが、毎日練習すればすぐ覚えられます。",
                                        "複雑（ふくざつ - Phức tạp, rắc rối), đối nghĩa với 簡単（かんたん - Đơn giản).",
                                        "Ngữ pháp (Bunpou)",
                                        List.of(
                                                        new OptionSeed("A", "簡単", false),
                                                        new OptionSeed("B", "複雑", true),
                                                        new OptionSeed("C", "案内", false),
                                                        new OptionSeed("D", "習慣", false))));

                        list.add(new QuestionSeed(
                                        "先生が文法のポイントを分かりやすく丁寧に____してくれました。",
                                        "説明する（せつめいする - Giải thích, thuyết minh rõ ràng).",
                                        "Từ vựng (Goi)",
                                        List.of(
                                                        new OptionSeed("A", "説明", true),
                                                        new OptionSeed("B", "準備", false),
                                                        new OptionSeed("C", "約束", false),
                                                        new OptionSeed("D", "経験", false))));
                }

                return list;
        }

        private static class QuestionSeed {
                String content;
                String explanation;
                String category;
                List<OptionSeed> options;

                QuestionSeed(String content, String explanation, String category, List<OptionSeed> options) {
                        this.content = content;
                        this.explanation = explanation;
                        this.category = category;
                        this.options = options;
                }
        }

        private static class OptionSeed {
                String label;
                String text;
                boolean isCorrect;

                OptionSeed(String label, String text, boolean isCorrect) {
                        this.label = label;
                        this.text = text;
                        this.isCorrect = isCorrect;
                }
        }
}
