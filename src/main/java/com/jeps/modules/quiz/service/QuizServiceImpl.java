package com.jeps.modules.quiz.service;

import com.jeps.common.util.QuestionOptionsCodec;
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
        @Transactional(readOnly = true)
        public Optional<Quiz> findPracticeQuizForLesson(Long lessonId) {
                return quizRepository.findAllByLessonId(lessonId).stream()
                                .filter(Quiz::isPublicPractice).findFirst();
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
                        Question parent = questionMap.get(q.getParentId());
                        List<QuestionOptionDto> optDtos = q.isPassage() ? List.of() : resolveOptionDtos(qId, q, "quiz " + quizId);

                        result.add(QuizQuestionDto.builder()
                                        .questionId(qId)
                                        .passage(q.isPassage())
                                        .passageContent(parent != null && parent.isPassage() ? parent.getContent() : null)
                                        .orderIndex(q.isPassage() ? null : order++)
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

                int totalQuestions = 0;
                int correctCount = 0;
                List<QuizQuestionReviewDto> reviews = new ArrayList<>();
                List<QuizResultDetail> detailsToSave = new ArrayList<>();

                int order = 1;
                for (QuizQuestion eq : eqs) {
                        Long qId = eq.getQuestionId();
                        Question q = questionMap.get(qId);
                        if (q == null || q.isPassage()) continue;
                        totalQuestions++;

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
                boolean passed = totalQuestions > 0 && percentage.doubleValue() >= passingThreshold;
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
                        if (quiz == null || quiz.getQuizId() == null || !quiz.isPublicPractice() || isAutoGeneratedQuiz(quiz)) {
                                continue;
                        }
                        List<Long> questionIds = quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(quiz.getQuizId())
                                        .stream().map(QuizQuestion::getQuestionId).toList();
                        if (!questionIds.isEmpty() && questionRepository.findByIdIn(questionIds).stream().anyMatch(q -> !q.isPassage())) {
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

}
