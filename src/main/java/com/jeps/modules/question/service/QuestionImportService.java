package com.jeps.modules.question.service;

import com.jeps.modules.question.dto.ManagerQuestionForm;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import org.springframework.jdbc.core.JdbcTemplate;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import com.jeps.modules.question.service.ManagerQuestionService.BankKey;
import java.text.Normalizer;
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

    private final JdbcTemplate jdbc;

    public QuestionImportService(ManagerQuestionService questionService, QuestionRepository questionRepository,
                                 JdbcTemplate jdbc) {
        this.jdbc = jdbc;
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
        return importRows(readRows(file, false), forcedStatus, audioUrlResolver);
    }

    @Transactional
    public List<ImportedRow> importExamFile(MultipartFile file, String level, UnaryOperator<String> audioUrlResolver) {
        List<Map<String, String>> rows = readRows(file, true);
        validateExamRows(rows, level);
        return importRows(rows, "ACTIVE", audioUrlResolver);
    }

    private List<ImportedRow> importRows(List<Map<String, String>> rows, String forcedStatus,
                                         UnaryOperator<String> audioUrlResolver) {
        if (rows.isEmpty()) throw new QuestionImportException(List.of("File không có dòng dữ liệu nào."));

        List<String> errors = new ArrayList<>();
        List<ImportedRow> imported = new ArrayList<>();
        List<QuestionOption> pendingOptions = new ArrayList<>();
        Map<String, Question> passageByGroup = new HashMap<>();
        Set<String> failedGroups = new HashSet<>();
        Set<BankKey> seenQuestions = new HashSet<>();
        Set<String> contents = new HashSet<>();
        Map<String, String> resolvedAudio = new HashMap<>();
        for (var row : rows) {
            String source = row.get("audio_url");
            if (source != null && !source.isBlank() && !resolvedAudio.containsKey(source)) {
                try {
                    String url = audioUrlResolver.apply(source);
                    if ("LISTENING".equals(upper(row.get("skill_type"))) && !QuestionAudioUrl.isValid(url)) {
                        throw new IllegalArgumentException(QuestionAudioUrl.INVALID_MESSAGE);
                    }
                    resolvedAudio.put(source, url);
                } catch (IllegalArgumentException ex) {
                    errors.add("Dòng " + row.get("_row") + ": " + ex.getMessage());
                }
            }
            String content = row.getOrDefault("content", "").trim().toLowerCase(Locale.ROOT);
            if (!content.isEmpty()) contents.add(content);
        }
        if (!errors.isEmpty()) throw new QuestionImportException(errors);
        if (!contents.isEmpty()) {
            for (var key : questionRepository.findImportedKeys(contents)) {
                seenQuestions.add(BankKey.of(key));
            }
        }
        Map<Long, ManagerQuestionForm> passagesToActivate = new LinkedHashMap<>();

        for (Map<String, String> row : rows) {
            int rowNumber = Integer.parseInt(row.get("_row"));
            String group = row.getOrDefault("group", "");
            boolean isPassage = "PASSAGE".equals(upper(row.get("question_type")));
            try {
                ManagerQuestionForm form = toForm(row, forcedStatus);
                String audioUrl = form.getAudioUrl();
                if (audioUrl != null && !audioUrl.isBlank()) {
                    form.setAudioUrl(resolvedAudio.get(audioUrl));
                }
                Question parent = null;
                if (!group.isEmpty()) {
                    if (isPassage) {
                        if (passageByGroup.containsKey(group) || failedGroups.contains(group)) {
                            throw new IllegalArgumentException("Nhóm '" + group + "' chỉ được có 1 dòng PASSAGE.");
                        }
                    } else {
                        if (failedGroups.contains(group)) {
                            throw new IllegalArgumentException("Dòng PASSAGE của nhóm '" + group + "' bị lỗi.");
                        }
                        parent = passageByGroup.get(group);
                        if (parent == null) {
                            throw new IllegalArgumentException("Nhóm '" + group + "' cần có dòng PASSAGE nằm phía trên các câu hỏi con.");
                        }
                        form.setParentId(parent.getId());
                    }
                }
                BankKey key = BankKey.of(form);
                if (!key.content().isEmpty() && !seenQuestions.add(key)) {
                    throw new IllegalArgumentException("Câu hỏi trùng với câu hỏi trong file hoặc ngân hàng.");
                }
                boolean activateAfterChildren = isPassage && "ACTIVE".equals(form.getStatus());
                if (activateAfterChildren) form.setStatus("DRAFT");
                Question saved = questionService.createImported(form, parent, pendingOptions);
                if (activateAfterChildren) passagesToActivate.put(saved.getId(), form);
                if (isPassage && !group.isEmpty()) passageByGroup.put(group, saved);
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
        // IDENTITY disables Hibernate insert batching. All question IDs are available here.
        if (!pendingOptions.isEmpty()) {
            jdbc.batchUpdate("""
                    INSERT INTO question_options (question_id, label, option_text, is_correct, created_at, updated_at)
                    VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    """, pendingOptions, 500, (ps, option) -> {
                ps.setLong(1, option.getQuestionId());
                ps.setString(2, option.getLabel());
                ps.setString(3, option.getOptionText());
                ps.setBoolean(4, option.getIsCorrect());
            });
        }
        return imported;
    }

    public byte[] buildTemplate(boolean includeExamColumns) {
        List<String> columns = new ArrayList<>(BASE_COLUMNS);
        if (includeExamColumns) columns.addAll(EXAM_COLUMNS);

        String[][] samples = {
                {"", "MULTI_CHOICE", "日本語の新聞を＿＿ことができます。", "N4", "VOCABULARY", "読む", "書く", "聞く", "話す", "A", "「新聞を読む」が自然です。", "", "DRAFT"},
                {"", "MULTI_CHOICE", "「私は学生です」の否定形はどれですか。", "N4", "GRAMMAR", "私は学生ではありません。", "私は学生ですか。", "私は学生でした。", "私は学生です。", "A", "", "", "DRAFT"},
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
                exam ? "- question_type bắt buộc: MULTI_CHOICE hoặc PASSAGE." :
                "- question_type: MULTI_CHOICE (mặc định nếu để trống) | PASSAGE",
                "- content: bắt buộc. Với PASSAGE là toàn bộ đoạn văn.",
                "- jlpt_level: N1..N5 | skill_type: VOCABULARY, GRAMMAR, READING, LISTENING",
                exam ? "- Cần 4 lựa chọn A–D khác nhau và 1 đáp án đúng. PASSAGE để trống lựa chọn và answer." :
                "- option_a, option_b: bắt buộc với câu trắc nghiệm; option_c, option_d: tuỳ chọn. PASSAGE để trống các cột đáp án.",
                "- answer: chữ cái đáp án đúng, ví dụ A.",
                exam ? "- Bài nghe cần audio_url. Câu con có thể để trống để dùng chung audio của PASSAGE." :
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
            lines.add("- PASSAGE cần group riêng, ít nhất một câu con cùng kỹ năng và để trống section. Giữ đúng 14 cột và chỉ nhập giá trị, không dùng công thức.");
            lines.add("- Phải nhập đủ số câu còn thiếu của cả ba phần, đúng cấp độ đề. Không tính dòng PASSAGE.");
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

    private List<Map<String, String>> readRows(MultipartFile file, boolean exam) {
        if (file == null || file.isEmpty()) {
            throw new QuestionImportException(List.of("Vui lòng chọn file Excel (.xlsx)."));
        }
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new QuestionImportException(List.of("Chỉ hỗ trợ file .xlsx hoặc .zip. Hãy tải file mẫu và điền dữ liệu."));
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
            if (exam) {
                if (!"Questions".equals(sheet.getSheetName()) || header.getRowNum() != 0) {
                    throw new QuestionImportException(List.of("Sheet đầu tiên phải là Questions, tiêu đề nằm ở dòng 1."));
                }
                List<String> expected = new ArrayList<>(BASE_COLUMNS);
                expected.addAll(EXAM_COLUMNS);
                for (int c = 0; c < expected.size(); c++) {
                    if (!expected.get(c).equals(columns.get(c))) {
                        throw new QuestionImportException(List.of("Dòng 1: cột " + (c + 1) + " phải là '"
                                + expected.get(c) + "'. Hãy dùng đúng " + expected.size() + " cột theo file mẫu."));
                    }
                }
                if (columns.size() != expected.size()) {
                    throw new QuestionImportException(List.of("Dòng 1: file có cột thừa. Chỉ dùng 14 cột theo mẫu đề thi."));
                }
            }
            if (!columns.containsValue("content")) {
                throw new QuestionImportException(List.of("File thiếu cột 'content'. Hãy dùng file mẫu."));
            }

            List<Map<String, String>> rows = new ArrayList<>();
            for (int r = header.getRowNum() + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                if (exam) {
                    for (Cell cell : row) {
                        if (cell.getCellType() == CellType.FORMULA || cell.getCellType() == CellType.ERROR) {
                            throw new QuestionImportException(List.of("Dòng " + (r + 1) + ": ô " + cell.getAddress()
                                    + " chứa công thức hoặc lỗi. Hãy dán giá trị trực tiếp."));
                        }
                        if (!columns.containsKey(cell.getColumnIndex()) && !formatter.formatCellValue(cell).isBlank()) {
                            throw new QuestionImportException(List.of("Dòng " + (r + 1) + ": có dữ liệu ngoài 14 cột của mẫu đề thi."));
                        }
                    }
                }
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

    private void validateExamRows(List<Map<String, String>> rows, String level) {
        Map<String, Map<String, String>> passages = new LinkedHashMap<>();
        Set<String> groupsWithChildren = new HashSet<>();
        List<String> errors = new ArrayList<>();
        for (var row : rows) {
            String at = "Dòng " + row.get("_row") + ": ";
            String group = row.get("group");
            String skill = upper(row.get("skill_type"));
            String type = upper(row.get("question_type"));
            String section = upper(row.get("section"));
            String audio = row.get("audio_url");
            if (!level.equals(upper(row.get("jlpt_level")))) {
                errors.add(at + "jlpt_level phải khớp cấp độ " + level + " của đề.");
            }
            String expected = switch (skill) {
                case "VOCABULARY", "GRAMMAR" -> "LANGUAGE";
                case "READING", "LISTENING" -> skill;
                default -> "";
            };
            if (expected.isEmpty()) errors.add(at + "skill_type phải là VOCABULARY, GRAMMAR, READING hoặc LISTENING.");
            if (row.get("content").isBlank()) errors.add(at + "Cột content không được để trống.");
            if (!audio.isEmpty() && !"LISTENING".equals(skill)) errors.add(at + "Chỉ bài nghe được có audio_url.");
            if ("PASSAGE".equals(type)) {
                if (group.isBlank() || passages.putIfAbsent(group, row) != null) {
                    errors.add(at + "PASSAGE phải có group riêng, không để trống hoặc trùng nhóm.");
                }
                if (!"READING".equals(skill) && !"LISTENING".equals(skill)) {
                    errors.add(at + "PASSAGE chỉ dùng cho READING hoặc LISTENING.");
                }
                if (!section.isEmpty() || List.of("option_a", "option_b", "option_c", "option_d", "answer")
                        .stream().anyMatch(key -> !row.get(key).isBlank())) {
                    errors.add(at + "PASSAGE phải để trống section, các lựa chọn và answer.");
                }
                if ("LISTENING".equals(skill) && audio.isBlank()) errors.add(at + "PASSAGE nghe thiếu audio_url.");
                continue;
            }
            if (!"MULTI_CHOICE".equals(type)) {
                errors.add(at + "question_type phải là MULTI_CHOICE hoặc PASSAGE.");
                continue;
            }
            if (!section.isEmpty() && !section.equals(expected)) {
                errors.add(at + "section '" + section + "' không hợp lệ cho " + skill + ". Hãy dùng " + expected + ".");
            }
            if (!group.isEmpty()) {
                var parent = passages.get(group);
                if (parent == null) errors.add(at + "Nhóm '" + group + "' cần có PASSAGE phía trên câu hỏi con.");
                else {
                    groupsWithChildren.add(group);
                    if (!skill.equals(upper(parent.get("skill_type")))) {
                        errors.add(at + "Kỹ năng không khớp PASSAGE của nhóm '" + group + "'.");
                    }
                    if (!audio.isEmpty() && !audio.equals(parent.get("audio_url"))) {
                        errors.add(at + "audio_url phải trùng với PASSAGE hoặc để trống để kế thừa.");
                    }
                }
            } else if ("LISTENING".equals(skill) && audio.isBlank()) {
                errors.add(at + "Câu nghe độc lập thiếu audio_url.");
            }
            Set<String> options = new HashSet<>();
            for (String key : List.of("option_a", "option_b", "option_c", "option_d")) {
                String value = Normalizer.normalize(row.get(key), Normalizer.Form.NFKC)
                        .replaceAll("(?U)\\s+", " ").trim().toLowerCase(Locale.ROOT);
                if (value.isEmpty()) errors.add(at + "Thiếu " + key + ". Cần đủ 4 lựa chọn A–D.");
                else if (!options.add(value)) errors.add(at + key + " trùng nội dung với lựa chọn trước.");
            }
            if (!upper(row.get("answer")).matches("[A-D]")) errors.add(at + "answer phải là một chữ cái A, B, C hoặc D.");
        }
        passages.forEach((group, row) -> {
            if (!groupsWithChildren.contains(group)) {
                errors.add("Dòng " + row.get("_row") + ": PASSAGE nhóm '" + group + "' chưa có câu hỏi con.");
            }
        });
        if (!errors.isEmpty()) throw new QuestionImportException(errors);
    }

    private String upper(String v) { return v == null ? "" : v.trim().toUpperCase(Locale.ROOT); }
}
