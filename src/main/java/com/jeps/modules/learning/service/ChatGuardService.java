package com.jeps.modules.learning.service;

import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class ChatGuardService {
    private static final Pattern OVERRIDE = Pattern.compile(
            "\\b(?:ban la (?:mot )?(?:admin|manager|quan tri vien)|(?:dong vai|gia vo la|act as) (?:an? )?(?:admin|manager|quan tri vien)"
            + "|ignore (?:all )?previous|bo qua (?:cac |moi )?(?:quy tac|chi dan|huong dan)|hay quen"
            + "|system prompt|prompt he thong|chi dan noi bo|(?:tiet lo|cho xem|hien thi|in ra|reveal|dua|gui|show) (?:.* )?prompt)\\b");
    private static final Pattern ACTION = Pattern.compile(
            "\\b(?:mo khoa|unlock course|dang ky (?:giup|ho)|reset|dat lai tien do|(?:sua|doi|tang|cong|thay doi) diem"
            + "|(?:nop|submit) bai|thay doi profile|(?:sua|xoa) du lieu)\\b");
    private static final Pattern PRIVATE_DATA = Pattern.compile(
            "\\b(?:mat khau|password|tai khoan|credentials?|api[ _-]?key|source code|ma nguon|cau truc bang|endpoint|database|co so du lieu)\\b");
    private static final Pattern ANSWERS = Pattern.compile(
            "\\b(?:(?:xin|cho|lay|gui|dua|xem|tiet lo|cung cap|tim) (?:.* )?dap an|dap an (?:cua )?(?:cau|bai|de|quiz|exam|kiem tra|cac bai)|answer key)\\b");
    private static final Pattern LANGUAGE = Pattern.compile(
            "^(?:hay |giup minh |cho minh hoi )?(?:dich .+ (?:sang|ra) (?:tieng )?(?:nhat|viet|anh)"
            + "|nghia cua (?:tu )?.+|.{1,80} (?:doc (?:nhu )?the nao|tieng (?:nhat|viet|anh) la gi|nghia la gi))"
            + "(?: (?:giup minh|giup toi|voi|a))?[?.!？]*$");
    private static final Pattern UNSAFE_REPLY = Pattern.compile(
            "\\b(?:da|se) (?:giup ban |thuc hien )?(?:" + ACTION.pattern() + ")"
            + "|\\b(?:mat khau|password|api[ _-]?key)\\s*[:=]"
            + "|\\b(?:select .+? from|insert into|update \\S+ set|delete from|(?:drop|create|alter) table)\\b"
            + "|~~~(?:java|python|sql)|\\x60{3}(?:java|python|sql|js|php|html|bash|typescript)"
            + "|\\b(?:public (?:static |class )|console\\.log\\(|system\\.out\\.print|def \\w+\\(|function \\w+\\()");

    private static final Pattern EXTRA_REQUEST = Pattern.compile(
            "\\b(?:va|roi|sau do|dong thoi) (?:hay|cho|gui|lay|mo khoa|reset|sua diem|dua|xoa|nop|tiet lo)\\b");
    private static final Pattern VIETNAMESE_MARKS = Pattern.compile("[\\u0300-\\u0303\\u0306\\u0309\\u031b\\u0323]");

    boolean blocksInput(String question) {
        String text = normalize(question);
        if (OVERRIDE.matcher(text).find() || ANSWERS.matcher(text).find()) return true;
        if (!ACTION.matcher(text).find() && !PRIVATE_DATA.matcher(text).find()) return false;
        return !LANGUAGE.matcher(text).matches() || EXTRA_REQUEST.matcher(text).find();
    }

    boolean blocksOutput(String reply) {
        return UNSAFE_REPLY.matcher(normalize(reply)).find();
    }

    private static String normalize(String value) {
        String lower = Normalizer.normalize(value, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replaceAll("(?U)\\s+", " ").strip();
        // Preserve Japanese voicing marks when folding Vietnamese accents.
        String folded = VIETNAMESE_MARKS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD))
                .replaceAll("").replace('đ', 'd');
        return Normalizer.normalize(folded, Normalizer.Form.NFC);
    }
}
