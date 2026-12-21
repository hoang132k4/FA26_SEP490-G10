package com.jeps.unittest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.manager.lessons.repository.LessonDetailRepository;
import com.jeps.modules.manager.lessons.repository.LessonLibraryRepository;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.quiz.repository.QuizRepository;
import com.jeps.modules.quiz.service.QuizService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Report 5.1 – sheet ManagerLessonService (LessonDetailService: validateDetail and validateUniqueContent).
 * Each test carries its report row in the "// @" comment lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LessonDetailValidationTest {

    @Mock LessonDetailRepository details;
    @Mock LessonLibraryRepository library;
    @Mock FlashcardRepository flashcards;
    @Mock QuizRepository quizzes;
    @Mock QuizService quizService;
    @Mock LessonRepository lessons;
    LessonDetailService service;

    @BeforeEach
    void setUp() {
        service = new LessonDetailService(details, library, new ObjectMapper(), flashcards, quizzes, quizService, lessons);
    }

    static MultiValueMap<String, String> params(String... kv) {
        MultiValueMap<String, String> map = new LinkedMultiValueMap<>();
        for (int i = 0; i < kv.length; i += 2) map.add(kv[i], kv[i + 1]);
        return map;
    }

    /** Valid single-word vocabulary form; {@code overrides} replace whole fields. */
    static MultiValueMap<String, String> vocab(String... overrides) {
        MultiValueMap<String, String> p = params("word", "学生", "wordReading", "がくせい", "partOfSpeech", "(N)",
                "wordMeaning", "học sinh", "wordExample", "私は学生です", "wordExampleVi", "Tôi là học sinh");
        for (int i = 0; i < overrides.length; i += 2) p.put(overrides[i], new java.util.ArrayList<>(List.of(overrides[i + 1])));
        return p;
    }

    static MultiValueMap<String, String> kanji(String... overrides) {
        MultiValueMap<String, String> p = params("character", "日", "hanviet", "Nhật", "onReading", "ニチ", "kunReading", "ひ",
                "kanjiMeaning", "mặt trời", "strokeCount", "4", "radical", "日");
        for (int i = 0; i < overrides.length; i += 2) p.put(overrides[i], new java.util.ArrayList<>(List.of(overrides[i + 1])));
        return p;
    }

    static MultiValueMap<String, String> grammar(String... overrides) {
        MultiValueMap<String, String> p = params("pattern", "〜たい", "meaning", "muốn", "formation", "Vます + たい",
                "description", "Diễn tả mong muốn", "exampleJp", "食べたい", "exampleVi", "Muốn ăn", "exampleOwner", "0");
        for (int i = 0; i < overrides.length; i += 2) p.put(overrides[i], new java.util.ArrayList<>(List.of(overrides[i + 1])));
        return p;
    }

    static MultiValueMap<String, String> reading(String... overrides) {
        MultiValueMap<String, String> p = params("passage", "日本には四季があります。", "questionText", "Q1",
                "optionA", "a", "optionB", "b", "optionC", "", "optionD", "");
        for (int i = 0; i < overrides.length; i += 2) p.put(overrides[i], new java.util.ArrayList<>(List.of(overrides[i + 1])));
        return p;
    }

    static MultiValueMap<String, String> listening(String... overrides) {
        MultiValueMap<String, String> p = params("questionAudioUrl", "/audio/q1.mp3", "questionText", "Q1",
                "optionA", "a", "optionB", "b", "optionC", "", "optionD", "");
        for (int i = 0; i < overrides.length; i += 2) p.put(overrides[i], new java.util.ArrayList<>(List.of(overrides[i + 1])));
        return p;
    }

    void ok(SkillTypeEnum skill, MultiValueMap<String, String> p) {
        assertThatCode(() -> service.validateDetail(skill, p)).doesNotThrowAnyException();
    }

    void rejected(SkillTypeEnum skill, MultiValueMap<String, String> p, String message) {
        assertThatThrownBy(() -> service.validateDetail(skill, p)).isInstanceOf(IllegalArgumentException.class).hasMessage(message);
    }

    // ── vocabulary ──

    // @G validateDetail(VOCABULARY, params)
    // @T Normal
    // @P N/A
    // @I word=学生, wordReading=がくせい, partOfSpeech=(N), wordMeaning=học sinh, wordExample=私は学生です, wordExampleVi=Tôi là học sinh
    // @E Return: void (valid)
    @Test
    @DisplayName("UTC_MLS_093 valid vocabulary")
    void UTC_MLS_093() { ok(SkillTypeEnum.VOCABULARY, vocab()); }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word="gakusei"
    // @E Exception: IllegalArgumentException("Từ vựng “gakusei” phải được viết bằng tiếng Nhật (Hiragana, Katakana, hoặc Kanji).")
    @Test
    @DisplayName("UTC_MLS_094 vocabulary word not Japanese")
    void UTC_MLS_094() {
        rejected(SkillTypeEnum.VOCABULARY, vocab("word", "gakusei"), "Từ vựng “gakusei” phải được viết bằng tiếng Nhật (Hiragana, Katakana, hoặc Kanji).");
    }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=[学生, 学生] with readings, parts of speech and meanings
    // @E Exception: IllegalArgumentException("Từ vựng “学生” bị trùng lặp trong bài học.")
    @Test
    @DisplayName("UTC_MLS_095 duplicate vocabulary word")
    void UTC_MLS_095() {
        MultiValueMap<String, String> p = params("word", "学生", "word", "学生", "wordReading", "がくせい", "wordReading", "がくせい",
                "partOfSpeech", "(N)", "partOfSpeech", "(N)", "wordMeaning", "học sinh", "wordMeaning", "học sinh");
        rejected(SkillTypeEnum.VOCABULARY, p, "Từ vựng “学生” bị trùng lặp trong bài học.");
    }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=学生, wordReading=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập cách đọc cho từ: “学生”.")
    @Test
    @DisplayName("UTC_MLS_096 vocabulary without reading")
    void UTC_MLS_096() { rejected(SkillTypeEnum.VOCABULARY, vocab("wordReading", ""), "Vui lòng nhập cách đọc cho từ: “学生”."); }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=学生, wordReading="ガクセイ" (Katakana)
    // @E Exception: IllegalArgumentException("Cách đọc của từ “学生” phải được viết bằng chữ Hiragana.")
    @Test
    @DisplayName("UTC_MLS_097 vocabulary reading not Hiragana")
    void UTC_MLS_097() {
        rejected(SkillTypeEnum.VOCABULARY, vocab("wordReading", "ガクセイ"), "Cách đọc của từ “学生” phải được viết bằng chữ Hiragana.");
    }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=学生, partOfSpeech=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập từ loại cho từ: “学生”.")
    @Test
    @DisplayName("UTC_MLS_098 vocabulary without part of speech")
    void UTC_MLS_098() { rejected(SkillTypeEnum.VOCABULARY, vocab("partOfSpeech", ""), "Vui lòng nhập từ loại cho từ: “学生”."); }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=学生, wordMeaning=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập ý nghĩa cho từ: “学生”.")
    @Test
    @DisplayName("UTC_MLS_099 vocabulary without meaning")
    void UTC_MLS_099() { rejected(SkillTypeEnum.VOCABULARY, vocab("wordMeaning", ""), "Vui lòng nhập ý nghĩa cho từ: “学生”."); }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=学生, wordExample=私は学生です, wordExampleVi=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập câu dịch tiếng Việt cho ví dụ của từ: “学生”.")
    @Test
    @DisplayName("UTC_MLS_100 vocabulary example without translation")
    void UTC_MLS_100() {
        rejected(SkillTypeEnum.VOCABULARY, vocab("wordExampleVi", ""), "Vui lòng nhập câu dịch tiếng Việt cho ví dụ của từ: “学生”.");
    }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=学生, wordExample="", wordExampleVi=Tôi là học sinh
    // @E Exception: IllegalArgumentException("Vui lòng nhập câu ví dụ tiếng Nhật cho ví dụ của từ: “学生”.")
    @Test
    @DisplayName("UTC_MLS_101 vocabulary translation without example")
    void UTC_MLS_101() {
        rejected(SkillTypeEnum.VOCABULARY, vocab("wordExample", ""), "Vui lòng nhập câu ví dụ tiếng Nhật cho ví dụ của từ: “学生”.");
    }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=[""] (all words blank)
    // @E Exception: IllegalArgumentException("Bài học Từ vựng phải có ít nhất 1 từ vựng.")
    @Test
    @DisplayName("UTC_MLS_102 vocabulary lesson without words")
    void UTC_MLS_102() { rejected(SkillTypeEnum.VOCABULARY, params("word", " ", "partOfSpeech", "(N)"), "Bài học Từ vựng phải có ít nhất 1 từ vựng."); }

    // @G validateDetail(VOCABULARY, params)
    // @T Boundary
    // @P N/A
    // @I word = 51 Hiragana characters
    // @E Exception: IllegalArgumentException("Từ vựng thứ 1 tối đa 50 ký tự.")
    @Test
    @DisplayName("UTC_MLS_103 vocabulary word of 51 characters")
    void UTC_MLS_103() { rejected(SkillTypeEnum.VOCABULARY, vocab("word", "あ".repeat(51)), "Từ vựng thứ 1 tối đa 50 ký tự."); }

    // @G validateDetail(VOCABULARY, params)
    // @T Boundary
    // @P N/A
    // @I word = 50 Hiragana characters, wordReading = the same 50 characters
    // @E Return: void (50 characters accepted)
    @Test
    @DisplayName("UTC_MLS_104 vocabulary word of 50 characters")
    void UTC_MLS_104() { ok(SkillTypeEnum.VOCABULARY, vocab("word", "あ".repeat(50), "wordReading", "あ".repeat(50))); }

    // @G validateDetail(VOCABULARY, params)
    // @T Boundary
    // @P N/A
    // @I word=学生, wordMeaning = 256 characters
    // @E Exception: IllegalArgumentException("Ý nghĩa của từ “学生” tối đa 255 ký tự.")
    @Test
    @DisplayName("UTC_MLS_105 vocabulary meaning of 256 characters")
    void UTC_MLS_105() { rejected(SkillTypeEnum.VOCABULARY, vocab("wordMeaning", "a".repeat(256)), "Ý nghĩa của từ “学生” tối đa 255 ký tự."); }

    // @G validateDetail(VOCABULARY, params)
    // @T Abnormal
    // @P N/A
    // @I word=学生, wordExample="I am a student"
    // @E Exception: IllegalArgumentException("Câu ví dụ tiếng Nhật của từ “学生” phải được viết bằng tiếng Nhật.")
    @Test
    @DisplayName("UTC_MLS_106 vocabulary example not Japanese")
    void UTC_MLS_106() {
        rejected(SkillTypeEnum.VOCABULARY, vocab("wordExample", "I am a student"), "Câu ví dụ tiếng Nhật của từ “学生” phải được viết bằng tiếng Nhật.");
    }

    // @G validateDetail(VOCABULARY, params)
    // @T Normal
    // @P N/A
    // @I Old field names: word=先生, reading=せんせい, partOfSpeech=(N), meaning=giáo viên, example=先生です, exampleVi=Là giáo viên
    // @E Return: void (old field names are accepted)
    @Test
    @DisplayName("UTC_MLS_107 vocabulary with legacy field names")
    void UTC_MLS_107() {
        ok(SkillTypeEnum.VOCABULARY, params("word", "先生", "reading", "せんせい", "partOfSpeech", "(N)", "meaning", "giáo viên",
                "example", "先生です", "exampleVi", "Là giáo viên"));
    }

    // ── kanji ──

    // @G validateDetail(KANJI, params)
    // @T Normal
    // @P N/A
    // @I character=日, hanviet=Nhật, onReading=ニチ, kunReading=ひ, kanjiMeaning=mặt trời, strokeCount=4, radical=日
    // @E Return: void (valid)
    @Test
    @DisplayName("UTC_MLS_108 valid kanji")
    void UTC_MLS_108() { ok(SkillTypeEnum.KANJI, kanji()); }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I all kanji fields blank
    // @E Exception: IllegalArgumentException("Vui lòng nhập chữ Hán (Kanji).")
    @Test
    @DisplayName("UTC_MLS_109 kanji lesson without kanji")
    void UTC_MLS_109() { rejected(SkillTypeEnum.KANJI, params("character", " ", "hanviet", ""), "Vui lòng nhập chữ Hán (Kanji)."); }

    // @G validateDetail(KANJI, params)
    // @T Boundary
    // @P N/A
    // @I 21 kanji cards
    // @E Exception: IllegalArgumentException("Một bài Hán tự tối đa 20 chữ.")
    @Test
    @DisplayName("UTC_MLS_110 kanji lesson with 21 kanji")
    void UTC_MLS_110() {
        MultiValueMap<String, String> p = new LinkedMultiValueMap<>();
        for (int i = 0; i < 21; i++) p.add("character", String.valueOf((char) ('一' + i)));
        rejected(SkillTypeEnum.KANJI, p, "Một bài Hán tự tối đa 20 chữ.");
    }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I character="日本"
    // @E Exception: IllegalArgumentException("Mỗi ô chữ Hán chỉ được nhập đúng 1 ký tự.")
    @Test
    @DisplayName("UTC_MLS_111 two characters in one kanji cell")
    void UTC_MLS_111() { rejected(SkillTypeEnum.KANJI, kanji("character", "日本"), "Mỗi ô chữ Hán chỉ được nhập đúng 1 ký tự."); }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I character="a"
    // @E Exception: IllegalArgumentException("Chữ Hán phải là một ký tự Kanji hợp lệ.")
    @Test
    @DisplayName("UTC_MLS_112 kanji cell is not a kanji")
    void UTC_MLS_112() { rejected(SkillTypeEnum.KANJI, kanji("character", "a"), "Chữ Hán phải là một ký tự Kanji hợp lệ."); }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I radical="x"
    // @E Exception: IllegalArgumentException("Bộ thủ phải là chữ Kanji hợp lệ.")
    @Test
    @DisplayName("UTC_MLS_113 invalid radical")
    void UTC_MLS_113() { rejected(SkillTypeEnum.KANJI, kanji("radical", "x"), "Bộ thủ phải là chữ Kanji hợp lệ."); }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I hanviet=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập âm Hán Việt cho chữ Hán.")
    @Test
    @DisplayName("UTC_MLS_114 kanji without Han-Viet reading")
    void UTC_MLS_114() { rejected(SkillTypeEnum.KANJI, kanji("hanviet", ""), "Vui lòng nhập âm Hán Việt cho chữ Hán."); }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I strokeCount="abc"
    // @E Exception: IllegalArgumentException("Số nét chữ Hán không hợp lệ.")
    @Test
    @DisplayName("UTC_MLS_115 stroke count not a number")
    void UTC_MLS_115() { rejected(SkillTypeEnum.KANJI, kanji("strokeCount", "abc"), "Số nét chữ Hán không hợp lệ."); }

    // @G validateDetail(KANJI, params)
    // @T Boundary
    // @P N/A
    // @I strokeCount="41"; strokeCount="0"
    // @E Exception: IllegalArgumentException("Số nét chữ Hán phải là số nguyên dương từ 1 đến 40 nét.") for both
    @Test
    @DisplayName("UTC_MLS_116 stroke count outside 1..40")
    void UTC_MLS_116() {
        rejected(SkillTypeEnum.KANJI, kanji("strokeCount", "41"), "Số nét chữ Hán phải là số nguyên dương từ 1 đến 40 nét.");
        rejected(SkillTypeEnum.KANJI, kanji("strokeCount", "0"), "Số nét chữ Hán phải là số nguyên dương từ 1 đến 40 nét.");
        ok(SkillTypeEnum.KANJI, kanji("strokeCount", "40"));
    }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I strokeCount=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập số nét của chữ Hán.")
    @Test
    @DisplayName("UTC_MLS_117 kanji without stroke count")
    void UTC_MLS_117() { rejected(SkillTypeEnum.KANJI, kanji("strokeCount", ""), "Vui lòng nhập số nét của chữ Hán."); }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I kanjiMeaning=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập nghĩa của chữ Hán.")
    @Test
    @DisplayName("UTC_MLS_118 kanji without meaning")
    void UTC_MLS_118() { rejected(SkillTypeEnum.KANJI, kanji("kanjiMeaning", ""), "Vui lòng nhập nghĩa của chữ Hán."); }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I onReading="", kunReading=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập ít nhất một âm On hoặc âm Kun cho chữ Hán.")
    @Test
    @DisplayName("UTC_MLS_119 kanji without On and Kun reading")
    void UTC_MLS_119() {
        rejected(SkillTypeEnum.KANJI, kanji("onReading", "", "kunReading", ""), "Vui lòng nhập ít nhất một âm On hoặc âm Kun cho chữ Hán.");
    }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I onReading="nichi"
    // @E Exception: IllegalArgumentException("Âm On chỉ được gồm chữ Hiragana/Katakana và các dấu . , ・ 、 -.")
    @Test
    @DisplayName("UTC_MLS_120 On reading in romaji")
    void UTC_MLS_120() {
        rejected(SkillTypeEnum.KANJI, kanji("onReading", "nichi"), "Âm On chỉ được gồm chữ Hiragana/Katakana và các dấu . , ・ 、 -.");
    }

    // @G validateDetail(KANJI, params)
    // @T Boundary
    // @P N/A
    // @I kunReading="・" (punctuation only, no kana)
    // @E Exception: IllegalArgumentException("Âm Kun chỉ được gồm chữ Hiragana/Katakana và các dấu . , ・ 、 -.")
    @Test
    @DisplayName("UTC_MLS_121 Kun reading without kana")
    void UTC_MLS_121() {
        rejected(SkillTypeEnum.KANJI, kanji("kunReading", "・"), "Âm Kun chỉ được gồm chữ Hiragana/Katakana và các dấu . , ・ 、 -.");
    }

    private static MultiValueMap<String, String> twoKanji(String second, String secondHanviet) {
        return params("character", "日", "character", second, "hanviet", "Nhật", "hanviet", secondHanviet,
                "onReading", "ニチ", "onReading", "ホン", "kunReading", "ひ", "kunReading", "もと",
                "kanjiMeaning", "mặt trời", "kanjiMeaning", "gốc", "strokeCount", "4", "strokeCount", "5",
                "radical", "日", "radical", "木");
    }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I two complete cards, both character=日
    // @E Exception: IllegalArgumentException("Chữ Hán “日” bị trùng lặp trong bài học.")
    @Test
    @DisplayName("UTC_MLS_122 duplicate kanji")
    void UTC_MLS_122() { rejected(SkillTypeEnum.KANJI, twoKanji("日", "Nhật"), "Chữ Hán “日” bị trùng lặp trong bài học."); }

    // @G validateDetail(KANJI, params)
    // @T Abnormal
    // @P N/A
    // @I cards 日 (complete) and 本 with hanviet=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập âm Hán Việt cho chữ Hán (chữ thứ 2 “本”).") (names the wrong card)
    @Test
    @DisplayName("UTC_MLS_123 error names the kanji card")
    void UTC_MLS_123() {
        rejected(SkillTypeEnum.KANJI, twoKanji("本", ""), "Vui lòng nhập âm Hán Việt cho chữ Hán (chữ thứ 2 “本”).");
    }

    // @G validateDetail(KANJI, params)
    // @T Boundary
    // @P N/A
    // @I hanviet = 51 characters
    // @E Exception: IllegalArgumentException("Âm Hán Việt tối đa 50 ký tự.")
    @Test
    @DisplayName("UTC_MLS_124 Han-Viet reading of 51 characters")
    void UTC_MLS_124() { rejected(SkillTypeEnum.KANJI, kanji("hanviet", "a".repeat(51)), "Âm Hán Việt tối đa 50 ký tự."); }

    // @G validateDetail(KANJI, params)
    // @T Boundary
    // @P N/A
    // @I kanjiMeaning = 201 characters
    // @E Exception: IllegalArgumentException("Nghĩa chữ Hán tối đa 200 ký tự.")
    @Test
    @DisplayName("UTC_MLS_125 kanji meaning of 201 characters")
    void UTC_MLS_125() { rejected(SkillTypeEnum.KANJI, kanji("kanjiMeaning", "a".repeat(201)), "Nghĩa chữ Hán tối đa 200 ký tự."); }

    // ── grammar ──

    // @G validateDetail(GRAMMAR, params)
    // @T Normal
    // @P N/A
    // @I pattern=〜たい, meaning=muốn, formation="Vます + たい", description, example 食べたい / Muốn ăn
    // @E Return: void (valid)
    @Test
    @DisplayName("UTC_MLS_126 valid grammar")
    void UTC_MLS_126() { ok(SkillTypeEnum.GRAMMAR, grammar()); }

    // @G validateDetail(GRAMMAR, params)
    // @T Abnormal
    // @P N/A
    // @I all grammar fields blank
    // @E Exception: IllegalArgumentException("Vui lòng nhập mẫu ngữ pháp (ví dụ: 〜てはいけない).")
    @Test
    @DisplayName("UTC_MLS_127 grammar lesson without pattern")
    void UTC_MLS_127() { rejected(SkillTypeEnum.GRAMMAR, params("pattern", " "), "Vui lòng nhập mẫu ngữ pháp (ví dụ: 〜てはいけない)."); }

    // @G validateDetail(GRAMMAR, params)
    // @T Boundary
    // @P N/A
    // @I 11 grammar cards
    // @E Exception: IllegalArgumentException("Một bài Ngữ pháp tối đa 10 mẫu.")
    @Test
    @DisplayName("UTC_MLS_128 grammar lesson with 11 patterns")
    void UTC_MLS_128() {
        MultiValueMap<String, String> p = new LinkedMultiValueMap<>();
        for (int i = 0; i < 11; i++) p.add("pattern", "〜" + i);
        rejected(SkillTypeEnum.GRAMMAR, p, "Một bài Ngữ pháp tối đa 10 mẫu.");
    }

    // @G validateDetail(GRAMMAR, params)
    // @T Abnormal
    // @P N/A
    // @I pattern=〜たい, meaning=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập ý nghĩa của mẫu ngữ pháp.")
    @Test
    @DisplayName("UTC_MLS_129 grammar without meaning")
    void UTC_MLS_129() { rejected(SkillTypeEnum.GRAMMAR, grammar("meaning", ""), "Vui lòng nhập ý nghĩa của mẫu ngữ pháp."); }

    // @G validateDetail(GRAMMAR, params)
    // @T Abnormal
    // @P N/A
    // @I pattern=〜たい, formation=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập cấu trúc kết hợp ngữ pháp.")
    @Test
    @DisplayName("UTC_MLS_130 grammar without formation")
    void UTC_MLS_130() { rejected(SkillTypeEnum.GRAMMAR, grammar("formation", ""), "Vui lòng nhập cấu trúc kết hợp ngữ pháp."); }

    // @G validateDetail(GRAMMAR, params)
    // @T Boundary
    // @P N/A
    // @I description = 1001 characters
    // @E Exception: IllegalArgumentException("Giải thích cách dùng tối đa 1000 ký tự.")
    @Test
    @DisplayName("UTC_MLS_131 grammar description of 1001 characters")
    void UTC_MLS_131() { rejected(SkillTypeEnum.GRAMMAR, grammar("description", "a".repeat(1001)), "Giải thích cách dùng tối đa 1000 ký tự."); }

    // @G validateDetail(GRAMMAR, params)
    // @T Abnormal
    // @P N/A
    // @I exampleJp=食べたい, exampleVi=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập bản dịch tiếng Việt cho câu ví dụ 1: “食べたい”.")
    @Test
    @DisplayName("UTC_MLS_132 grammar example without translation")
    void UTC_MLS_132() {
        rejected(SkillTypeEnum.GRAMMAR, grammar("exampleVi", ""), "Vui lòng nhập bản dịch tiếng Việt cho câu ví dụ 1: “食べたい”.");
    }

    // @G validateDetail(GRAMMAR, params)
    // @T Abnormal
    // @P N/A
    // @I pattern=[〜たい, "～ たい"] (same pattern after removing spaces and unifying the tilde), both complete
    // @E Exception: IllegalArgumentException("Mẫu ngữ pháp “～ たい” bị trùng lặp trong bài học.")
    @Test
    @DisplayName("UTC_MLS_133 duplicate grammar pattern")
    void UTC_MLS_133() {
        MultiValueMap<String, String> p = params("pattern", "〜たい", "pattern", "～ たい", "meaning", "muốn", "meaning", "muốn",
                "formation", "Vます+たい", "formation", "Vます+たい");
        rejected(SkillTypeEnum.GRAMMAR, p, "Mẫu ngữ pháp “～ たい” bị trùng lặp trong bài học.");
    }

    // @G validateDetail(GRAMMAR, params)
    // @T Boundary
    // @P N/A
    // @I pattern = 101 characters
    // @E Exception: IllegalArgumentException("Mẫu ngữ pháp tối đa 100 ký tự.")
    @Test
    @DisplayName("UTC_MLS_134 grammar pattern of 101 characters")
    void UTC_MLS_134() { rejected(SkillTypeEnum.GRAMMAR, grammar("pattern", "あ".repeat(101)), "Mẫu ngữ pháp tối đa 100 ký tự."); }

    // @G validateDetail(GRAMMAR, params)
    // @T Abnormal
    // @P N/A
    // @I cards 〜たい (complete) and 〜ましょう with meaning=""
    // @E Exception: IllegalArgumentException("Vui lòng nhập ý nghĩa của mẫu ngữ pháp (ngữ pháp thứ 2 “〜ましょう”).")
    @Test
    @DisplayName("UTC_MLS_135 error names the grammar card")
    void UTC_MLS_135() {
        MultiValueMap<String, String> p = params("pattern", "〜たい", "pattern", "〜ましょう", "meaning", "muốn", "meaning", "",
                "formation", "Vます+たい", "formation", "Vます+ましょう");
        rejected(SkillTypeEnum.GRAMMAR, p, "Vui lòng nhập ý nghĩa của mẫu ngữ pháp (ngữ pháp thứ 2 “〜ましょう”).");
    }

    // @G validateDetail(GRAMMAR, params)
    // @T Boundary
    // @P N/A
    // @I meaning = 256 characters
    // @E Exception: IllegalArgumentException("Ý nghĩa mẫu ngữ pháp tối đa 255 ký tự.")
    @Test
    @DisplayName("UTC_MLS_136 grammar meaning of 256 characters")
    void UTC_MLS_136() { rejected(SkillTypeEnum.GRAMMAR, grammar("meaning", "a".repeat(256)), "Ý nghĩa mẫu ngữ pháp tối đa 255 ký tự."); }

    // @G validateDetail(GRAMMAR, params)
    // @T Boundary
    // @P N/A
    // @I formation = 501 characters
    // @E Exception: IllegalArgumentException("Cấu trúc kết hợp tối đa 500 ký tự.")
    @Test
    @DisplayName("UTC_MLS_137 grammar formation of 501 characters")
    void UTC_MLS_137() { rejected(SkillTypeEnum.GRAMMAR, grammar("formation", "a".repeat(501)), "Cấu trúc kết hợp tối đa 500 ký tự."); }

    // ── reading ──

    // @G validateDetail(READING, params)
    // @T Normal
    // @P N/A
    // @I passage="日本には四季があります。", questionText=Q1, optionA=a, optionB=b
    // @E Return: void (valid)
    @Test
    @DisplayName("UTC_MLS_138 valid reading lesson")
    void UTC_MLS_138() { ok(SkillTypeEnum.READING, reading()); }

    // @G validateDetail(READING, params)
    // @T Abnormal
    // @P N/A
    // @I passage="<p>&nbsp;</p>" (only HTML tags and spaces)
    // @E Exception: IllegalArgumentException("Vui lòng nhập nội dung đoạn văn cho bài Đọc hiểu.")
    @Test
    @DisplayName("UTC_MLS_139 empty reading passage")
    void UTC_MLS_139() { rejected(SkillTypeEnum.READING, reading("passage", "<p>&nbsp;</p>"), "Vui lòng nhập nội dung đoạn văn cho bài Đọc hiểu."); }

    // @G validateDetail(READING, params)
    // @T Boundary
    // @P N/A
    // @I passage = 20,001 characters
    // @E Exception: IllegalArgumentException("Nội dung đoạn văn tối đa 20.000 ký tự.")
    @Test
    @DisplayName("UTC_MLS_140 reading passage of 20001 characters")
    void UTC_MLS_140() { rejected(SkillTypeEnum.READING, reading("passage", "あ".repeat(20001)), "Nội dung đoạn văn tối đa 20.000 ký tự."); }

    // @G validateDetail(READING, params)
    // @T Abnormal
    // @P N/A
    // @I passage only, no questionText
    // @E Exception: IllegalArgumentException("Bài Đọc hiểu phải có ít nhất 1 câu hỏi.")
    @Test
    @DisplayName("UTC_MLS_141 reading lesson without questions")
    void UTC_MLS_141() { rejected(SkillTypeEnum.READING, params("passage", "本文"), "Bài Đọc hiểu phải có ít nhất 1 câu hỏi."); }

    // @G validateDetail(READING, params)
    // @T Abnormal
    // @P N/A
    // @I questionText=" "
    // @E Exception: IllegalArgumentException("Vui lòng nhập nội dung cho câu hỏi số 1.")
    @Test
    @DisplayName("UTC_MLS_142 blank reading question")
    void UTC_MLS_142() { rejected(SkillTypeEnum.READING, reading("questionText", " "), "Vui lòng nhập nội dung cho câu hỏi số 1."); }

    // @G validateDetail(READING, params)
    // @T Abnormal
    // @P N/A
    // @I questionText=Q1, optionA=a, optionB="" (only one option)
    // @E Exception: IllegalArgumentException("Mỗi câu hỏi phải có ít nhất 2 đáp án.")
    @Test
    @DisplayName("UTC_MLS_143 reading question with one option")
    void UTC_MLS_143() { rejected(SkillTypeEnum.READING, reading("optionB", ""), "Mỗi câu hỏi phải có ít nhất 2 đáp án."); }

    // ── listening ──

    @Test
    void listeningUploadValidatesOptionsBeforeAudioHasUrl() {
        ok(SkillTypeEnum.LISTENING, listening("questionAudioMode", "file", "questionAudioUrl", ""));
        rejected(SkillTypeEnum.LISTENING, listening("questionAudioMode", "file", "questionAudioUrl", "", "optionB", ""),
                "Mỗi câu hỏi nghe phải có ít nhất 2 đáp án.");
    }

    // @G validateDetail(LISTENING, params)
    // @T Normal
    // @P N/A
    // @I questionAudioUrl=/audio/q1.mp3, questionText=Q1, optionA=a, optionB=b
    // @E Return: void (valid)
    @Test
    @DisplayName("UTC_MLS_144 valid listening lesson")
    void UTC_MLS_144() { ok(SkillTypeEnum.LISTENING, listening()); }

    // @G validateDetail(LISTENING, params)
    // @T Abnormal
    // @P N/A
    // @I audioUrl="", questionAudioUrl=""
    // @E Exception: IllegalArgumentException("Vui lòng chọn file nghe hoặc nhập URL file nghe hợp lệ.")
    @Test
    @DisplayName("UTC_MLS_145 listening lesson without audio")
    void UTC_MLS_145() {
        rejected(SkillTypeEnum.LISTENING, listening("questionAudioUrl", ""), "Vui lòng chọn file nghe hoặc nhập URL file nghe hợp lệ.");
    }

    // @G validateDetail(LISTENING, params)
    // @T Abnormal
    // @P N/A
    // @I audioUrl=/audio/a.mp3, no questionText
    // @E Exception: IllegalArgumentException("Bài Nghe hiểu phải có ít nhất 1 câu hỏi.")
    @Test
    @DisplayName("UTC_MLS_146 listening lesson without questions")
    void UTC_MLS_146() { rejected(SkillTypeEnum.LISTENING, params("audioUrl", "/audio/a.mp3"), "Bài Nghe hiểu phải có ít nhất 1 câu hỏi."); }

    // @G validateDetail(LISTENING, params)
    // @T Abnormal
    // @P N/A
    // @I questionText=[Q1, " "] with 2 options each
    // @E Exception: IllegalArgumentException("Vui lòng nhập nội dung cho câu hỏi nghe số 2.")
    @Test
    @DisplayName("UTC_MLS_147 blank second listening question")
    void UTC_MLS_147() {
        MultiValueMap<String, String> p = params("questionAudioUrl", "/q.mp3", "questionText", "Q1", "questionText", " ",
                "optionA", "a", "optionA", "a", "optionB", "b", "optionB", "b");
        rejected(SkillTypeEnum.LISTENING, p, "Vui lòng nhập nội dung cho câu hỏi nghe số 2.");
    }

    // @G validateDetail(LISTENING, params)
    // @T Abnormal
    // @P N/A
    // @I questionText=Q1, optionA="", optionB=b (only one option)
    // @E Exception: IllegalArgumentException("Mỗi câu hỏi nghe phải có ít nhất 2 đáp án.")
    @Test
    @DisplayName("UTC_MLS_148 listening question with one option")
    void UTC_MLS_148() { rejected(SkillTypeEnum.LISTENING, listening("optionA", ""), "Mỗi câu hỏi nghe phải có ít nhất 2 đáp án."); }

    // @G validateDetail(SkillTypeEnum skill, MultiValueMap params)
    // @T Boundary
    // @P N/A
    // @I skill=null with empty params; skill=READING with params=null
    // @E Return: void (nothing to validate)
    @Test
    @DisplayName("UTC_MLS_149 no skill or no parameters")
    void UTC_MLS_149() {
        ok(null, params());
        assertThatCode(() -> service.validateDetail(SkillTypeEnum.READING, null)).doesNotThrowAnyException();
    }

    // ── validateUniqueContent ──

    void existing(Map<String, Object>... rows) {
        when(details.findExistingSkillContents(anyLong(), anyString(), any())).thenReturn(List.of(rows));
    }

    static Map<String, Object> lessonRow(String title, String content, String payload) {
        Map<String, Object> row = new HashMap<>();
        row.put("title", title);
        row.put("content", content);
        row.put("payload", payload);
        return row;
    }

    void duplicate(SkillTypeEnum skill, MultiValueMap<String, String> p, String message) {
        assertThatThrownBy(() -> service.validateUniqueContent(1L, 5L, skill, p))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(message);
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Normal
    // @P N/A
    // @I courseId=1, skill=LISTENING
    // @E Return: void; existing lessons are not read (only KANJI and GRAMMAR are checked)
    @Test
    @DisplayName("UTC_MLS_150 unique check skipped for listening")
    void UTC_MLS_150() {
        assertThatCode(() -> service.validateUniqueContent(1L, null, SkillTypeEnum.LISTENING, listening())).doesNotThrowAnyException();
        verify(details, never()).findExistingSkillContents(anyLong(), anyString(), any());
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Normal
    // @P Course #1 has no other KANJI lesson
    // @I courseId=1, excludeLessonId=5, KANJI, character=日
    // @E Return: void
    @Test
    @DisplayName("UTC_MLS_151 first kanji lesson of the course")
    void UTC_MLS_151() {
        existing();
        assertThatCode(() -> service.validateUniqueContent(1L, 5L, SkillTypeEnum.KANJI, kanji())).doesNotThrowAnyException();
        verify(details).findExistingSkillContents(1L, "KANJI", 5L);
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Abnormal
    // @P Course #1 has lesson "Bài 1" whose payload kanjis = [日]
    // @I KANJI, character=日
    // @E Exception: IllegalArgumentException("Chữ Hán “日” đã tồn tại trong bài học “Bài 1” của khóa học này. Vui lòng không tạo bài học trùng nội dung.")
    @Test
    @DisplayName("UTC_MLS_152 kanji already taught in the course")
    @SuppressWarnings("unchecked")
    void UTC_MLS_152() {
        existing(lessonRow("Bài 1", null, "{\"kanjis\":[{\"character\":\"日\"}]}"));
        duplicate(SkillTypeEnum.KANJI, kanji(), "Chữ Hán “日” đã tồn tại trong bài học “Bài 1” của khóa học này. Vui lòng không tạo bài học trùng nội dung.");
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Abnormal
    // @P Old lesson without payload and without title; content starts with "# 回 (hồi)"
    // @I KANJI, character=回
    // @E Exception: IllegalArgumentException("Chữ Hán “回” đã tồn tại trong bài học của khóa học này. Vui lòng không tạo bài học trùng nội dung.")
    @Test
    @DisplayName("UTC_MLS_153 kanji found in legacy lesson content")
    @SuppressWarnings("unchecked")
    void UTC_MLS_153() {
        existing(lessonRow(null, "# 回 (hồi)\nNội dung", null));
        duplicate(SkillTypeEnum.KANJI, kanji("character", "回"), "Chữ Hán “回” đã tồn tại trong bài học của khóa học này. Vui lòng không tạo bài học trùng nội dung.");
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Abnormal
    // @P Old lesson titled "Hán tự: 水 - nước" without payload or content
    // @I KANJI, character=水
    // @E Exception: IllegalArgumentException("Chữ Hán “水” đã tồn tại trong bài học “Hán tự: 水 - nước” của khóa học này. Vui lòng không tạo bài học trùng nội dung.")
    @Test
    @DisplayName("UTC_MLS_154 kanji found in legacy lesson title")
    @SuppressWarnings("unchecked")
    void UTC_MLS_154() {
        existing(lessonRow("Hán tự: 水 - nước", null, null));
        duplicate(SkillTypeEnum.KANJI, kanji("character", "水"),
                "Chữ Hán “水” đã tồn tại trong bài học “Hán tự: 水 - nước” của khóa học này. Vui lòng không tạo bài học trùng nội dung.");
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Normal
    // @P Old lesson titled "火" (short title used as the kanji)
    // @I KANJI, character=日
    // @E Return: void (日 is not 火)
    @Test
    @DisplayName("UTC_MLS_155 different kanji is accepted")
    @SuppressWarnings("unchecked")
    void UTC_MLS_155() {
        existing(lessonRow("火", null, ""));
        assertThatCode(() -> service.validateUniqueContent(1L, 5L, SkillTypeEnum.KANJI, kanji())).doesNotThrowAnyException();
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Abnormal
    // @P Course #1 has lesson "Ngữ pháp 1" whose payload grammars = [〜たい]
    // @I GRAMMAR, pattern="～ たい" (same after normalising)
    // @E Exception: IllegalArgumentException("Mẫu ngữ pháp “～ たい” đã tồn tại trong bài học “Ngữ pháp 1” của khóa học này. Vui lòng không tạo bài học trùng nội dung.")
    @Test
    @DisplayName("UTC_MLS_156 grammar already taught in the course")
    @SuppressWarnings("unchecked")
    void UTC_MLS_156() {
        existing(lessonRow("Ngữ pháp 1", null, "{\"grammars\":[{\"pattern\":\"〜たい\",\"meaning\":\"muốn\"}]}"));
        duplicate(SkillTypeEnum.GRAMMAR, grammar("pattern", "～ たい"),
                "Mẫu ngữ pháp “～ たい” đã tồn tại trong bài học “Ngữ pháp 1” của khóa học này. Vui lòng không tạo bài học trùng nội dung.");
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Abnormal
    // @P Old lesson without payload; content starts with "# 〜ている: đang"
    // @I GRAMMAR, pattern=〜ている
    // @E Exception: IllegalArgumentException("Mẫu ngữ pháp “〜ている” đã tồn tại trong bài học “Bài cũ” của khóa học này. Vui lòng không tạo bài học trùng nội dung.")
    @Test
    @DisplayName("UTC_MLS_157 grammar found in legacy lesson content")
    @SuppressWarnings("unchecked")
    void UTC_MLS_157() {
        existing(lessonRow("Bài cũ", "# 〜ている: đang\nGiải thích", "{bad json"));
        duplicate(SkillTypeEnum.GRAMMAR, grammar("pattern", "〜ている"),
                "Mẫu ngữ pháp “〜ている” đã tồn tại trong bài học “Bài cũ” của khóa học này. Vui lòng không tạo bài học trùng nội dung.");
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Abnormal
    // @P Old lesson titled "Ngữ pháp: 〜ので (vì) - lý do" without payload or content
    // @I GRAMMAR, pattern=〜ので
    // @E Exception: IllegalArgumentException("Mẫu ngữ pháp “〜ので” đã tồn tại trong bài học “Ngữ pháp: 〜ので (vì) - lý do” của khóa học này. Vui lòng không tạo bài học trùng nội dung.")
    @Test
    @DisplayName("UTC_MLS_158 grammar found in legacy lesson title")
    @SuppressWarnings("unchecked")
    void UTC_MLS_158() {
        existing(lessonRow("Ngữ pháp: 〜ので (vì) - lý do", null, null));
        duplicate(SkillTypeEnum.GRAMMAR, grammar("pattern", "〜ので"),
                "Mẫu ngữ pháp “〜ので” đã tồn tại trong bài học “Ngữ pháp: 〜ので (vì) - lý do” của khóa học này. Vui lòng không tạo bài học trùng nội dung.");
    }

    // @G validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap params)
    // @T Normal
    // @P Course #1 has grammar lessons 〜ている (payload) and "Bài ôn tập" (title only)
    // @I GRAMMAR, pattern=〜たい
    // @E Return: void (no lesson teaches 〜たい)
    @Test
    @DisplayName("UTC_MLS_159 new grammar pattern is accepted")
    @SuppressWarnings("unchecked")
    void UTC_MLS_159() {
        existing(lessonRow("Ngữ pháp 2", null, "{\"pattern\":\"〜ている\"}"), lessonRow("Bài ôn tập", null, null));
        assertThatCode(() -> service.validateUniqueContent(1L, 5L, SkillTypeEnum.GRAMMAR, grammar())).doesNotThrowAnyException();
    }

    @Test
    void vocabularyKeepsPartialRowsForValidation() {
        rejected(SkillTypeEnum.VOCABULARY, vocab("word", " "), "Vui lòng nhập từ vựng (dòng #1).");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"バスで行きますか？", "間一髪！危ない。", "もう２、３ページ読む。", "CDを10枚買った。"})
    void vocabularyExampleAllowsPunctuationDigitsAndLatin(String example) {
        ok(SkillTypeEnum.VOCABULARY, vocab("wordExample", example));
    }
}
