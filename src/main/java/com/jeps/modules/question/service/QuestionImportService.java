package com.jeps.modules.question.service;

import com.jeps.modules.question.dto.ManagerQuestionForm;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.function.UnaryOperator;

@Service
public class QuestionImportService {

    public static final List<String> BASE_COLUMNS = List.of(
            "group", "question_type", "content", "jlpt_level", "skill_type",
            "option_a", "option_b", "option_c", "option_d", "answer", "explanation", "audio_url", "status");
    public static final List<String> EXAM_COLUMNS = List.of("section");

    private static final int MAX_ROWS = 1000;

    private final ManagerQuestionService questionService;
    private final QuestionRepository questionRepository;

    public QuestionImportService(ManagerQuestionService questionService, QuestionRepository questionRepository) {
        this.questionService = questionService;
        this.questionRepository = questionRepository;
    }

    public record ImportedRow(int rowNumber, Question question, Map<String, String> values) {}

    /**
     * All-or-nothing: any invalid row rolls back the whole file.
     * forcedStatus overrides the status column (quiz/exam imports need ACTIVE to link).
     */
    @Transactional
    public List<ImportedRow> importFile(MultipartFile file, String forcedStatus) {
        return importFile(file, forcedStatus, UnaryOperator.identity());
    }

    @Transactional
    public List<ImportedRow> importFile(MultipartFile file, String forcedStatus,
                                        UnaryOperator<String> audioUrlResolver) {
        List<Map<String, String>> rows = readRows(file);
        if (rows.isEmpty()) throw new QuestionImportException(List.of("File không có dòng dữ liệu nào."));

        List<String> errors = new ArrayList<>();
        List<ImportedRow> imported = new ArrayList<>();
        Map<String, Long> passageByGroup = new HashMap<>();
        Set<String> failedGroups = new HashSet<>();
        Set<List<String>> seenQuestions = new HashSet<>();
        Map<Long, ManagerQuestionForm> passagesToActivate = new LinkedHashMap<>();

        for (Map<String, String> row : rows) {
            int rowNumber = Integer.parseInt(row.get("_row"));
            String group = row.getOrDefault("group", "");
            boolean isPassage = "PASSAGE".equals(upper(row.get("question_type")));
            try {
                ManagerQuestionForm form = toForm(row, forcedStatus);
                String audioUrl = form.getAudioUrl();
                if (audioUrl != null && !audioUrl.isBlank()) {
                    form.setAudioUrl(audioUrlResolver.apply(audioUrl));
                }
                if (!group.isEmpty()) {
                    if (isPassage) {
                        if (passageByGroup.containsKey(group) || failedGroups.contains(group)) {
                            throw new IllegalArgumentException("Nhóm '" + group + "' chỉ được có 1 dòng PASSAGE.");
                        }
                    } else {
                        if (failedGroups.contains(group)) {
                            throw new IllegalArgumentException("Dòng PASSAGE của nhóm '" + group + "' bị lỗi.");
                        }
                        Long parentId = passageByGroup.get(group);
                        if (parentId == null) {
                            throw new IllegalArgumentException("Nhóm '" + group + "' cần có dòng PASSAGE nằm phía trên các câu hỏi con.");
                        }
                        form.setParentId(parentId);
                    }
                }
                String normalizedContent = form.getContent().trim().toLowerCase(Locale.ROOT);
                if (!normalizedContent.isEmpty()) {
                    String level = Objects.toString(form.getJlptLevel(), "");
                    String skill = Objects.toString(form.getSkillType(), "");
                    List<String> key = List.of(normalizedContent, form.getQuestionType(), level, skill,
                            Objects.toString(form.getParentId(), ""));
                    if (!seenQuestions.add(key) || questionRepository.existsImportedQuestion(normalizedContent,
                            form.getQuestionType(), level, skill, form.getParentId())) {
                        throw new IllegalArgumentException("Câu hỏi trùng với câu hỏi trong file hoặc ngân hàng.");
                    }
                }
                boolean activateAfterChildren = isPassage && "ACTIVE".equals(form.getStatus());
                if (activateAfterChildren) form.setStatus("DRAFT");
                Question saved = questionService.create(form);
                if (activateAfterChildren) passagesToActivate.put(saved.getId(), form);
                if (isPassage && !group.isEmpty()) passageByGroup.put(group, saved.getId());
                imported.add(new ImportedRow(rowNumber, saved, row));
            } catch (IllegalArgumentException e) {
                if (isPassage && !group.isEmpty()) failedGroups.add(group);
                errors.add("Dòng " + rowNumber + ": " + e.getMessage());
            }
        }

        if (!errors.isEmpty()) throw new QuestionImportException(errors);
        for (Map.Entry<Long, ManagerQuestionForm> entry : passagesToActivate.entrySet()) {
            try {
                entry.getValue().setStatus("ACTIVE");
                questionService.update(entry.getKey(), entry.getValue());
            } catch (IllegalArgumentException exception) {
                throw new QuestionImportException(List.of("Bài đọc/nghe #" + entry.getKey() + ": " + exception.getMessage()));
            }
        }
        questionRepository.flush();
        return imported;
    }

    public byte[] buildTemplate(boolean includeExamColumns) {
        List<String> columns = new ArrayList<>(BASE_COLUMNS);
        if (includeExamColumns) columns.addAll(EXAM_COLUMNS);

        String[][] samples = {
                {"", "MULTI_CHOICE", "日本語の新聞を＿＿ことができます。", "N4", "VOCABULARY", "読む", "書く", "聞く", "話す", "A", "「新聞を読む」が自然です。", "", "DRAFT"},
                {"", "MULTI_CHOICE", "正しい文をすべて選んでください。", "N5", "GRAMMAR", "私は学生です。", "私が学生ですか。", "これは本です。", "あれ本です。", "A", "", "", "DRAFT"},
                {"1", "PASSAGE", "次の文章を読んで、質問に答えてください。\n日本には四季があります。春には桜が咲き、多くの人が花見をします。", "N4", "READING", "", "", "", "", "", "", "", "DRAFT"},
                {"1", "MULTI_CHOICE", "この文章のテーマは何ですか。", "N4", "READING", "季節", "食べ物", "旅行", "仕事", "A", "", "", "DRAFT"},
                {"1", "MULTI_CHOICE", "春に何が咲きますか。", "N4", "READING", "桜", "梅", "菊", "ひまわり", "A", "", "", "DRAFT"},
        };
        String[][] examExtras = {
                {"LANGUAGE"}, {"LANGUAGE"}, {""}, {"READING"}, {""},
        };

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle headerStyle = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            headerStyle.setFont(bold);
            headerStyle.setFillForegroundColor(IndexedColors.LIGHT_CORNFLOWER_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            CellStyle wrap = wb.createCellStyle();
            wrap.setWrapText(true);
            wrap.setVerticalAlignment(VerticalAlignment.TOP);

            Sheet sheet = wb.createSheet("Questions");
            Row header = sheet.createRow(0);
            for (int i = 0; i < columns.size(); i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(columns.get(i));
                cell.setCellStyle(headerStyle);
            }
            for (int r = 0; r < samples.length; r++) {
                Row row = sheet.createRow(r + 1);
                List<String> values = new ArrayList<>(Arrays.asList(samples[r]));
                if (includeExamColumns) values.addAll(Arrays.asList(examExtras[r]));
                for (int c = 0; c < values.size(); c++) {
                    Cell cell = row.createCell(c);
                    cell.setCellValue(values.get(c));
                    cell.setCellStyle(wrap);
                }
            }
            for (int i = 0; i < columns.size(); i++) {
                String col = columns.get(i);
                sheet.setColumnWidth(i, ("content".equals(col) ? 50 : col.startsWith("option") || "explanation".equals(col) ? 20 : 14) * 256);
            }
            sheet.createFreezePane(0, 1);

            Sheet guide = wb.createSheet("Huong dan");
            String[] lines = guideLines(includeExamColumns);
            for (int i = 0; i < lines.length; i++) {
                guide.createRow(i).createCell(0).setCellValue(lines[i]);
            }
            guide.setColumnWidth(0, 120 * 256);

            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Không tạo được file mẫu.", e);
        }
    }

    private String[] guideLines(boolean exam) {
        List<String> lines = new ArrayList<>(List.of(
                "HƯỚNG DẪN IMPORT CÂU HỎI",
                "- Giữ nguyên dòng tiêu đề (dòng 1) của sheet Questions, xoá các dòng ví dụ rồi nhập dữ liệu. Chỉ đọc sheet đầu tiên.",
                "- Nếu có bất kỳ dòng nào lỗi, toàn bộ file sẽ KHÔNG được lưu. Hệ thống báo lỗi theo số dòng.",
                "- question_type: MULTI_CHOICE (mặc định nếu để trống) | PASSAGE",
                "- content: bắt buộc. Với PASSAGE là toàn bộ đoạn văn.",
                "- jlpt_level: N1..N5 | skill_type: VOCABULARY, GRAMMAR, READING, LISTENING",
                "- option_a, option_b: bắt buộc với câu trắc nghiệm; option_c, option_d: tuỳ chọn. PASSAGE để trống các cột đáp án.",
                "- answer: chữ cái đáp án đúng, ví dụ A.",
                "- audio_url: link file nghe đã upload sẵn (có thể để trống rồi bổ sung sau ở trang sửa câu hỏi).",
                "",
                "BÀI ĐỌC HIỂU / BÀI NGHE NHIỀU CÂU HỎI (cột group)",
                "- Các dòng cùng giá trị group thuộc cùng một bài. Dòng PASSAGE (đoạn văn) phải nằm TRÊN các câu hỏi con.",
                "- Mỗi group chỉ có 1 dòng PASSAGE. Câu hỏi đơn lẻ thì để trống group."
        ));
        if (exam) {
            lines.add("");
            lines.add("CỘT RIÊNG CHO ĐỀ THI");
            lines.add("- section: LANGUAGE | READING | LISTENING. Để trống: tự suy ra từ skill_type (READING→READING, LISTENING→LISTENING, còn lại LANGUAGE).");
            lines.add("- Dòng PASSAGE không được gắn vào đề nên bỏ qua cột section.");
            lines.add("- Số câu mỗi phần không được vượt số câu đã cấu hình cho đề (vượt thì cả file bị từ chối).");
            lines.add("- Không cần nhập điểm: điểm được quy đổi tự động theo phần, thang 180 điểm như JLPT.");
            lines.add("- Khi import vào đề thi, cột status bị bỏ qua: câu hỏi được lưu ACTIVE vào ngân hàng và gắn luôn vào đề.");
            lines.add("- Để lưu audio vào database cùng câu hỏi, tạo file ZIP gồm questions.xlsx và thư mục audio/ chứa file nghe. Cột audio_url ghi tên file, ví dụ listening-01.mp3; bài nghe PASSAGE và câu hỏi con dùng cùng tên file.");
        } else {
            lines.add("");
            lines.add("- status: DRAFT (mặc định) | ACTIVE | ARCHIVED. Khi import vào quiz, cột status bị bỏ qua: câu hỏi được lưu ACTIVE và gắn luôn vào quiz.");
        }
        return lines.toArray(String[]::new);
    }

    private ManagerQuestionForm toForm(Map<String, String> row, String forcedStatus) {
        String type = upper(row.get("question_type"));
        if (type.isEmpty()) type = "MULTI_CHOICE";
        String content = row.getOrDefault("content", "");
        if (content.isBlank()) throw new IllegalArgumentException("Cột content không được để trống.");

        ManagerQuestionForm form = new ManagerQuestionForm();
        form.setQuestionType(type);
        form.setContent(content);
        form.setJlptLevel(upper(row.get("jlpt_level")));
        form.setSkillType(upper(row.get("skill_type")));
        form.setExplanation(row.get("explanation"));
        form.setAudioUrl(row.get("audio_url"));
        String status = forcedStatus != null ? forcedStatus : upper(row.get("status"));
        form.setStatus(status.isEmpty() ? "DRAFT" : status);

        if (!"PASSAGE".equals(type)) {
            form.setOptionA(row.get("option_a"));
            form.setOptionB(row.get("option_b"));
            form.setOptionC(row.get("option_c"));
            form.setOptionD(row.get("option_d"));
            form.setAnswerKeys(Arrays.stream(row.getOrDefault("answer", "").split("[,;\\s]+"))
                    .map(this::upper).filter(s -> !s.isEmpty()).distinct().toList());
        }
        return form;
    }

    private List<Map<String, String>> readRows(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new QuestionImportException(List.of("Vui lòng chọn file Excel (.xlsx)."));
        }
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new QuestionImportException(List.of("Chỉ hỗ trợ file .xlsx. Hãy tải file mẫu và điền dữ liệu."));
        }
        try (Workbook wb = WorkbookFactory.create(file.getInputStream())) {
            DataFormatter formatter = new DataFormatter();
            FormulaEvaluator evaluator = wb.getCreationHelper().createFormulaEvaluator();
            Sheet sheet = wb.getSheetAt(0);
            Row header = sheet.getRow(sheet.getFirstRowNum());
            if (header == null) throw new QuestionImportException(List.of("File thiếu dòng tiêu đề."));

            Map<Integer, String> columns = new HashMap<>();
            for (Cell cell : header) {
                String key = formatter.formatCellValue(cell).trim().toLowerCase(Locale.ROOT);
                if (!key.isEmpty()) columns.put(cell.getColumnIndex(), key);
            }
            if (!columns.containsValue("content")) {
                throw new QuestionImportException(List.of("File thiếu cột 'content'. Hãy dùng file mẫu."));
            }

            List<Map<String, String>> rows = new ArrayList<>();
            for (int r = header.getRowNum() + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                Map<String, String> values = new HashMap<>();
                columns.forEach((idx, key) -> {
                    Cell cell = row.getCell(idx);
                    values.put(key, cell == null ? "" : formatter.formatCellValue(cell, evaluator).trim());
                });
                if (values.values().stream().allMatch(String::isEmpty)) continue;
                values.put("_row", String.valueOf(r + 1));
                rows.add(values);
                if (rows.size() > MAX_ROWS) {
                    throw new QuestionImportException(List.of("Tối đa " + MAX_ROWS + " dòng mỗi lần import."));
                }
            }
            return rows;
        } catch (QuestionImportException e) {
            throw e;
        } catch (Exception e) {
            throw new QuestionImportException(List.of("Không đọc được file Excel (file hỏng hoặc sai định dạng)."));
        }
    }

    private String upper(String v) { return v == null ? "" : v.trim().toUpperCase(Locale.ROOT); }
}
