package com.jeps.modules.exam.controller;

import com.jeps.modules.exam.dto.QuestionDto;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.reader.LearnerQuestionReader;
import com.jeps.modules.exam.service.JlptExamStructure;
import com.jeps.modules.exam.service.ManagerExamService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Xem nhanh chi tiết một đề thi (cấu hình + câu hỏi kèm đáp án đúng) trong pop-up
 * của trang quản lý bài học. Trả về một fragment HTML để trang nạp bằng fetch.
 */
@Controller
@RequestMapping("/manager/exams")
public class ManagerExamPreviewController {

    private static final Map<String, String> EXAM_TYPE_LABELS = Map.of(
            "MIDTERM", "Thi giữa kỳ",
            "FINAL", "Thi cuối kỳ",
            "JLPT_MOCK", "Thi thử JLPT",
            "PLACEMENT_TEST", "Kiểm tra đầu vào");

    private static final Map<String, String> STATUS_LABELS = Map.of(
            "PUBLISHED", "Đã xuất bản",
            "ACTIVE", "Đã xuất bản",
            "DRAFT", "Bản nháp",
            "ARCHIVED", "Đã lưu trữ");

    private final ManagerExamService managerExamService;
    private final LearnerQuestionReader questionReader;

    public ManagerExamPreviewController(ManagerExamService managerExamService,
                                        LearnerQuestionReader questionReader) {
        this.managerExamService = managerExamService;
        this.questionReader = questionReader;
    }

    @GetMapping("/{examId}/preview")
    public String preview(@PathVariable long examId, Model model) {
        Exam exam;
        try {
            exam = managerExamService.findById(examId);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, exception.getMessage());
        }
        List<QuestionDto> questions = questionReader.findQuestionsForEvaluation(examId).stream()
                .filter(Objects::nonNull)
                .toList();
        model.addAttribute("exam", exam);
        model.addAttribute("examTypeLabel", EXAM_TYPE_LABELS.getOrDefault(exam.getExamType(), exam.getExamType()));
        model.addAttribute("statusLabel", STATUS_LABELS.getOrDefault(exam.getStatus(), exam.getStatus()));
        model.addAttribute("published", "PUBLISHED".equals(exam.getStatus()) || "ACTIVE".equals(exam.getStatus()));
        model.addAttribute("questionCount", questions.size());
        model.addAttribute("sections", groupBySection(questions));
        return "pages/manager/exam/preview :: preview";
    }

    /** Một câu hỏi trong pop-up: số thứ tự liên tục và có hiện đoạn văn hay không (chỉ hiện ở câu đầu của đoạn). */
    public record PreviewQuestion(int number, QuestionDto question, boolean showPassage) {
    }

    public record PreviewSection(String code, String label, List<PreviewQuestion> questions) {
    }

    static List<PreviewSection> groupBySection(List<QuestionDto> questions) {
        Map<String, List<QuestionDto>> bySection = new LinkedHashMap<>();
        JlptExamStructure.SECTIONS.forEach(section -> bySection.put(section, new ArrayList<>()));
        for (QuestionDto question : questions) {
            bySection.computeIfAbsent(sectionOf(question), key -> new ArrayList<>()).add(question);
        }
        List<PreviewSection> sections = new ArrayList<>();
        int number = 1;
        for (Map.Entry<String, List<QuestionDto>> entry : bySection.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            List<PreviewQuestion> items = new ArrayList<>();
            String previousPassage = null;
            for (QuestionDto question : entry.getValue()) {
                String passage = question.getPassageContent();
                boolean hasPassage = passage != null && !passage.isBlank();
                items.add(new PreviewQuestion(number++, question, hasPassage && !passage.equals(previousPassage)));
                previousPassage = hasPassage ? passage : null;
            }
            sections.add(new PreviewSection(entry.getKey(),
                    JlptExamStructure.SECTION_LABELS.getOrDefault(entry.getKey(), "Câu hỏi khác"), items));
        }
        return sections;
    }

    private static String sectionOf(QuestionDto question) {
        String section = question.getSection();
        if (section != null && !section.isBlank()) return section.trim().toUpperCase();
        String group = question.getSkillGroup();
        if ("READING".equals(group)) return JlptExamStructure.READING;
        if ("LISTENING".equals(group)) return JlptExamStructure.LISTENING;
        return JlptExamStructure.LANGUAGE;
    }
}
