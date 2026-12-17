package com.jeps.modules.question.controller;

import com.jeps.modules.exam.service.ExamImportArchive;
import com.jeps.modules.question.dto.ManagerQuestionForm;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.service.ManagerQuestionService;
import com.jeps.modules.question.service.QuestionAudioDatabaseService;
import com.jeps.modules.question.service.QuestionAudioGeneratorService;
import com.jeps.modules.question.service.QuestionAudioStorageService;
import com.jeps.modules.question.service.QuestionImportService;
import jakarta.validation.Valid;
import com.jeps.common.util.PageLinks;
import com.jeps.common.util.UserMessages;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

@Controller
@RequestMapping("/manager/questions")
public class ManagerQuestionController {

    private final ManagerQuestionService managerQuestionService;
    private final QuestionImportService questionImportService;
    private final QuestionAudioStorageService audioStorageService;
    private final QuestionAudioDatabaseService audioDatabaseService;
    private final QuestionAudioGeneratorService audioGeneratorService;

    public ManagerQuestionController(ManagerQuestionService managerQuestionService,
                                     QuestionImportService questionImportService,
                                     QuestionAudioStorageService audioStorageService,
                                     QuestionAudioDatabaseService audioDatabaseService,
                                     QuestionAudioGeneratorService audioGeneratorService) {
        this.managerQuestionService = managerQuestionService;
        this.questionImportService = questionImportService;
        this.audioStorageService = audioStorageService;
        this.audioDatabaseService = audioDatabaseService;
        this.audioGeneratorService = audioGeneratorService;
    }

    public record QuestionDetail(Long id, String content, String questionType, String options,
                                 String answerKey, String explanation, String audioUrl,
                                 List<QuestionDetail> children) {
        static QuestionDetail of(Question question, List<QuestionDetail> children) {
            return new QuestionDetail(question.getId(), question.getContent(), question.getQuestionType(),
                    question.getOptions(), question.getAnswerKey(), question.getExplanation(),
                    question.getAudioUrl(), children);
        }
    }

    @GetMapping("/{id}/detail")
    public ResponseEntity<QuestionDetail> detail(@PathVariable long id) {
        Question question;
        try {
            question = managerQuestionService.findById(id);
        } catch (IllegalArgumentException missing) {
            return ResponseEntity.notFound().build();
        }
        List<QuestionDetail> children = "PASSAGE".equals(question.getQuestionType())
                ? managerQuestionService.findChildren(id).stream()
                    .map(child -> QuestionDetail.of(child, List.of())).toList()
                : List.of();
        return ResponseEntity.ok(QuestionDetail.of(question, children));
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String search,
                       @RequestParam(defaultValue = "") String questionType,
                       @RequestParam(defaultValue = "") String jlptLevel,
                       @RequestParam(defaultValue = "") String skillType,
                       @RequestParam(defaultValue = "") String status,
                       @RequestParam(defaultValue = "0") int page,
                       Model model) {
        model.addAttribute("questionCount", managerQuestionService.count());
        model.addAttribute("questions", managerQuestionService.search(search, questionType, jlptLevel, skillType, status, page));
        model.addAttribute("pageUrl", PageLinks.of("/manager/questions", "search", search, "questionType", questionType,
                "jlptLevel", jlptLevel, "skillType", skillType, "status", status));
        model.addAttribute("search", search);
        model.addAttribute("questionType", questionType);
        model.addAttribute("jlptLevel", jlptLevel);
        model.addAttribute("skillType", skillType);
        model.addAttribute("status", status);
        addOptions(model);
        return "pages/manager/question/list";
    }

    @GetMapping("/new")
    public String createPage(@RequestParam(required = false) Long parentId, Model model,
                             RedirectAttributes redirectAttributes) {
        ManagerQuestionForm form = new ManagerQuestionForm();
        if (parentId != null) {
            com.jeps.modules.question.entity.Question parent;
            try {
                parent = managerQuestionService.findById(parentId);
            } catch (IllegalArgumentException exception) {
                redirectAttributes.addFlashAttribute("questionError", exception.getMessage());
                return "redirect:/manager/questions";
            }
            form.setParentId(parentId);
            form.setQuestionType("MULTI_CHOICE");
            form.setJlptLevel(parent.getJlptLevel());
            form.setSkillType(parent.getSkillType());
        }
        model.addAttribute("questionForm", form);
        addOptions(model);
        model.addAttribute("isEdit", false);
        return "pages/manager/question/form";
    }

    @GetMapping("/{id}/edit")
    public String editPage(@PathVariable long id, Model model, RedirectAttributes redirectAttributes) {
        try {
            var question = managerQuestionService.findById(id);
            model.addAttribute("questionForm", managerQuestionService.toForm(question));
            if (question.getParentId() == null) {
                model.addAttribute("children", managerQuestionService.findChildren(id));
            }
            model.addAttribute("usageStats", managerQuestionService.getUsageStats(id));
            addOptions(model);
            model.addAttribute("isEdit", true);
            return "pages/manager/question/form";
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("questionError", exception.getMessage());
            return "redirect:/manager/questions";
        }
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("questionForm") ManagerQuestionForm form,
                         BindingResult result,
                         @RequestParam(value = "audioFile", required = false) MultipartFile audioFile,
                         Model model, RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) return formPage(form, model, false);
        try {
            handleAudioUpload(form, audioFile);
            managerQuestionService.create(form);
            redirectAttributes.addFlashAttribute("questionSuccess", "Đã thêm câu hỏi.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            model.addAttribute("questionError", UserMessages.of(exception));
            return formPage(form, model, false);
        } catch (java.io.IOException exception) {
            model.addAttribute("questionError", "Lỗi upload file audio: " + exception.getMessage());
            return formPage(form, model, false);
        }
        return "redirect:/manager/questions";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable long id, @Valid @ModelAttribute("questionForm") ManagerQuestionForm form,
                         BindingResult result,
                         @RequestParam(value = "audioFile", required = false) MultipartFile audioFile,
                         Model model, RedirectAttributes redirectAttributes) {
        form.setId(id);
        if (result.hasErrors()) return formPage(form, model, true);
        try {
            handleAudioUpload(form, audioFile);
            managerQuestionService.update(id, form);
            redirectAttributes.addFlashAttribute("questionSuccess", "Đã cập nhật câu hỏi.");
        } catch (IllegalArgumentException | DataAccessException exception) {
            model.addAttribute("questionError", UserMessages.of(exception));
            return formPage(form, model, true);
        } catch (java.io.IOException exception) {
            model.addAttribute("questionError", "Lỗi upload file audio: " + exception.getMessage());
            return formPage(form, model, true);
        }
        return "redirect:/manager/questions";
    }

    private void handleAudioUpload(ManagerQuestionForm form, MultipartFile audioFile) throws java.io.IOException {
        if (audioFile != null && !audioFile.isEmpty()) {
            String url = audioStorageService.store(audioFile);
            form.setAudioUrl(url);
        }
    }

    @GetMapping("/all-ids")
    @ResponseBody
    public List<Long> allIds(@RequestParam(defaultValue = "") String search,
                             @RequestParam(defaultValue = "") String questionType,
                             @RequestParam(defaultValue = "") String jlptLevel,
                             @RequestParam(defaultValue = "") String skillType,
                             @RequestParam(defaultValue = "") String status) {
        return managerQuestionService.searchAllIds(search, questionType, jlptLevel, skillType, status);
    }

    @PostMapping("/bulk-status")
    public String bulkUpdateStatus(@RequestParam(required = false) List<Long> ids,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(required = false) String returnTo,
                                   RedirectAttributes redirectAttributes) {
        try {
            if (status == null || status.isBlank()) {
                throw new IllegalArgumentException("Vui lòng chọn trạng thái cần chuyển.");
            }
            var result = managerQuestionService.bulkUpdateStatus(ids, status);
            String msg = "Đã cập nhật trạng thái " + result.updated() + " câu hỏi sang " + status + ".";
            if (result.skipped() > 0) {
                msg += " Bỏ qua " + result.skipped() + " câu chưa đủ điều kiện.";
            }
            redirectAttributes.addFlashAttribute("questionSuccess", msg);
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("questionError", exception.getMessage());
        }
        return "redirect:" + (returnTo != null && returnTo.startsWith("/manager/") ? returnTo : "/manager/questions");
    }

    @PostMapping("/{id}/generate-audio")
    public String generateAudio(@PathVariable long id, RedirectAttributes redirectAttributes) {
        try {
            audioGeneratorService.generateForQuestion(id);
            redirectAttributes.addFlashAttribute("questionSuccess", "Đã tạo audio cho câu hỏi #" + id + ".");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("questionError", "Lỗi tạo audio câu #" + id + ": " + e.getMessage());
        }
        return "redirect:/manager/questions";
    }

    @PostMapping("/generate-audio-batch")
    public String generateAudioBatch(RedirectAttributes redirectAttributes) {
        try {
            int count = audioGeneratorService.generateBatch();
            if (count == 0) {
                redirectAttributes.addFlashAttribute("questionSuccess", "Tất cả câu hỏi listening đã có audio.");
            } else {
                redirectAttributes.addFlashAttribute("questionSuccess", "Đang tạo audio cho " + count + " câu hỏi listening (chạy nền, xem log để theo dõi).");
            }
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("questionError", "Lỗi tạo audio hàng loạt: " + e.getMessage());
        }
        return "redirect:/manager/questions";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes redirectAttributes) {
        try {
            managerQuestionService.delete(id);
            redirectAttributes.addFlashAttribute("questionSuccess", "Đã xóa câu hỏi.");
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("questionError", exception.getMessage());
        }
        return "redirect:/manager/questions";
    }

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> importTemplate() {
        return excelResponse(questionImportService.buildTemplate(false), "mau-import-cau-hoi.xlsx");
    }

    @PostMapping("/import")
    public String importFile(@RequestParam("file") MultipartFile file, RedirectAttributes redirectAttributes) {
        try {
            String filename = file.getOriginalFilename();
            int count;
            if (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                var archive = ExamImportArchive.read(file);
                Map<String, MultipartFile> audioByName = new HashMap<>();
                for (MultipartFile audio : archive.audioFiles()) {
                    String name = audio.getOriginalFilename();
                    if (name != null) audioByName.put(name.toLowerCase(Locale.ROOT), audio);
                }
                Map<String, String> uploadedUrls = new HashMap<>();
                UnaryOperator<String> audioUrlResolver = source -> {
                    String name = source.substring(Math.max(source.lastIndexOf('/'), source.lastIndexOf('\\')) + 1);
                    String key = name.toLowerCase(Locale.ROOT);
                    MultipartFile audio = audioByName.get(key);
                    if (audio == null) {
                        throw new IllegalArgumentException("Thiếu file audio '" + name + "' trong ZIP.");
                    }
                    return uploadedUrls.computeIfAbsent(key, ignored -> audioDatabaseService.store(audio));
                };
                count = questionImportService.importFile(archive.workbook(), null, audioUrlResolver).size();
            } else {
                count = questionImportService.importFile(file, null).size();
            }
            redirectAttributes.addFlashAttribute("questionSuccess", "Đã import " + count + " câu hỏi vào ngân hàng.");
        } catch (QuestionImportException exception) {
            redirectAttributes.addFlashAttribute("questionError", "Import thất bại, chưa có câu hỏi nào được lưu. Sửa các lỗi sau rồi thử lại:");
            redirectAttributes.addFlashAttribute("importErrors", exception.getErrors());
        } catch (DataAccessException exception) {
            redirectAttributes.addFlashAttribute("questionError", UserMessages.of(exception));
        }
        return "redirect:/manager/questions";
    }

    public static ResponseEntity<byte[]> excelResponse(byte[] content, String filename) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(content);
    }

    private String formPage(ManagerQuestionForm form, Model model, boolean isEdit) {
        model.addAttribute("questionForm", form);
        if (isEdit && form.getId() != null && form.getParentId() == null) {
            model.addAttribute("children", managerQuestionService.findChildren(form.getId()));
        }
        addOptions(model);
        model.addAttribute("isEdit", isEdit);
        return "pages/manager/question/form";
    }

    private void addOptions(Model model) {
        model.addAttribute("options", managerQuestionService.options());
    }
}
