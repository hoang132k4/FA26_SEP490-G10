package com.jeps.unittest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonDetail;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonStudyView;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LibraryItem;
import com.jeps.modules.manager.lessons.repository.LessonDetailRepository;
import com.jeps.modules.manager.lessons.repository.LessonLibraryRepository;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.quiz.entity.Quiz;
import com.jeps.modules.quiz.repository.QuizRepository;
import com.jeps.modules.quiz.service.QuizService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Report 5.1 – sheet ManagerLessonService (LessonDetailService: study view, detail display, form and save).
 * Each test carries its report row in the "// @" comment lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LessonDetailServiceTest {

    @Mock LessonDetailRepository details;
    @Mock LessonLibraryRepository library;
    @Mock FlashcardRepository flashcards;
    @Mock QuizRepository quizzes;
    @Mock QuizService quizService;
    @Mock LessonRepository lessons;
    final ObjectMapper json = new ObjectMapper();
    LessonDetailService service;

    @BeforeEach
    void setUp() {
        service = new LessonDetailService(details, library, json, flashcards, quizzes, quizService, lessons);
        when(library.findHanvietByCharacter(anyString())).thenReturn("");
        when(library.findVocabularyInfo(anyString())).thenReturn(Map.of());
    }

    @Test
    void batchesMissingReadingsWithoutReplacingProvidedValues() {
        detail(81, "VOCABULARY", null, null, null, """
                {"words":[{"word":"一一"},{"word":"一月"},{"word":"かな"},{"word":"山","hanviet":"SƠN"}]}
                """);
        when(library.findHanvietByCharacters(java.util.Set.of("一", "月"))).thenReturn(Map.of("一", "nhất, nhứt"));
        var words = list(service.findVocabDetail(lesson(81, "Từ", "VOCABULARY")).get("words"));
        assertThat(words).extracting(w -> w.get("hanviet")).containsExactly("NHẤT NHẤT", "NHẤT", "", "SƠN");
        verify(library).findHanvietByCharacters(any());
        verify(library, never()).findHanvietByCharacter(anyString());
    }

    static LessonRow lesson(long id, String title, String skill) {
        return new LessonRow(id, 1L, 1, title, "Mô tả bài", "Nội dung bài", "Chương 1", 30, false, LessonStatusEnum.ACTIVE, skill);
    }

    void detail(long lessonId, String skill, Long entryId, String audio, String body, String payload) {
        when(details.findByLessonId(lessonId)).thenReturn(Optional.of(new LessonDetail(lessonId, skill, entryId, audio, body, payload)));
    }

    static Map<String, Object> entry(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) map.put((String) kv[i], kv[i + 1]);
        return map;
    }

    static MultiValueMap<String, String> params(String... kv) {
        MultiValueMap<String, String> map = new LinkedMultiValueMap<>();
        for (int i = 0; i < kv.length; i += 2) map.add(kv[i], kv[i + 1]);
        return map;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> list(Object value) {
        return (List<Map<String, Object>>) value;
    }

    // ── buildLessonStudyView ──

    @Test
    void learnerSeesPublishedQuizzesAndManagerAlsoSeesDrafts() {
        when(quizzes.findAllByLessonId(1L)).thenReturn(List.of(
                Quiz.builder().quizId(1L).status("DRAFT").build(),
                Quiz.builder().quizId(2L).status("INACTIVE").build(),
                Quiz.builder().quizId(3L).status("ACTIVE").ownerUserId(5L).build(),
                Quiz.builder().quizId(4L).status("PUBLISHED").build()));
        when(lessons.findById(1L)).thenReturn(java.util.Optional.of(lesson(1, "Test", "KANJI")));
        assertThat(service.buildLessonStudyView(1L).practiceQuizzes())
                .extracting(v -> v.exercise().getQuizId()).containsExactly(4L);
        assertThat(service.buildLessonStudyView(lesson(1, "Test", "KANJI")).practiceQuizzes())
                .extracting(v -> v.exercise().getQuizId()).containsExactly(1L, 2L, 4L);
    }

    // @G buildLessonStudyView(long lessonId)
    // @T Abnormal
    // @P Lesson id=999 does not exist
    // @I lessonId = 999
    // @E Return: null (no flashcard, quiz or detail is read)
    @Test
    @DisplayName("UTC_MLS_034 study view of a missing lesson")
    void UTC_MLS_034() {
        assertThat(service.buildLessonStudyView(999L)).isNull();
        verifyNoInteractions(flashcards, quizzes, details);
    }

    // @G buildLessonStudyView(long lessonId)
    // @T Normal
    // @P Lesson #1 KANJI "Hán tự: 回 (Hồi) - xoay"; 1 official + 1 personal flashcard; 1 quiz #3; library kanji 回 (hanviet "HỒI, hối", on "カイ;エ", kun "まわ.る", 6 strokes, words "今回")
    // @I lessonId = 1
    // @E Return: LessonStudyView(skillLabel="Hán tự", 1 flashcard (personal card removed), 1 practice quiz, kanjiDetail character="回", hanviet="HỒI", onReading="カイ、エ", kunReading="まわ・る", strokeCount=6, compounds=[今回 こんかい "lần này"])
    @Test
    @DisplayName("UTC_MLS_035 kanji study view")
    void UTC_MLS_035() {
        LessonRow row = lesson(1, "Hán tự: 回 (Hồi) - xoay", "KANJI");
        when(lessons.findById(1L)).thenReturn(Optional.of(row));
        Flashcard official = Flashcard.builder().flashcardId(1L).lessonId(1L).build();
        Flashcard personal = Flashcard.builder().flashcardId(2L).lessonId(1L).creatorId(7L).creatorRole("LEARNER").build();
        when(flashcards.findByLessonId(1L)).thenReturn(List.of(official, personal));
        when(quizzes.findAllByLessonId(1L)).thenReturn(List.of(Quiz.builder().quizId(3L).lessonId(1L).build()));
        when(quizService.getQuestionsForQuiz(3L)).thenReturn(List.of());
        when(library.findKanjiByCharacter("回")).thenReturn(Optional.of(entry("hanviet", "HỒI, hối", "on_reading", "カイ;エ",
                "kun_reading", "まわ.る", "stroke_count", 6, "radical", "囗", "meaning", "xoay", "words", "今回")));
        when(library.findVocabularyInfo("今回")).thenReturn(Map.of("reading", "こんかい", "meaning", "lần này"));

        LessonStudyView view = service.buildLessonStudyView(1L);

        assertThat(view.skillLabel()).isEqualTo("Hán tự");
        assertThat(view.flashcards()).containsExactly(official);
        assertThat(view.practiceQuizzes()).hasSize(1);
        Map<String, Object> kanji = view.kanjiDetail();
        assertThat(kanji).containsEntry("character", "回").containsEntry("hanviet", "HỒI")
                .containsEntry("onReading", "カイ、エ").containsEntry("kunReading", "まわ・る").containsEntry("strokeCount", 6)
                .doesNotContainKey("libraryWords");
        assertThat(kanji.get("compounds")).isEqualTo(List.of(Map.of("compoundWord", "今回", "compoundReading", "こんかい", "compoundMeaning", "lần này")));
        assertThat(view.grammarDetail()).isNull();
        assertThat(view.vocabDetail()).isNull();
    }

    // @G buildLessonStudyView(LessonRow lesson)
    // @T Normal
    // @P Lesson #2 READING; lesson_details body="本文です"; payload questions=[{questionText:"Q1", optionA:"a", optionB:"b"}]
    // @I lesson = #2 READING
    // @E Return: readingPassage="本文です"; readingQuestions has 1 row with questionText "Q1"; listeningQuestions empty
    @Test
    @DisplayName("UTC_MLS_036 reading study view")
    void UTC_MLS_036() {
        detail(2, "READING", null, null, "本文です", "{\"questions\":[{\"questionText\":\"Q1\",\"optionA\":\"a\",\"optionB\":\"b\"}]}");
        LessonStudyView view = service.buildLessonStudyView(lesson(2, "Đọc hiểu 1", "READING"));
        assertThat(view.readingPassage()).isEqualTo("本文です");
        assertThat(view.readingQuestions()).hasSize(1);
        assertThat(view.readingQuestions().get(0)).containsEntry("questionText", "Q1");
        assertThat(view.listeningQuestions()).isEmpty();
        assertThat(view.skillLabel()).isEqualTo("Đọc hiểu");
    }

    // @G buildLessonStudyView(LessonRow lesson)
    // @T Boundary
    // @P Lesson #2 READING with content "Nội dung bài"; no lesson_details row
    // @I lesson = #2 READING
    // @E Return: readingPassage="Nội dung bài" (falls back to the lesson content); readingQuestions empty
    @Test
    @DisplayName("UTC_MLS_037 reading passage falls back to lesson content")
    void UTC_MLS_037() {
        LessonStudyView view = service.buildLessonStudyView(lesson(2, "Đọc hiểu 1", "READING"));
        assertThat(view.readingPassage()).isEqualTo("Nội dung bài");
        assertThat(view.readingQuestions()).isEmpty();
    }

    // @G buildLessonStudyView(LessonRow lesson)
    // @T Normal
    // @P Lesson #3 LISTENING; old lesson_details row with audio_url="/uploads/a.mp3" and no payload
    // @I lesson = #3 LISTENING
    // @E Return: listeningQuestions = [{questionAudioUrl: "/uploads/a.mp3"}] (one question built from the old audio)
    @Test
    @DisplayName("UTC_MLS_038 listening study view from legacy audio")
    void UTC_MLS_038() {
        detail(3, "LISTENING", null, "/uploads/a.mp3", null, null);
        LessonStudyView view = service.buildLessonStudyView(lesson(3, "Nghe 1", "LISTENING"));
        assertThat(view.listeningQuestions()).containsExactly(Map.of("questionAudioUrl", "/uploads/a.mp3"));
        assertThat(view.readingPassage()).isEmpty();
    }

    // @G buildLessonStudyView(LessonRow lesson)
    // @T Abnormal
    // @P Lesson #4 VOCABULARY; flashcardRepository and quizRepository throw RuntimeException("db down")
    // @I lesson = #4 VOCABULARY
    // @E Return: LessonStudyView still built with flashcards=[] and practiceQuizzes=[]
    // @E Log Message: "Could not read flashcards for lesson 4", "Could not read practice quizzes for lesson 4"
    @Test
    @DisplayName("UTC_MLS_039 study view survives repository errors")
    void UTC_MLS_039() {
        when(flashcards.findByLessonId(4L)).thenThrow(new RuntimeException("db down"));
        when(quizzes.findAllByLessonId(4L)).thenThrow(new RuntimeException("db down"));
        LessonStudyView view = service.buildLessonStudyView(lesson(4, "Từ vựng 1", "VOCABULARY"));
        assertThat(view).isNotNull();
        assertThat(view.flashcards()).isEmpty();
        assertThat(view.practiceQuizzes()).isEmpty();
        assertThat(view.vocabDetail()).containsEntry("words", List.of());
    }

    // @G buildLessonStudyView(LessonRow lesson)
    // @T Normal
    // @P Lesson #5 GRAMMAR "Ngữ pháp: 〜ている"; grammar library has 〜ている meaning "đang"
    // @I lesson = #5 GRAMMAR
    // @E Return: grammarDetail pattern="〜ている", meaning="đang"; kanjiDetail and vocabDetail are null
    @Test
    @DisplayName("UTC_MLS_040 grammar study view")
    void UTC_MLS_040() {
        when(library.findGrammarByPattern("〜ている")).thenReturn(Optional.of(entry("pattern", "〜ている", "meaning", "đang")));
        LessonStudyView view = service.buildLessonStudyView(lesson(5, "Ngữ pháp: 〜ている", "GRAMMAR"));
        assertThat(view.grammarDetail()).containsEntry("pattern", "〜ている").containsEntry("meaning", "đang");
        assertThat(view.kanjiDetail()).isNull();
        assertThat(view.vocabDetail()).isNull();
    }

    // @G buildLessonStudyView(LessonRow lesson)
    // @T Boundary
    // @P Lesson #6 with skill_type=null
    // @I lesson = #6 (no skill)
    // @E Return: skillLabel="Khác"; kanjiDetail, grammarDetail and vocabDetail are null; lesson_details not read
    @Test
    @DisplayName("UTC_MLS_041 study view of a lesson without skill")
    void UTC_MLS_041() {
        LessonStudyView view = service.buildLessonStudyView(lesson(6, "Bài khác", null));
        assertThat(view.skillLabel()).isEqualTo("Khác");
        assertThat(view.kanjiDetail()).isNull();
        assertThat(view.grammarDetail()).isNull();
        assertThat(view.vocabDetail()).isNull();
        verify(details, never()).findByLessonId(anyLong());
    }

    // ── library ──

    // @G findLibrary(SkillTypeEnum skill, String level, String query) / supportsLibrary(SkillTypeEnum skill)
    // @T Normal
    // @P Vocabulary library returns 1 entry for N5 / "ga"
    // @I skill=VOCABULARY, level="N5", query="ga"; then skill=READING
    // @E Return: VOCABULARY -> the repository list; READING -> [] with no repository call; supportsLibrary true for GRAMMAR, VOCABULARY, KANJI and false for LISTENING, READING
    @Test
    @DisplayName("UTC_MLS_042 library search per skill")
    void UTC_MLS_042() {
        List<LibraryItem> items = new ArrayList<>(List.of(new LibraryItem(1, "学生", "がくせい", "N5", "", "がくせい", "học sinh", "", "")));
        when(library.findVocabularyEntries("N5", "ga")).thenReturn(items);
        assertThat(service.findLibrary(SkillTypeEnum.VOCABULARY, "N5", "ga")).isSameAs(items);
        assertThat(service.findLibrary(SkillTypeEnum.READING, "N5", "ga")).isEmpty();
        verify(library, never()).findGrammarPoints(any(), any());
        assertThat(service.supportsLibrary(SkillTypeEnum.GRAMMAR)).isTrue();
        assertThat(service.supportsLibrary(SkillTypeEnum.KANJI)).isTrue();
        assertThat(service.supportsLibrary(SkillTypeEnum.LISTENING)).isFalse();
        assertThat(service.supportsLibrary(SkillTypeEnum.READING)).isFalse();
    }

    // @G findLibraryTitle(SkillTypeEnum skill, Long entryId)
    // @T Normal
    // @P Kanji library entry #5 has character "回"
    // @I (KANJI, 5); (GRAMMAR, null)
    // @E Return: Optional("回"); Optional.empty() when entryId is null
    @Test
    @DisplayName("UTC_MLS_043 library title")
    void UTC_MLS_043() {
        when(library.findKanjiEntry(5L)).thenReturn(Optional.of(entry("character", "回")));
        assertThat(service.findLibraryTitle(SkillTypeEnum.KANJI, 5L)).contains("回");
        assertThat(service.findLibraryTitle(SkillTypeEnum.GRAMMAR, null)).isEmpty();
    }

    // ── findKanjiDetail ──

    // @G findKanjiDetail(LessonRow lesson)
    // @T Normal
    // @P Payload kanjis=[日 (hanviet Nhật, on "ニチ;ジツ", 4 strokes, compounds [日本 "Nhật Bản"]), 本 (no data, compounds [])]; library: 本 (BẢN, ホン, もと, 5 strokes, words "本当"), 日本 reading にほん, 本当 ほんとう "thật"
    // @I lesson #7 KANJI
    // @E Return: kanjis has 2 cards; 日: hanviet "Nhật", onReading "ニチ、ジツ", compounds [日本 にほん Nhật Bản]; 本: hanviet "BẢN", strokeCount 5, meaning "gốc", compounds from library words [本当 ほんとう thật]; root fields = first card
    @Test
    @DisplayName("UTC_MLS_044 kanji detail from payload with per-kanji compounds")
    void UTC_MLS_044() {
        detail(7, "KANJI", null, null, null, "{\"kanjis\":[{\"character\":\"日\",\"hanviet\":\"Nhật\",\"onReading\":\"ニチ;ジツ\","
                + "\"kunReading\":\"ひ\",\"strokeCount\":\"4\",\"radical\":\"日\",\"kanjiMeaning\":\"mặt trời\","
                + "\"compounds\":[{\"compoundWord\":\"日本\",\"compoundReading\":\"\",\"compoundMeaning\":\"Nhật Bản\"}]},"
                + "{\"character\":\"本\",\"compounds\":[]}]}");
        when(library.findKanjiByCharacter("本")).thenReturn(Optional.of(entry("hanviet", "BẢN", "on_reading", "ホン",
                "kun_reading", "もと", "stroke_count", 5, "radical", "木", "meaning", "gốc", "words", "本当")));
        when(library.findVocabularyInfo("日本")).thenReturn(Map.of("reading", "にほん"));
        when(library.findVocabularyInfo("本当")).thenReturn(Map.of("reading", "ほんとう", "meaning", "thật"));

        Map<String, Object> result = service.findKanjiDetail(lesson(7, "Hán tự 日本", "KANJI"));

        List<Map<String, Object>> cards = list(result.get("kanjis"));
        assertThat(cards).hasSize(2);
        assertThat(cards.get(0)).containsEntry("character", "日").containsEntry("hanviet", "Nhật")
                .containsEntry("onReading", "ニチ、ジツ").containsEntry("strokeCount", "4");
        assertThat(cards.get(0).get("compounds")).isEqualTo(List.of(Map.of("compoundWord", "日本", "compoundReading", "にほん", "compoundMeaning", "Nhật Bản")));
        assertThat(cards.get(1)).containsEntry("hanviet", "BẢN").containsEntry("strokeCount", 5).containsEntry("meaning", "gốc")
                .containsEntry("kunReading", "もと");
        assertThat(cards.get(1).get("compounds")).isEqualTo(List.of(Map.of("compoundWord", "本当", "compoundReading", "ほんとう", "compoundMeaning", "thật")));
        assertThat(result).containsEntry("character", "日");
    }

    // @G findKanjiDetail(LessonRow lesson)
    // @T Normal
    // @P Old lesson "Hán tự: 回 (Hồi) - xoay" without lesson_details; library kanji 回 with words "今回;回数"
    // @I lesson #8 KANJI
    // @E Return: one card character="回" guessed from the title; compounds [今回, 回数] taken from the library words
    @Test
    @DisplayName("UTC_MLS_045 legacy kanji lesson guessed from title")
    void UTC_MLS_045() {
        when(library.findKanjiByCharacter("回")).thenReturn(Optional.of(entry("hanviet", "HỒI", "words", "今回;回数")));
        Map<String, Object> result = service.findKanjiDetail(lesson(8, "Hán tự: 回 (Hồi) - xoay", "KANJI"));
        assertThat(result).containsEntry("character", "回").containsEntry("hanviet", "HỒI");
        assertThat(list(result.get("compounds"))).extracting(c -> c.get("compoundWord")).containsExactly("今回", "回数");
    }

    // @G findKanjiDetail(LessonRow lesson)
    // @T Normal
    // @P Lesson title "Flashcard: Hán tự bài 1" (no Han character); lesson_details source entry #9 = kanji 水 (THỦY)
    // @I lesson #9 KANJI
    // @E Return: character="水", hanviet="THỦY" taken from the linked library entry; findKanjiByCharacter not called
    @Test
    @DisplayName("UTC_MLS_046 legacy kanji lesson from linked library entry")
    void UTC_MLS_046() {
        detail(9, "KANJI", 9L, null, null, null);
        when(library.findKanjiEntry(9L)).thenReturn(Optional.of(entry("character", "水", "hanviet", "THỦY")));
        Map<String, Object> result = service.findKanjiDetail(lesson(9, "Flashcard: Hán tự bài 1", "KANJI"));
        assertThat(result).containsEntry("character", "水").containsEntry("hanviet", "THỦY");
        verify(library, never()).findKanjiByCharacter(anyString());
    }

    // @G findKanjiDetail(LessonRow lesson)
    // @T Normal
    // @P Old payload: kanjis=[学, 生] without per-kanji compounds; shared compounds [学生, 先生, 日本]
    // @I lesson #10 KANJI
    // @E Return: 学 gets [学生, 日本] (日本 matches no kanji -> first card); 生 gets [学生, 先生]
    @Test
    @DisplayName("UTC_MLS_047 shared compounds split by kanji")
    void UTC_MLS_047() {
        detail(10, "KANJI", null, null, null, "{\"kanjis\":[{\"character\":\"学\"},{\"character\":\"生\"}],\"compounds\":["
                + "{\"word\":\"学生\",\"reading\":\"がくせい\",\"meaning\":\"học sinh\"},"
                + "{\"word\":\"先生\",\"reading\":\"せんせい\",\"meaning\":\"giáo viên\"},"
                + "{\"word\":\"日本\",\"reading\":\"にほん\",\"meaning\":\"Nhật Bản\"}]}");
        List<Map<String, Object>> cards = list(service.findKanjiDetail(lesson(10, "Hán tự 学生", "KANJI")).get("kanjis"));
        assertThat(list(cards.get(0).get("compounds"))).extracting(c -> c.get("compoundWord")).containsExactly("学生", "日本");
        assertThat(list(cards.get(1).get("compounds"))).extracting(c -> c.get("compoundWord")).containsExactly("学生", "先生");
    }

    // @G findKanjiDetail(LessonRow lesson)
    // @T Abnormal
    // @P lesson_details payload is not valid JSON ("{oops"); lesson title "Luyện tập"
    // @I lesson #11 KANJI
    // @E Return: one empty card (character "") and no exception; kanji library not searched
    @Test
    @DisplayName("UTC_MLS_048 malformed kanji payload")
    void UTC_MLS_048() {
        detail(11, "KANJI", null, null, null, "{oops");
        Map<String, Object> result = service.findKanjiDetail(lesson(11, "Luyện tập", "KANJI"));
        assertThat(result).containsEntry("character", "");
        assertThat(list(result.get("kanjis"))).hasSize(1);
        verify(library, never()).findKanjiByCharacter(anyString());
    }

    // ── findGrammarDetail ──

    // @G findGrammarDetail(LessonRow lesson)
    // @T Normal
    // @P Payload grammars=[〜たい (muốn, "Vます + たい", example 食べたい/Muốn ăn), 〜ましょう (no description, no example)]; library 〜ましょう notes_vi "Rủ rê ❖ Đề nghị", example 行きましょう/Đi thôi
    // @I lesson #12 GRAMMAR
    // @E Return: grammars has 2 cards; card 1 examples [食べたい / Muốn ăn], formationRows [{col1:"Vます + たい", col2:""}]; card 2 usageNotes ["Rủ rê","Đề nghị"], examples [行きましょう / Đi thôi]; root pattern "〜たい"
    @Test
    @DisplayName("UTC_MLS_049 grammar detail with several patterns")
    void UTC_MLS_049() {
        detail(12, "GRAMMAR", null, null, null, "{\"grammars\":[{\"pattern\":\"〜たい\",\"meaning\":\"muốn\",\"formation\":\"Vます + たい\","
                + "\"description\":\"Diễn tả mong muốn\",\"examples\":[{\"jp\":\"食べたい\",\"vi\":\"Muốn ăn\"}]},"
                + "{\"pattern\":\"〜ましょう\",\"meaning\":\"cùng làm nhé\",\"formation\":\"Vます + ましょう\",\"description\":\"\",\"examples\":[]}]}");
        when(library.findGrammarByPattern("〜ましょう")).thenReturn(Optional.of(entry("notes_vi", "Rủ rê ❖ Đề nghị",
                "example_jp", "行きましょう", "example_vi", "Đi thôi")));
        Map<String, Object> result = service.findGrammarDetail(lesson(12, "Ngữ pháp bài 3", "GRAMMAR"));
        List<Map<String, Object>> cards = list(result.get("grammars"));
        assertThat(cards).hasSize(2);
        assertThat(result).containsEntry("pattern", "〜たい");
        assertThat(cards.get(0).get("examples")).isEqualTo(List.of(Map.of("jp", "食べたい", "vi", "Muốn ăn")));
        assertThat(cards.get(0).get("formationRows")).isEqualTo(List.of(Map.of("col1", "Vます + たい", "col2", "")));
        assertThat(cards.get(1).get("usageNotes")).isEqualTo(List.of("Rủ rê", "Đề nghị"));
        assertThat(cards.get(1).get("examples")).isEqualTo(List.of(Map.of("jp", "行きましょう", "vi", "Đi thôi")));
    }

    // @G findGrammarDetail(LessonRow lesson)
    // @T Normal
    // @P Old lesson "Ngữ pháp: 〜ている (đang làm) - tiếp diễn" without lesson_details; library 〜ている: meaning "Đang", formation "Vて<TAB>いる / N   です / A / B" (3 lines), usage_note "Hành động đang diễn ra\n• Trạng thái", example 食べている/Đang ăn
    // @I lesson #13 GRAMMAR
    // @E Return: pattern="〜ている" (cut before "(" and "-"); meaning="Đang"; formationRows [{Vて,いる},{N,です},{A,B}]; usageNotes ["Hành động đang diễn ra","Trạng thái"]; examples [食べている / Đang ăn]
    @Test
    @DisplayName("UTC_MLS_050 legacy grammar lesson filled from library")
    void UTC_MLS_050() {
        when(library.findGrammarByPattern("〜ている")).thenReturn(Optional.of(entry("meaning", "Đang",
                "formation", "Vて\tいる\nN   です\nA / B", "notes_vi", "", "usage_note", "Hành động đang diễn ra\n• Trạng thái",
                "example_jp", "食べている", "example_vi", "Đang ăn")));
        Map<String, Object> result = service.findGrammarDetail(lesson(13, "Ngữ pháp: 〜ている (đang làm) - tiếp diễn", "GRAMMAR"));
        assertThat(result).containsEntry("pattern", "〜ている").containsEntry("meaning", "Đang");
        assertThat(result.get("formationRows")).isEqualTo(List.of(Map.of("col1", "Vて", "col2", "いる"),
                Map.of("col1", "N", "col2", "です"), Map.of("col1", "A", "col2", "B")));
        assertThat(result.get("usageNotes")).isEqualTo(List.of("Hành động đang diễn ra", "Trạng thái"));
        assertThat(result.get("examples")).isEqualTo(List.of(Map.of("jp", "食べている", "vi", "Đang ăn")));
    }

    // @G findGrammarDetail(LessonRow lesson)
    // @T Boundary
    // @P Payload pattern "〜から" with meaning "Bài 5 - lý do" (looks like a lesson title)
    // @I lesson #14 GRAMMAR
    // @E Return: meaning="" (a meaning starting with "Bài " is dropped); description = lesson description "Mô tả bài"
    @Test
    @DisplayName("UTC_MLS_051 lesson-like grammar meaning is dropped")
    void UTC_MLS_051() {
        detail(14, "GRAMMAR", null, null, null, "{\"pattern\":\"〜から\",\"meaning\":\"Bài 5 - lý do\"}");
        Map<String, Object> result = service.findGrammarDetail(lesson(14, "Ngữ pháp 〜から", "GRAMMAR"));
        assertThat(result).containsEntry("pattern", "〜から").containsEntry("meaning", "").containsEntry("description", "Mô tả bài");
    }

    // @G findGrammarDetail(LessonRow lesson)
    // @T Normal
    // @P Lesson title blank; lesson_details source entry #4 = grammar 〜のに "mặc dù" (no notes)
    // @I lesson #15 GRAMMAR
    // @E Return: pattern="〜のに", meaning="mặc dù" read by findGrammarPoint(4); description = lesson description
    @Test
    @DisplayName("UTC_MLS_052 grammar detail from linked library entry")
    void UTC_MLS_052() {
        detail(15, "GRAMMAR", 4L, null, null, null);
        when(library.findGrammarPoint(4L)).thenReturn(Optional.of(entry("pattern", "〜のに", "meaning", "mặc dù")));
        Map<String, Object> result = service.findGrammarDetail(lesson(15, " ", "GRAMMAR"));
        assertThat(result).containsEntry("pattern", "〜のに").containsEntry("meaning", "mặc dù").containsEntry("description", "Mô tả bài");
    }

    // @G findGrammarDetail(LessonRow lesson)
    // @T Normal
    // @P Payload pattern "〜ね" with example いいですね and empty Vietnamese; library example_vi "Hay nhỉ"
    // @I lesson #16 GRAMMAR
    // @E Return: examples [いいですね / Hay nhỉ] (missing translation taken from the library)
    @Test
    @DisplayName("UTC_MLS_053 grammar example translation from library")
    void UTC_MLS_053() {
        detail(16, "GRAMMAR", null, null, null, "{\"pattern\":\"〜ね\",\"meaning\":\"nhỉ\",\"examples\":[{\"exampleJp\":\"いいですね\",\"exampleVi\":\"\"}]}");
        when(library.findGrammarByPattern("〜ね")).thenReturn(Optional.of(entry("example_vi", "Hay nhỉ")));
        assertThat(service.findGrammarDetail(lesson(16, "Ngữ pháp 〜ね", "GRAMMAR")).get("examples"))
                .isEqualTo(List.of(Map.of("jp", "いいですね", "vi", "Hay nhỉ")));
    }

    // ── findVocabDetail ──

    // @G findVocabDetail(LessonRow lesson)
    // @T Normal
    // @P Payload words=[学生 (がくせい, học sinh, "n", HỌC SINH, 私は学生です / Tôi là học sinh)]
    // @I lesson #17 VOCABULARY
    // @E Return: words=[{word 学生, reading がくせい, meaning học sinh, partOfSpeech "(N)", hanviet HỌC SINH, examples [私は学生です / Tôi là học sinh]}]; vocabulary library not called
    @Test
    @DisplayName("UTC_MLS_054 vocabulary detail from complete payload")
    void UTC_MLS_054() {
        detail(17, "VOCABULARY", null, null, null, "{\"words\":[{\"word\":\"学生\",\"wordReading\":\"がくせい\",\"wordMeaning\":\"học sinh\","
                + "\"partOfSpeech\":\"n\",\"hanviet\":\"HỌC SINH\",\"wordExample\":\"私は学生です\",\"wordExampleVi\":\"Tôi là học sinh\"}]}");
        List<Map<String, Object>> words = list(service.findVocabDetail(lesson(17, "Từ vựng bài 1", "VOCABULARY")).get("words"));
        assertThat(words).hasSize(1);
        assertThat(words.get(0)).containsEntry("word", "学生").containsEntry("reading", "がくせい").containsEntry("partOfSpeech", "(N)")
                .containsEntry("hanviet", "HỌC SINH").containsEntry("examples", List.of(Map.of("jp", "私は学生です", "vi", "Tôi là học sinh")));
        verify(library, never()).findVocabularyByWord(anyString());
    }

    // @G findVocabDetail(LessonRow lesson)
    // @T Normal
    // @P Payload words=[{word: 先生}] only; library 先生: せんせい, giáo viên, "n", 先生です / Là giáo viên; hanviet 先="TIÊN", 生="SINH, SANH"
    // @I lesson #18 VOCABULARY
    // @E Return: word 先生 with reading せんせい, meaning giáo viên, partOfSpeech (N), hanviet "TIÊN SINH", examples [先生です / Là giáo viên]
    @Test
    @DisplayName("UTC_MLS_055 vocabulary detail filled from library")
    void UTC_MLS_055() {
        detail(18, "VOCABULARY", null, null, null, "{\"words\":[{\"word\":\"先生\"}]}");
        when(library.findVocabularyByWord("先生")).thenReturn(Optional.of(entry("reading", "せんせい", "meaning", "giáo viên",
                "part_of_speech", "n", "example_sentence", "先生です", "example_vi", "Là giáo viên")));
        when(library.findHanvietByCharacters(any())).thenReturn(Map.of("先", "TIÊN", "生", "SINH, SANH"));
        Map<String, Object> word = list(service.findVocabDetail(lesson(18, "Từ vựng", "VOCABULARY")).get("words")).get(0);
        assertThat(word).containsEntry("reading", "せんせい").containsEntry("meaning", "giáo viên").containsEntry("partOfSpeech", "(N)")
                .containsEntry("hanviet", "TIÊN SINH").containsEntry("examples", List.of(Map.of("jp", "先生です", "vi", "Là giáo viên")));
    }

    // @G findVocabDetail(LessonRow lesson)
    // @T Normal
    // @P Old payload keys: words=[{word 行く, reading いく, meaning đi, partOfSpeech "v5k-s", hanviet HÀNH, example 学校へ行く, exampleVi Đi đến trường}]
    // @I lesson #19 VOCABULARY
    // @E Return: reading いく, meaning đi, partOfSpeech "(V)", examples [学校へ行く / Đi đến trường] read from the old keys; library not called
    @Test
    @DisplayName("UTC_MLS_056 vocabulary detail with legacy keys")
    void UTC_MLS_056() {
        detail(19, "VOCABULARY", null, null, null, "{\"words\":[{\"word\":\"行く\",\"reading\":\"いく\",\"meaning\":\"đi\","
                + "\"partOfSpeech\":\"v5k-s\",\"hanviet\":\"HÀNH\",\"example\":\"学校へ行く\",\"exampleVi\":\"Đi đến trường\"}]}");
        Map<String, Object> word = list(service.findVocabDetail(lesson(19, "Từ vựng", "VOCABULARY")).get("words")).get(0);
        assertThat(word).containsEntry("reading", "いく").containsEntry("meaning", "đi").containsEntry("partOfSpeech", "(V)")
                .containsEntry("examples", List.of(Map.of("jp", "学校へ行く", "vi", "Đi đến trường")));
        verify(library, never()).findVocabularyByWord(anyString());
    }

    // @G findVocabDetail(LessonRow lesson)
    // @T Normal
    // @P Old lesson "Từ vựng: 学生 (がくせい) - học sinh" without lesson_details; library 学生 (がくせい, học sinh, "n")
    // @I lesson #20 VOCABULARY
    // @E Return: words has 1 entry 学生 found by findVocabularyByWord("学生") (word cut from the title)
    @Test
    @DisplayName("UTC_MLS_057 legacy vocabulary lesson from title")
    void UTC_MLS_057() {
        when(library.findVocabularyByWord("学生")).thenReturn(Optional.of(entry("word", "学生", "reading", "がくせい",
                "meaning", "học sinh", "part_of_speech", "n")));
        List<Map<String, Object>> words = list(service.findVocabDetail(lesson(20, "Từ vựng: 学生 (がくせい) - học sinh", "VOCABULARY")).get("words"));
        assertThat(words).singleElement().satisfies(w -> {
            assertThat(w).containsEntry("word", "学生").containsEntry("partOfSpeech", "(N)");
            assertThat(w.get("examples")).isEqualTo(List.of());
        });
    }

    // @G findVocabDetail(LessonRow lesson)
    // @T Normal
    // @P lesson_details source entry #12 = vocabulary 本 (ほん, sách, example 本を読む / Đọc sách)
    // @I lesson #21 VOCABULARY
    // @E Return: words = [本] read by findVocabularyEntry(12) with examples [本を読む / Đọc sách]
    @Test
    @DisplayName("UTC_MLS_058 vocabulary lesson from linked entry")
    void UTC_MLS_058() {
        detail(21, "VOCABULARY", 12L, null, null, null);
        when(library.findVocabularyEntry(12L)).thenReturn(Optional.of(entry("word", "本", "reading", "ほん", "meaning", "sách",
                "part_of_speech", "n", "example_sentence", "本を読む", "example_vi", "Đọc sách")));
        Map<String, Object> word = list(service.findVocabDetail(lesson(21, "Bài 2", "VOCABULARY")).get("words")).get(0);
        assertThat(word).containsEntry("word", "本").containsEntry("examples", List.of(Map.of("jp", "本を読む", "vi", "Đọc sách")));
    }

    // @G findVocabDetail(LessonRow lesson)
    // @T Abnormal
    // @P No lesson_details; title "Bài ôn tập" not found in the vocabulary library
    // @I lesson #22 VOCABULARY
    // @E Return: {words: []}
    @Test
    @DisplayName("UTC_MLS_059 vocabulary lesson without data")
    void UTC_MLS_059() {
        assertThat(service.findVocabDetail(lesson(22, "Bài ôn tập", "VOCABULARY"))).containsEntry("words", List.of());
        assertThat(service.findVocabDetail(null)).isEmpty();
    }

    // @G findHanvietForWord(String word)
    // @T Normal
    // @P Library hanviet: 学="học", 生="sinh, sanh", 々 has none
    // @I word="学生です"; word="  "
    // @E Return: "HỌC SINH" (kana skipped, first reading of a list, upper case); "" for a blank word
    @Test
    @DisplayName("UTC_MLS_060 Han-Viet reading of a word")
    void UTC_MLS_060() {
        when(library.findHanvietByCharacter("学")).thenReturn("học");
        when(library.findHanvietByCharacter("生")).thenReturn("sinh, sanh");
        assertThat(service.findHanvietForWord("学生です")).isEqualTo("HỌC SINH");
        assertThat(service.findHanvietForWord("  ")).isEmpty();
        verify(library, times(2)).findHanvietByCharacter(anyString());
    }

    // @G formatPartOfSpeech(String rawPos)
    // @T Normal
    // @P N/A
    // @I null, "adj-i", "v5k", "adv", "pn", "conj", "exp", "(N)", "prt"
    // @E Return: "(N)", "(Adj)", "(V)", "(Adv)", "(Pron)", "(Conj)", "(Exp)", "(N)", "(PRT)"
    @Test
    @DisplayName("UTC_MLS_061 part of speech label")
    void UTC_MLS_061() {
        assertThat(service.formatPartOfSpeech(null)).isEqualTo("(N)");
        assertThat(service.formatPartOfSpeech("adj-i")).isEqualTo("(Adj)");
        assertThat(service.formatPartOfSpeech("v5k")).isEqualTo("(V)");
        assertThat(service.formatPartOfSpeech("adv")).isEqualTo("(Adv)");
        assertThat(service.formatPartOfSpeech("pn")).isEqualTo("(Pron)");
        assertThat(service.formatPartOfSpeech("conj")).isEqualTo("(Conj)");
        assertThat(service.formatPartOfSpeech("exp")).isEqualTo("(Exp)");
        assertThat(service.formatPartOfSpeech("(N)")).isEqualTo("(N)");
        assertThat(service.formatPartOfSpeech("prt")).isEqualTo("(PRT)");
    }

    // ── reading / listening content ──

    // @G findReadingPassage(long lessonId)
    // @T Normal
    // @P Lesson #23 body="本文です"; lesson #24 body blank and payload {passage: "段落"}; lesson #25 has no lesson_details
    // @I lessonId = 23, 24, 25
    // @E Return: "本文です", "段落", ""
    @Test
    @DisplayName("UTC_MLS_062 reading passage source")
    void UTC_MLS_062() {
        detail(23, "READING", null, null, "本文です", "{\"passage\":\"khác\"}");
        detail(24, "READING", null, null, " ", "{\"passage\":\"段落\"}");
        assertThat(service.findReadingPassage(23)).isEqualTo("本文です");
        assertThat(service.findReadingPassage(24)).isEqualTo("段落");
        assertThat(service.findReadingPassage(25)).isEmpty();
    }

    // @G findListeningQuestions(long lessonId)
    // @T Normal
    // @P Lesson #26 payload questions=[{questionAudioUrl "/q1.mp3", questionText "Q"}, "x"] (second item is not an object)
    // @I lessonId = 26
    // @E Return: 1 question row {questionAudioUrl "/q1.mp3", questionText "Q"} (non-object items are skipped)
    @Test
    @DisplayName("UTC_MLS_063 listening questions from payload")
    void UTC_MLS_063() {
        detail(26, "LISTENING", null, "/old.mp3", null, "{\"questions\":[{\"questionAudioUrl\":\"/q1.mp3\",\"questionText\":\"Q\"},\"x\"]}");
        assertThat(service.findListeningQuestions(26)).containsExactly(Map.of("questionAudioUrl", "/q1.mp3", "questionText", "Q"));
    }

    // @G findListeningQuestions(long lessonId) / findReadingQuestions(long lessonId)
    // @T Abnormal
    // @P Lesson #27 has no lesson_details; lesson #28 has lesson_details without payload and without audio
    // @I lessonId = 27, 28
    // @E Return: [] for both listening and reading questions
    @Test
    @DisplayName("UTC_MLS_064 no questions without data")
    void UTC_MLS_064() {
        detail(28, "LISTENING", null, " ", null, null);
        assertThat(service.findListeningQuestions(27)).isEmpty();
        assertThat(service.findListeningQuestions(28)).isEmpty();
        assertThat(service.findReadingQuestions(27)).isEmpty();
        assertThat(service.findReadingQuestions(28)).isEmpty();
    }

    // ── buildForm ──

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Boundary
    // @P New lesson: no lesson row, no detail, no library entry
    // @I skill=VOCABULARY, entryId=null, lesson=null, detail=null
    // @E Return: form title="", status="ACTIVE", freePreview=false, one blank word with partOfSpeech "(N)", one blank question with correct "0"
    @Test
    @DisplayName("UTC_MLS_065 default form for a new lesson")
    void UTC_MLS_065() {
        Map<String, Object> form = service.buildForm(SkillTypeEnum.VOCABULARY, null, null, null);
        assertThat(form).containsEntry("title", "").containsEntry("status", "ACTIVE").containsEntry("freePreview", false);
        assertThat(list(form.get("words"))).singleElement().satisfies(w -> assertThat(w).containsEntry("word", "").containsEntry("partOfSpeech", "(N)"));
        assertThat(list(form.get("questions"))).singleElement().satisfies(q -> assertThat(q).containsEntry("correct", "0"));
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P Old LISTENING lesson #30: detail audio_url "/l.mp3", no payload
    // @I skill=LISTENING, lesson #30, detail #30
    // @E Return: form audioUrl="/l.mp3"; questions = 1 question with questionAudioUrl "/l.mp3" and empty options
    @Test
    @DisplayName("UTC_MLS_066 listening form from legacy audio")
    void UTC_MLS_066() {
        LessonDetail d = new LessonDetail(30, "LISTENING", null, "/l.mp3", null, null);
        Map<String, Object> form = service.buildForm(SkillTypeEnum.LISTENING, null, lesson(30, "Nghe", "LISTENING"), d);
        assertThat(form).containsEntry("audioUrl", "/l.mp3").containsEntry("title", "Nghe");
        assertThat(list(form.get("questions"))).singleElement()
                .satisfies(q -> assertThat(q).containsEntry("questionAudioUrl", "/l.mp3").containsEntry("optionA", ""));
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P LISTENING lesson #31 payload questions=[{questionAudioUrl "/q.mp3", questionText "Q1"}]
    // @I skill=LISTENING, lesson #31, detail #31
    // @E Return: questions kept from the payload (questionAudioUrl "/q.mp3", questionText "Q1")
    @Test
    @DisplayName("UTC_MLS_067 listening form keeps saved questions")
    void UTC_MLS_067() {
        LessonDetail d = new LessonDetail(31, "LISTENING", null, "/l.mp3", null, "{\"questions\":[{\"questionAudioUrl\":\"/q.mp3\",\"questionText\":\"Q1\"}]}");
        Map<String, Object> form = service.buildForm(SkillTypeEnum.LISTENING, null, lesson(31, "Nghe", "LISTENING"), d);
        assertThat(list(form.get("questions"))).containsExactly(Map.of("questionAudioUrl", "/q.mp3", "questionText", "Q1"));
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P READING lesson #32 content "Nội dung cũ"; detail body "本文"
    // @I skill=READING, lesson #32, detail #32
    // @E Return: form passage="本文" (detail body replaces the lesson content), body="本文"
    @Test
    @DisplayName("UTC_MLS_068 reading form uses detail body")
    void UTC_MLS_068() {
        LessonDetail d = new LessonDetail(32, "READING", null, null, "本文", null);
        Map<String, Object> form = service.buildForm(SkillTypeEnum.READING, null, lesson(32, "Đọc", "READING"), d);
        assertThat(form).containsEntry("passage", "本文").containsEntry("body", "本文");
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P Grammar library entry #4: 〜たい, muốn, "Vます+たい", usage_note "Mong muốn", example 食べたい / Muốn ăn
    // @I skill=GRAMMAR, entryId=4, lesson=null, detail=null
    // @E Return: title="Ngữ pháp: 〜たい (muốn)", pattern="〜たい", description="Mong muốn"; grammars = 1 card with examples [{exampleJp 食べたい, exampleVi Muốn ăn}]
    @Test
    @DisplayName("UTC_MLS_069 grammar form from library entry")
    void UTC_MLS_069() {
        when(library.findGrammarPoint(4L)).thenReturn(Optional.of(entry("pattern", "〜たい", "meaning", "muốn", "formation", "Vます+たい",
                "notes_vi", "", "usage_note", "Mong muốn", "example_jp", "食べたい", "example_vi", "Muốn ăn")));
        Map<String, Object> form = service.buildForm(SkillTypeEnum.GRAMMAR, 4L, null, null);
        assertThat(form).containsEntry("title", "Ngữ pháp: 〜たい (muốn)").containsEntry("pattern", "〜たい").containsEntry("description", "Mong muốn");
        assertThat(list(form.get("grammars"))).singleElement().satisfies(g ->
                assertThat(g.get("examples")).isEqualTo(List.of(Map.of("exampleJp", "食べたい", "exampleVi", "Muốn ăn"))));
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P GRAMMAR lesson #33 payload grammars=[〜たい with example 食べたい/Muốn ăn, 〜ましょう without example]; library has no 〜ましょう
    // @I skill=GRAMMAR, lesson #33, detail #33
    // @E Return: grammars has 2 cards; card 1 keeps its example; card 2 gets one blank example {exampleJp:"", exampleVi:""}
    @Test
    @DisplayName("UTC_MLS_070 grammar form with several cards")
    void UTC_MLS_070() {
        LessonDetail d = new LessonDetail(33, "GRAMMAR", null, null, null, "{\"grammars\":[{\"pattern\":\"〜たい\",\"meaning\":\"muốn\","
                + "\"examples\":[{\"exampleJp\":\"食べたい\",\"exampleVi\":\"Muốn ăn\"}]},{\"pattern\":\"〜ましょう\",\"meaning\":\"nhé\"}]}");
        List<Map<String, Object>> grammars = list(service.buildForm(SkillTypeEnum.GRAMMAR, null, lesson(33, "Ngữ pháp", "GRAMMAR"), d).get("grammars"));
        assertThat(grammars).hasSize(2);
        assertThat(grammars.get(0).get("examples")).isEqualTo(List.of(Map.of("exampleJp", "食べたい", "exampleVi", "Muốn ăn")));
        assertThat(grammars.get(1).get("examples")).isEqualTo(List.of(Map.of("exampleJp", "", "exampleVi", "")));
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Boundary
    // @P New GRAMMAR lesson with blank title; no detail; no library entry
    // @I skill=GRAMMAR, entryId=null, lesson #34 (title " "), detail=null
    // @E Return: grammars = 1 empty card (pattern, meaning, formation, description "") with one blank example
    @Test
    @DisplayName("UTC_MLS_071 empty grammar form")
    void UTC_MLS_071() {
        List<Map<String, Object>> grammars = list(service.buildForm(SkillTypeEnum.GRAMMAR, null, lesson(34, " ", "GRAMMAR"), null).get("grammars"));
        assertThat(grammars).singleElement().satisfies(g -> {
            assertThat(g).containsEntry("pattern", "").containsEntry("meaning", "").containsEntry("formation", "");
            assertThat(g.get("examples")).isEqualTo(List.of(Map.of("exampleJp", "", "exampleVi", "")));
        });
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P VOCABULARY lesson #35 payload words=[{word 先生}]; library 先生 (せんせい, giáo viên, "n", 先生です / Là giáo viên); hanviet 先 TIÊN, 生 SINH
    // @I skill=VOCABULARY, lesson #35, detail #35
    // @E Return: words[0] word 先生, wordReading and reading せんせい, meaning giáo viên, partOfSpeech (N), hanviet "TIÊN SINH", wordExample 先生です, exampleVi Là giáo viên
    @Test
    @DisplayName("UTC_MLS_072 vocabulary form filled from library")
    void UTC_MLS_072() {
        when(library.findVocabularyByWord("先生")).thenReturn(Optional.of(entry("reading", "せんせい", "meaning", "giáo viên",
                "part_of_speech", "n", "example_sentence", "先生です", "example_vi", "Là giáo viên")));
        when(library.findHanvietByCharacters(any())).thenReturn(Map.of("先", "TIÊN", "生", "SINH"));
        LessonDetail d = new LessonDetail(35, "VOCABULARY", null, null, null, "{\"words\":[{\"word\":\"先生\"}]}");
        Map<String, Object> word = list(service.buildForm(SkillTypeEnum.VOCABULARY, null, lesson(35, "Từ vựng", "VOCABULARY"), d).get("words")).get(0);
        assertThat(word).containsEntry("word", "先生").containsEntry("wordReading", "せんせい").containsEntry("reading", "せんせい")
                .containsEntry("meaning", "giáo viên").containsEntry("partOfSpeech", "(N)").containsEntry("hanviet", "TIÊN SINH")
                .containsEntry("wordExample", "先生です").containsEntry("exampleVi", "Là giáo viên");
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P Vocabulary library entry #12: 学生, がくせい, học sinh, "n"
    // @I skill=VOCABULARY, entryId=12, lesson=null, detail=null
    // @E Return: title="Từ vựng: 学生 (がくせい) - học sinh"; words = [学生 がくせい học sinh (N)]
    @Test
    @DisplayName("UTC_MLS_073 vocabulary form from library entry")
    void UTC_MLS_073() {
        when(library.findVocabularyEntry(12L)).thenReturn(Optional.of(entry("word", "学生", "reading", "がくせい", "meaning", "học sinh",
                "part_of_speech", "n", "example_sentence", "", "example_vi", "")));
        Map<String, Object> form = service.buildForm(SkillTypeEnum.VOCABULARY, 12L, null, null);
        assertThat(form).containsEntry("title", "Từ vựng: 学生 (がくせい) - học sinh");
        assertThat(list(form.get("words"))).singleElement().satisfies(w ->
                assertThat(w).containsEntry("word", "学生").containsEntry("meaning", "học sinh").containsEntry("partOfSpeech", "(N)"));
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P Old lesson "Từ vựng: 先生 - giáo viên" without detail; library 先生 (せんせい, giáo viên)
    // @I skill=VOCABULARY, entryId=null, lesson #36, detail=null
    // @E Return: words = [先生 せんせい giáo viên] found by the word cut from the title
    @Test
    @DisplayName("UTC_MLS_074 vocabulary form from lesson title")
    void UTC_MLS_074() {
        when(library.findVocabularyByWord("先生")).thenReturn(Optional.of(entry("word", "先生", "reading", "せんせい", "meaning", "giáo viên")));
        Map<String, Object> form = service.buildForm(SkillTypeEnum.VOCABULARY, null, lesson(36, "Từ vựng: 先生 - giáo viên", "VOCABULARY"), null);
        assertThat(list(form.get("words"))).singleElement().satisfies(w ->
                assertThat(w).containsEntry("word", "先生").containsEntry("reading", "せんせい"));
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P Kanji library entry #9: 回, meaning xoay, hanviet "HỒI, hối", on "カイ;エ", kun "まわ.る", 6 strokes, radical 囗, words "今回; 回数"
    // @I skill=KANJI, entryId=9, lesson=null, detail=null
    // @E Return: title="Hán tự: 回 (HỒI)"; kanjis = 1 card (hanviet HỒI, onReading カイ、エ, kunReading まわ・る, strokeCount 6) whose compounds are [今回, 回数]
    @Test
    @DisplayName("UTC_MLS_075 kanji form from library entry")
    void UTC_MLS_075() {
        when(library.findKanjiEntry(9L)).thenReturn(Optional.of(entry("character", "回", "meaning", "xoay", "hanviet", "HỒI, hối",
                "on_reading", "カイ;エ", "kun_reading", "まわ.る", "stroke_count", 6, "radical", "囗", "nanori", "", "words", "今回; 回数")));
        Map<String, Object> form = service.buildForm(SkillTypeEnum.KANJI, 9L, null, null);
        assertThat(form).containsEntry("title", "Hán tự: 回 (HỒI)");
        Map<String, Object> card = list(form.get("kanjis")).get(0);
        assertThat(card).containsEntry("hanviet", "HỒI").containsEntry("onReading", "カイ、エ").containsEntry("kunReading", "まわ・る")
                .containsEntry("strokeCount", 6);
        assertThat(list(card.get("compounds"))).extracting(c -> c.get("compoundWord")).containsExactly("今回", "回数");
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Boundary
    // @P New KANJI lesson: no detail, no entry
    // @I skill=KANJI, entryId=null, lesson #37, detail=null
    // @E Return: kanjis = 1 empty card (all kanji fields "") with compounds []
    @Test
    @DisplayName("UTC_MLS_076 empty kanji form")
    void UTC_MLS_076() {
        Map<String, Object> card = list(service.buildForm(SkillTypeEnum.KANJI, null, lesson(37, "Hán tự", "KANJI"), null).get("kanjis")).get(0);
        assertThat(card).containsEntry("character", "").containsEntry("hanviet", "").containsEntry("strokeCount", "")
                .containsEntry("compounds", List.of());
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Normal
    // @P KANJI lesson #38 payload kanjis=[日 (compounds [日本 にほん Nhật Bản]), 本 (compounds [])]
    // @I skill=KANJI, lesson #38, detail #38
    // @E Return: each card keeps its own compounds: 日 -> [日本], 本 -> []
    @Test
    @DisplayName("UTC_MLS_077 kanji form keeps per-card compounds")
    void UTC_MLS_077() {
        LessonDetail d = new LessonDetail(38, "KANJI", null, null, null, "{\"kanjis\":[{\"character\":\"日\",\"compounds\":"
                + "[{\"compoundWord\":\"日本\",\"compoundReading\":\"にほん\",\"compoundMeaning\":\"Nhật Bản\"}]},{\"character\":\"本\",\"compounds\":[]}]}");
        List<Map<String, Object>> cards = list(service.buildForm(SkillTypeEnum.KANJI, null, lesson(38, "Hán tự", "KANJI"), d).get("kanjis"));
        assertThat(cards.get(0).get("compounds")).isEqualTo(List.of(Map.of("compoundWord", "日本", "compoundReading", "にほん", "compoundMeaning", "Nhật Bản")));
        assertThat(cards.get(1).get("compounds")).isEqualTo(List.of());
    }

    // @G buildForm(SkillTypeEnum skill, Long entryId, LessonRow lesson, LessonDetail detail)
    // @T Abnormal
    // @P READING lesson #39 detail payload "{broken" (invalid JSON), audio "/a.mp3", body blank
    // @I skill=READING, lesson #39, detail #39
    // @E Return: default form kept (one blank question) with audioUrl "/a.mp3" and passage from the lesson content "Nội dung bài"; no exception
    @Test
    @DisplayName("UTC_MLS_078 malformed payload keeps the default form")
    void UTC_MLS_078() {
        LessonDetail d = new LessonDetail(39, "READING", null, "/a.mp3", " ", "{broken");
        Map<String, Object> form = service.buildForm(SkillTypeEnum.READING, null, lesson(39, "Đọc", "READING"), d);
        assertThat(form).containsEntry("audioUrl", "/a.mp3").containsEntry("passage", "Nội dung bài");
        assertThat(list(form.get("questions"))).singleElement().satisfies(q -> assertThat(q).containsEntry("questionText", ""));
    }

    // ── save ──

    private Map<String, Object> savedPayload(long lessonId, String skill, Long entryId, String audio, String body) throws Exception {
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(details).save(eq(lessonId), eq(skill), entryId == null ? isNull() : eq(entryId), eq(audio), eq(body), payload.capture());
        return json.readValue(payload.getValue(), new TypeReference<>() {});
    }

    // @G save(long lessonId, SkillTypeEnum skill, Long sourceEntryId, MultiValueMap params, boolean saveToLibrary, String level)
    // @T Normal
    // @P Vocabulary library insert returns id 50 and entry #50 exists
    // @I lessonId=1, VOCABULARY, saveToLibrary=true, level=N5, word=学生, wordReading=がくせい, partOfSpeech=(N), wordMeaning=học sinh
    // @E Return: 50; insertVocabularyEntry("学生","がくせい","(N)","học sinh","","","N5"); lesson_details saved with entry 50 and payload words=[学生 ...]
    @Test
    @DisplayName("UTC_MLS_079 save vocabulary lesson into the library")
    void UTC_MLS_079() throws Exception {
        when(library.insertVocabularyEntry("学生", "がくせい", "(N)", "học sinh", "", "", "N5")).thenReturn(50L);
        when(library.findVocabularyEntry(50L)).thenReturn(Optional.of(entry("word", "学生")));
        Long id = service.save(1, SkillTypeEnum.VOCABULARY, null,
                params("word", "学生", "wordReading", "がくせい", "partOfSpeech", "(N)", "wordMeaning", "học sinh"), true, "N5");
        assertThat(id).isEqualTo(50L);
        Map<String, Object> payload = savedPayload(1, "VOCABULARY", 50L, "", "");
        assertThat(list(payload.get("words"))).singleElement().satisfies(w -> assertThat(w).containsEntry("word", "学生").containsEntry("wordReading", "がくせい"));
    }

    // @G save(long lessonId, SkillTypeEnum skill, Long sourceEntryId, MultiValueMap params, boolean saveToLibrary, String level)
    // @T Normal
    // @P Kanji library already has 日 (entry_id 3); 本 is new and is inserted with id 8
    // @I lessonId=2, KANJI, saveToLibrary=true, character=[日,本] with hanviet, readings, meaning, strokes [4,5]
    // @E Return: 3 (first kanji entry); insertKanjiEntry called once for 本 with strokeCount 5; payload kanjis has 2 rows and root character "日"
    @Test
    @DisplayName("UTC_MLS_080 save kanji lesson")
    void UTC_MLS_080() throws Exception {
        when(library.findKanjiByCharacter("日")).thenReturn(Optional.of(entry("entry_id", 3L)));
        when(library.insertKanjiEntry(eq("本"), any(), any(), any(), eq(5), any(), eq("N5"))).thenReturn(8L);
        when(library.findKanjiEntry(3L)).thenReturn(Optional.of(entry("character", "日")));
        MultiValueMap<String, String> p = params("character", "日", "hanviet", "Nhật", "onReading", "ニチ", "kunReading", "ひ",
                "kanjiMeaning", "mặt trời", "strokeCount", "4", "radical", "日",
                "character", "本", "hanviet", "Bản", "onReading", "ホン", "kunReading", "もと",
                "kanjiMeaning", "gốc", "strokeCount", "5", "radical", "木");
        assertThat(service.save(2, SkillTypeEnum.KANJI, null, p, true, "N5")).isEqualTo(3L);
        verify(library, times(1)).insertKanjiEntry(anyString(), any(), any(), any(), any(), any(), anyString());
        Map<String, Object> payload = savedPayload(2, "KANJI", 3L, "", "");
        assertThat(list(payload.get("kanjis"))).hasSize(2);
        assertThat(payload).containsEntry("character", "日");
    }

    // @G save(long lessonId, SkillTypeEnum skill, Long sourceEntryId, MultiValueMap params, boolean saveToLibrary, String level)
    // @T Normal
    // @P Grammar library has "～ たい" (grammar_id 7, same pattern after normalising); "〜ましょう" is new (inserted with id 11)
    // @I lessonId=3, GRAMMAR, saveToLibrary=true, pattern=[〜たい, 〜ましょう] with meaning and formation; example 行きましょう / Đi thôi owned by card 2
    // @E Return: 7; insertGrammarPoint("〜ましょう", "nhé", "", "Vます+ましょう", "行きましょう", "Đi thôi", "N5") called once
    @Test
    @DisplayName("UTC_MLS_081 save grammar lesson into the library")
    void UTC_MLS_081() throws Exception {
        when(library.findGrammarByPattern("〜たい")).thenReturn(Optional.of(entry("pattern", "～ たい", "grammar_id", 7L)));
        when(library.insertGrammarPoint("〜ましょう", "nhé", "", "Vます+ましょう", "行きましょう", "Đi thôi", "N5")).thenReturn(11L);
        when(library.findGrammarPoint(7L)).thenReturn(Optional.of(entry("pattern", "～ たい")));
        MultiValueMap<String, String> p = params("pattern", "〜たい", "meaning", "muốn", "formation", "Vます+たい", "description", "",
                "pattern", "〜ましょう", "meaning", "nhé", "formation", "Vます+ましょう", "description", "",
                "exampleJp", "行きましょう", "exampleVi", "Đi thôi", "exampleOwner", "1");
        assertThat(service.save(3, SkillTypeEnum.GRAMMAR, null, p, true, "N5")).isEqualTo(7L);
        verify(library, times(1)).insertGrammarPoint(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
        Map<String, Object> payload = savedPayload(3, "GRAMMAR", 7L, "", "");
        assertThat(list(payload.get("grammars"))).hasSize(2);
        assertThat(payload).containsEntry("pattern", "〜たい");
    }

    // @G save(long lessonId, SkillTypeEnum skill, Long sourceEntryId, MultiValueMap params, boolean saveToLibrary, String level)
    // @T Normal
    // @P Grammar entry #7 exists
    // @I lessonId=4, GRAMMAR, sourceEntryId=7, saveToLibrary=false, one valid pattern 〜たい
    // @E Return: 7 (linked entry kept); insertGrammarPoint never called
    @Test
    @DisplayName("UTC_MLS_082 save grammar lesson without library")
    void UTC_MLS_082() {
        when(library.findGrammarPoint(7L)).thenReturn(Optional.of(entry("pattern", "〜たい")));
        assertThat(service.save(4, SkillTypeEnum.GRAMMAR, 7L,
                params("pattern", "〜たい", "meaning", "muốn", "formation", "Vます+たい"), false, "N5")).isEqualTo(7L);
        verify(library, never()).insertGrammarPoint(anyString(), any(), any(), any(), any(), any(), any());
    }

    // @G save(long lessonId, SkillTypeEnum skill, Long sourceEntryId, MultiValueMap params, boolean saveToLibrary, String level)
    // @T Normal
    // @P N/A
    // @I lessonId=5, LISTENING, questionAudioUrl=/q.mp3, questionText=Q1, optionA=a, optionB=b, correct=0
    // @E Return: null; lesson_details saved with audio "/q.mp3", body "" and payload questions[0].questionAudioUrl "/q.mp3"
    @Test
    @DisplayName("UTC_MLS_083 save listening lesson")
    void UTC_MLS_083() throws Exception {
        assertThat(service.save(5, SkillTypeEnum.LISTENING, null, params("questionAudioUrl", "/q.mp3", "questionText", "Q1",
                "optionA", "a", "optionB", "b", "correct", "0"), false, "N5")).isNull();
        Map<String, Object> payload = savedPayload(5, "LISTENING", null, "/q.mp3", "");
        assertThat(list(payload.get("questions"))).singleElement().satisfies(q -> assertThat(q).containsEntry("questionAudioUrl", "/q.mp3"));
    }

    // @G save(long lessonId, SkillTypeEnum skill, Long sourceEntryId, MultiValueMap params, boolean saveToLibrary, String level)
    // @T Normal
    // @P N/A
    // @I lessonId=6, READING, saveToLibrary=true, passage=本文, questionText=Q1, optionA=a, optionB=b
    // @E Return: null (reading has no library); lesson_details saved with body "本文" and payload passage "本文" and 1 question
    @Test
    @DisplayName("UTC_MLS_084 save reading lesson")
    void UTC_MLS_084() throws Exception {
        assertThat(service.save(6, SkillTypeEnum.READING, null, params("passage", "本文", "questionText", "Q1",
                "optionA", "a", "optionB", "b"), true, "N5")).isNull();
        Map<String, Object> payload = savedPayload(6, "READING", null, "", "本文");
        assertThat(payload).containsEntry("passage", "本文");
        assertThat(list(payload.get("questions"))).hasSize(1);
    }

    // @G save(long lessonId, SkillTypeEnum skill, Long sourceEntryId, MultiValueMap params, boolean saveToLibrary, String level)
    // @T Abnormal
    // @P N/A
    // @I lessonId=7, VOCABULARY, word="" (no word)
    // @E Return: N/A
    // @E Exception: IllegalArgumentException("Bài học Từ vựng phải có ít nhất 1 từ vựng.")
    // @E Log Message: lesson_details not saved
    @Test
    @DisplayName("UTC_MLS_085 save invalid vocabulary lesson")
    void UTC_MLS_085() {
        assertThatThrownBy(() -> service.save(7, SkillTypeEnum.VOCABULARY, null, params("word", ""), false, "N5"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Bài học Từ vựng phải có ít nhất 1 từ vựng.");
        verify(details, never()).save(anyLong(), any(), any(), any(), any(), any());
    }

    // @G save(long lessonId, SkillTypeEnum skill, Long sourceEntryId, MultiValueMap params, boolean saveToLibrary, String level)
    // @T Boundary
    // @P Vocabulary entry #99 no longer exists in the library
    // @I lessonId=8, VOCABULARY, sourceEntryId=99, saveToLibrary=false, one valid word 学生
    // @E Return: null; lesson_details saved with sourceEntryId=null
    @Test
    @DisplayName("UTC_MLS_086 stale library link is dropped")
    void UTC_MLS_086() throws Exception {
        assertThat(service.save(8, SkillTypeEnum.VOCABULARY, 99L, params("word", "学生", "wordReading", "がくせい",
                "partOfSpeech", "(N)", "wordMeaning", "học sinh"), false, "N5")).isNull();
        savedPayload(8, "VOCABULARY", null, "", "");
    }

    // ── library cards ──

    // @G findKanjiLibraryCard(long entryId)
    // @T Normal
    // @P Kanji entry #9: 水, hanviet THỦY, nanori "みず", no words
    // @I entryId = 9
    // @E Return: card {character 水, hanviet THỦY, compounds [], entryId 9} without "title" and "nanori"
    @Test
    @DisplayName("UTC_MLS_087 kanji library card")
    void UTC_MLS_087() {
        when(library.findKanjiEntry(9L)).thenReturn(Optional.of(entry("character", "水", "hanviet", "THỦY", "nanori", "みず")));
        Map<String, Object> card = service.findKanjiLibraryCard(9L).orElseThrow();
        assertThat(card).containsEntry("character", "水").containsEntry("hanviet", "THỦY").containsEntry("compounds", List.of())
                .containsEntry("entryId", 9L).doesNotContainKeys("title", "nanori");
        assertThat(service.findKanjiLibraryCard(10L)).isEmpty();
    }

    // @G findGrammarLibraryCard(long entryId)
    // @T Normal
    // @P Grammar entry #4: 〜たい, muốn, example 食べたい / Muốn ăn; entry #5 does not exist
    // @I entryId = 4; entryId = 5
    // @E Return: card {pattern 〜たい, meaning muốn, examples [{exampleJp 食べたい, exampleVi Muốn ăn}], entryId 4} without "title"; Optional.empty() for #5
    @Test
    @DisplayName("UTC_MLS_088 grammar library card")
    void UTC_MLS_088() {
        when(library.findGrammarPoint(4L)).thenReturn(Optional.of(entry("pattern", "〜たい", "meaning", "muốn",
                "example_jp", "食べたい", "example_vi", "Muốn ăn")));
        Map<String, Object> card = service.findGrammarLibraryCard(4L).orElseThrow();
        assertThat(card).containsEntry("pattern", "〜たい").containsEntry("entryId", 4L).doesNotContainKey("title");
        assertThat(card.get("examples")).isEqualTo(List.of(Map.of("exampleJp", "食べたい", "exampleVi", "Muốn ăn")));
        assertThat(service.findGrammarLibraryCard(5L)).isEmpty();
    }

    // ── rows from request parameters ──

    // @G grammarRowsFromParams(MultiValueMap params)
    // @T Normal
    // @P N/A
    // @I pattern=[〜たい, "", 〜ましょう]; meaning=[muốn, "", nhé]; exampleJp=[j1, j2, j3, ""]; exampleVi=[v1, v2, v3, ""]; exampleOwner=[2, 0, 1, 0]
    // @E Return: 2 grammar rows (blank card skipped); 〜たい examples [j2, j3] (owner 1 is the skipped card -> first card); 〜ましょう examples [j1]
    @Test
    @DisplayName("UTC_MLS_089 grammar rows with example owners")
    void UTC_MLS_089() {
        MultiValueMap<String, String> p = params("pattern", "〜たい", "pattern", "", "pattern", "〜ましょう",
                "meaning", "muốn", "meaning", "", "meaning", "nhé",
                "exampleJp", "j1", "exampleJp", "j2", "exampleJp", "j3", "exampleJp", "",
                "exampleVi", "v1", "exampleVi", "v2", "exampleVi", "v3", "exampleVi", "",
                "exampleOwner", "2", "exampleOwner", "0", "exampleOwner", "1", "exampleOwner", "0");
        List<Map<String, Object>> rows = service.grammarRowsFromParams(p);
        assertThat(rows).extracting(r -> r.get("pattern")).containsExactly("〜たい", "〜ましょう");
        assertThat(list(rows.get(0).get("examples"))).extracting(e -> e.get("exampleJp")).containsExactly("j2", "j3");
        assertThat(list(rows.get(1).get("examples"))).extracting(e -> e.get("exampleJp")).containsExactly("j1");
    }

    // @G kanjiRowsFromParams(MultiValueMap params)
    // @T Normal
    // @P N/A
    // @I character=[日, 本]; compoundWord=[日本, 本当, 今日]; compoundOwner=[1, "", ""]
    // @E Return: 2 kanji rows; 日 compounds [今日] (contains 日); 本 compounds [日本 (owner 1), 本当 (contains 本)]
    @Test
    @DisplayName("UTC_MLS_090 kanji rows with compound owners")
    void UTC_MLS_090() {
        MultiValueMap<String, String> p = params("character", "日", "character", "本",
                "compoundWord", "日本", "compoundWord", "本当", "compoundWord", "今日",
                "compoundOwner", "1", "compoundOwner", "", "compoundOwner", "");
        List<Map<String, Object>> rows = service.kanjiRowsFromParams(p);
        assertThat(list(rows.get(0).get("compounds"))).extracting(c -> c.get("compoundWord")).containsExactly("今日");
        assertThat(list(rows.get(1).get("compounds"))).extracting(c -> c.get("compoundWord")).containsExactly("日本", "本当");
    }

    // @G grammarRowsFromParams(MultiValueMap params) / kanjiRowsFromParams(MultiValueMap params)
    // @T Boundary
    // @P N/A
    // @I empty parameters; only blank values (pattern=" ", character=" ", compoundWord=日本)
    // @E Return: [] for both (blank cards are skipped and compounds without a card are ignored)
    @Test
    @DisplayName("UTC_MLS_091 no rows from blank parameters")
    void UTC_MLS_091() {
        assertThat(service.grammarRowsFromParams(params())).isEmpty();
        assertThat(service.kanjiRowsFromParams(params())).isEmpty();
        assertThat(service.grammarRowsFromParams(params("pattern", " ", "exampleJp", "j1"))).isEmpty();
        assertThat(service.kanjiRowsFromParams(params("character", " ", "compoundWord", "日本"))).isEmpty();
    }

    // @G findDetail(long lessonId)
    // @T Normal
    // @P lesson_details row exists for lesson #40
    // @I lessonId = 40
    // @E Return: Optional with the LessonDetail of lesson #40
    @Test
    @DisplayName("UTC_MLS_092 find lesson detail")
    void UTC_MLS_092() {
        detail(40, "READING", null, null, "本文", null);
        assertThat(service.findDetail(40)).hasValueSatisfying(d -> assertThat(d.body()).isEqualTo("本文"));
        assertThat(service.findDetail(41)).isEmpty();
    }

    @Test
    void emptyMiddleRowDoesNotShiftVocabularyColumns() throws Exception {
        var form = params("word", "学生", "wordReading", "がくせい", "partOfSpeech", "(N)", "wordMeaning", "học sinh",
                "hanviet", "", "wordExample", "", "wordExampleVi", "");
        form.keySet().forEach(key -> form.add(key, key.equals("partOfSpeech") ? "(N)" : " "));
        form.add("word", "青い");
        form.add("wordReading", "あおい");
        form.add("wordMeaning", "xanh");
        form.add("partOfSpeech", "(Adj)");
        form.add("hanviet", "Thanh");
        form.add("wordExample", "青い空");
        form.add("wordExampleVi", "Bầu trời xanh");
        service.save(1, SkillTypeEnum.VOCABULARY, null, form, false, "N5");
        var payload = savedPayload(1, "VOCABULARY", null, "", "");
        assertThat(payload.get("word")).isEqualTo(List.of("学生", "青い"));
        var words = list(payload.get("words"));
        assertThat(words).hasSize(2);
        assertThat(words.get(1)).containsEntry("word", "青い").containsEntry("wordReading", "あおい")
                .containsEntry("wordMeaning", "xanh").containsEntry("partOfSpeech", "(Adj)")
                .containsEntry("hanviet", "Thanh").containsEntry("wordExample", "青い空")
                .containsEntry("wordExampleVi", "Bầu trời xanh");
    }
}
