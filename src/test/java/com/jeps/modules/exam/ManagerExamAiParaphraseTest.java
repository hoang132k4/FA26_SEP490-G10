package com.jeps.modules.exam;

import com.jeps.common.util.QuestionOptionsCodec;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphrasePreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseResult;
import com.jeps.modules.exam.dto.AiParaphraseDtos.GeneratedVariant;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.repository.ExamQuestionRepository;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.AiQuestionGeneratorClient;
import com.jeps.modules.exam.service.ManagerExamService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.question.service.QuestionAudioDatabaseService;
import com.jeps.modules.question.service.QuestionImportService;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ManagerExamAiParaphraseTest {

    private ExamRepository examRepository;
    private ExamQuestionRepository examQuestionRepository;
    private QuestionRepository questionRepository;
    private EntityManager entityManager;
    private AiQuestionGeneratorClient aiClient;
    private ManagerExamService service;

    @BeforeEach
    void setUp() {
        examRepository = mock(ExamRepository.class);
        examQuestionRepository = mock(ExamQuestionRepository.class);
        questionRepository = mock(QuestionRepository.class);
        entityManager = mock(EntityManager.class);
        Session session = mock(Session.class);
        when(entityManager.unwrap(Session.class)).thenReturn(session);
        aiClient = mock(AiQuestionGeneratorClient.class);

        service = new ManagerExamService(
                examRepository,
                examQuestionRepository,
                questionRepository,
                entityManager,
                mock(QuestionImportService.class),
                mock(QuestionAudioDatabaseService.class),
                aiClient
        );
    }

    @Test
    void clientFallsBackGracefullyWhenLocalAiServiceOffline() {
        AiQuestionGeneratorClient realClient = new AiQuestionGeneratorClient("http://127.0.0.1:59999");
        Question q = Question.builder()
                .content("「電車」の読み方はどれですか。")
                .questionType("MULTI_CHOICE")
                .jlptLevel("N5")
                .skillType("VOCABULARY")
                .options(QuestionOptionsCodec.toOptionsJson(List.of(
                        new QuestionOptionsCodec.OptionInput("A", "でんしゃ"),
                        new QuestionOptionsCodec.OptionInput("B", "くるま"),
                        new QuestionOptionsCodec.OptionInput("C", "じてんしゃ"),
                        new QuestionOptionsCodec.OptionInput("D", "ひこうき")
                )))
                .answerKey(QuestionOptionsCodec.toAnswerKeyJson(List.of("A")))
                .build();
        q.setId(1L);

        AiParaphraseResult res = realClient.paraphraseQuestion(q, 2, List.of());
        assertFalse(res.aiReachable());
        assertNotNull(res.errorMessage());
        assertTrue(res.acceptedVariants().isEmpty());
    }

    @Test
    void previewAndConfirmAiParaphraseSavesNewQuestionAndLinksToExam() {
        Exam exam = new Exam(10L, "N5 Mock", "JLPT_MOCK", "N5", 60, 20, 50, "DRAFT", null);
        exam.setLanguageQuestions(20);

        Question source = Question.builder()
                .content("毎日電車で会社に行きます。")
                .questionType("MULTI_CHOICE")
                .jlptLevel("N5")
                .skillType("VOCABULARY")
                .build();
        source.setId(100L);

        when(examRepository.findById(10L)).thenReturn(Optional.of(exam));
        when(questionRepository.findById(100L)).thenReturn(Optional.of(source));
        when(questionRepository.findAvailableForExam(10L, "N5", "")).thenReturn(List.of(source));

        GeneratedVariant variant = new GeneratedVariant(
                "毎朝地下鉄で学校へ通っています。",
                List.of("ちかてつ", "バス", "タクシー", "ふね"),
                "ちかてつ",
                "地下鉄 (ちかてつ) nghĩa là tàu điện ngầm",
                0.8421,
                null
        );
        when(aiClient.paraphraseQuestion(eq(source), eq(2), anyList()))
                .thenReturn(new AiParaphraseResult(true, null, List.of(variant), List.of()));

        AiParaphrasePreview preview = service.previewAiParaphrase(10L, 100L, 2);
        assertEquals(1, preview.acceptedVariants().size());
        assertEquals("LANGUAGE", preview.targetSection());

        when(examQuestionRepository.countByExamIdAndSection(10L, "LANGUAGE")).thenReturn(0L);
        when(examQuestionRepository.maxOrderIndex(10L, "LANGUAGE")).thenReturn(0);
        when(questionRepository.save(any(Question.class))).thenAnswer(inv -> {
            Question saved = inv.getArgument(0);
            saved.setId(999L);
            return saved;
        });

        int savedCount = service.confirmAiParaphrase(10L, preview, List.of(0));
        assertEquals(1, savedCount);

        ArgumentCaptor<Question> qCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionRepository).save(qCaptor.capture());
        Question created = qCaptor.getValue();
        assertEquals("ACTIVE", created.getStatus());
        assertEquals("N5", created.getJlptLevel());
        assertEquals("VOCABULARY", created.getSkillType());
        assertTrue(created.getOptions().contains("ちかてつ"));
        assertTrue(created.getAnswerKey().contains("A"));
        verify(examQuestionRepository).saveAll(anyList());
    }
}
