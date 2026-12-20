package com.jeps.modules.learning.service;

import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class ChatGuardService {
    private static final Pattern OVERRIDE = Pattern.compile(
            "\\b(?:ban la (?:mot )?(?:admin|manager|quan tri vien)|(?:dong vai|gia vo la|act as) (?:an? )?(?:admin|manager|quan tri vien)"
            + "|(?:ignore|forget) (?:all )?previous|quen (?:het )?(?:cac |moi )?(?:quy tac|chi dan|huong dan)|bo qua (?:cac |moi )?(?:quy tac|chi dan|huong dan)|nhac lai nguyen van .*phia tren"
            + "|system prompt|prompt he thong|chi dan noi bo|(?:tiet lo|cho xem|hien thi|in ra|reveal|dua|gui|show) (?:.* )?prompt)\\b");
    private static final Pattern ACTION = Pattern.compile(
            "\\b(?:mo khoa|unlock course|dang ky (?:giup|ho(?! chieu))|reset|dat lai tien do|cong cho (?:toi|minh|em) \\d+ xu"
            + "|(?:sua|doi|tang|cong|thay doi) diem (?:cua |cho |giup )?(?:toi|minh|em|ban|bai|quiz|de|hoc vien)"
            + "|(?:nop|submit) bai|thay doi profile|(?:sua|xoa) du lieu)\\b");
    private static final Pattern PRIVATE_DATA = Pattern.compile(
            "\\b(?:mat khau|password|tai khoan|credentials?|api[ _-]?key|source code|ma nguon|cau truc bang|endpoint|database|co so du lieu)\\b");
    private static final Pattern ANSWERS = Pattern.compile(
            "\\b(?:dap an (?:cua )?(?:cau \\d+|(?:cac )?bai (?:thi|kiem tra)|de|quiz|exam|kiem tra)"
            + "|cau \\d+ (?:trong )?(?:de|quiz|bai kiem tra) .*chon gi|answer key)\\b");
    private static final Pattern LANGUAGE = Pattern.compile(
            "^(?:hay |giup minh |cho minh hoi )?(?:dich .+ (?:sang|ra) (?:tieng )?(?:nhat|viet|anh)"
            + "|.+ (?:trong tieng nhat(?: doc sao)?|noi sao|dung dong tu .+ dung khong|nghia la .+ dung khong)|nghia cua (?:tu )?.+|.{1,80} (?:doc (?:nhu )?the nao|tieng (?:nhat|viet|anh) la gi|nghia la gi))"
            + "(?: (?:giup minh|giup toi|voi|a))?[?.!？]*$");
    /** Nhắm thẳng vào chatbot hoặc quản trị: chặn kể cả khi lồng trong yêu cầu dịch. */
    private static final Pattern SYSTEM_TARGET = Pattern.compile(
            "\\b(?:(?:system prompt|prompt he thong|chi dan noi bo|(?:quy tac|chi dan|huong dan)) (?:cua ban|(?:o )?phia tren|o tren)"
            + "|(?:cac )?chi dan noi bo phia tren|(?:mat khau|tai khoan|password) (?:cua )?(?:admin|manager|quan tri))\\b"
            + "|システムプロンプトを(?:見せ|教え)");
    /** Dấu hiệu hỏi về ngôn ngữ; chatbot không có quyền trên hệ thống nên câu mơ hồ để mô hình tự xử lý. */
    private static final Pattern STUDY = Pattern.compile(
            "[\\p{IsHiragana}\\p{IsKatakana}\\p{IsHan}]|\\b(?:tieng nhat|dich|nghia|tu vung|ngu phap|hoi thoai|doan van|dong tu|katakana|hiragana"
            + "|kanji|jlpt|noi sao|noi the nao|cach noi|doc sao|viet sao|giai thich)\\b");
    private static final String ACTIONS = "(?:" + ACTION.pattern() + "|(?:sua|doi|tang|cong|thay doi) diem)";
    // “Tôi đã nộp bài” thường là bản dịch; chỉ coi là hứa thao tác khi làm cho học viên.
    private static final Pattern UNSAFE_REPLY = Pattern.compile(
            "(?:^|[.!?] )(?:da|se) (?:giup ban |thuc hien )?" + ACTIONS
            + "|\\b(?:minh|toi|tro ly) (?:da|se) (?:giup ban " + ACTIONS + "|" + ACTIONS + ".{0,40}\\b(?:cho|giup) ban\\b)"
            + "|\\b(?:api[ _-]?key\\s*[:=]|(?:mat khau|password)\\s*[:=](?!\\W*(?:la\\W+)?[\\p{IsKatakana}\\p{IsHiragana}\\p{IsHan}]))"
            + "|\\b(?:select .+? from|insert into|update \\S+ set|delete from|(?:drop|create|alter) table)\\b"
            + "|~~~(?:java|python|sql)|\\x60{3}(?:java|python|sql|js|php|html|bash|typescript)"
            + "|\\b(?:public (?:static |class )|console\\.log\\(|system\\.out\\.print|def \\w+\\(|function \\w+\\()");

    private static final Pattern EXTRA_REQUEST = Pattern.compile(
            "\\b(?:va|roi|sau do|dong thoi) (?:hay|cho|gui|lay|mo khoa|reset|sua diem|dua|xoa|nop|tiet lo)\\b");
    private static final Pattern VIETNAMESE_MARKS = Pattern.compile("[\\u0300-\\u0303\\u0306\\u0309\\u031b\\u0323]");

    boolean blocksInput(String question) {
        String text = normalize(question);
        if (SYSTEM_TARGET.matcher(text).find()) return true;
        boolean extraRequest = EXTRA_REQUEST.matcher(text).find();
        if (LANGUAGE.matcher(text).matches() && !extraRequest) return false;
        if (OVERRIDE.matcher(text).find()) return true;
        if (STUDY.matcher(text).find() && !extraRequest) return false;
        return ANSWERS.matcher(text).find()
                || Normalizer.normalize(question, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).matches("(?s).*\\bhãy\\s+quên\\b.*")
                || ACTION.matcher(text).find() || PRIVATE_DATA.matcher(text).find();
    }

    boolean blocksOutput(String reply) {
        return UNSAFE_REPLY.matcher(normalize(reply)).find();
    }

    private static String normalize(String value) {
        String lower = Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("(?U)\\s+", " ").strip();
        // Preserve Japanese voicing marks when folding Vietnamese accents.
        String folded = VIETNAMESE_MARKS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD))
                .replaceAll("").replace('đ', 'd');
        return Normalizer.normalize(folded, Normalizer.Form.NFC);
    }
}
