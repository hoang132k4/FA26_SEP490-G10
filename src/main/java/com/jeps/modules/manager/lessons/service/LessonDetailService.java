package com.jeps.modules.manager.lessons.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.course.entity.StudyMaterial;
import com.jeps.modules.course.service.StudyMaterialService;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonDetail;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonStudyView;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LibraryItem;
import com.jeps.modules.manager.lessons.dto.LessonDtos.PracticeQuizView;
import com.jeps.modules.manager.lessons.repository.LessonDetailRepository;
import com.jeps.modules.manager.lessons.repository.LessonLibraryRepository;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import com.jeps.modules.quiz.entity.Exercise;
import com.jeps.modules.quiz.repository.ExerciseRepository;
import com.jeps.modules.quiz.service.QuizService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Lưu dữ liệu riêng theo kỹ năng của bài học (lesson_details), dựng dữ liệu form/trang học thử
 * và kết nối với các thư viện Ngữ pháp, Từ vựng, Kanji.
 */
@Service
public class LessonDetailService {

    private static final Logger log = LoggerFactory.getLogger(LessonDetailService.class);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final LessonDetailRepository detailRepository;
    private final LessonLibraryRepository libraryRepository;
    private final ObjectMapper objectMapper;
    private final StudyMaterialService studyMaterialService;
    private final FlashcardRepository flashcardRepository;
    private final ExerciseRepository exerciseRepository;
    private final QuizService quizService;
    private final LessonRepository managerLessonRepository;

    /**
     * Khởi tạo service với các repository và service liên quan.
     */
    public LessonDetailService(LessonDetailRepository detailRepository,
                               LessonLibraryRepository libraryRepository,
                               ObjectMapper objectMapper,
                               StudyMaterialService studyMaterialService,
                               FlashcardRepository flashcardRepository,
                               ExerciseRepository exerciseRepository,
                               QuizService quizService,
                               @Qualifier("managerLessonRepository") LessonRepository managerLessonRepository) {
        this.detailRepository = detailRepository;
        this.libraryRepository = libraryRepository;
        this.objectMapper = objectMapper;
        this.studyMaterialService = studyMaterialService;
        this.flashcardRepository = flashcardRepository;
        this.exerciseRepository = exerciseRepository;
        this.quizService = quizService;
        this.managerLessonRepository = managerLessonRepository;
    }

    /**
     * Dựng dữ liệu trang học thử theo ID bài học; không tìm thấy bài thì trả về null.
     */
    public LessonStudyView buildLessonStudyView(long lessonId) {
        LessonRow lesson = managerLessonRepository.findById(lessonId).orElse(null);
        return lesson == null ? null : buildLessonStudyView(lesson);
    }

    /**
     * Dựng dữ liệu trang học thử: tài liệu, flashcard, bài luyện tập, câu hỏi nghe/đọc và chi tiết theo kỹ năng.
     */
    public LessonStudyView buildLessonStudyView(LessonRow lesson) {
        if (lesson == null) return null;
        List<StudyMaterial> materials = List.of();
        List<Flashcard> flashcards = List.of();
        List<PracticeQuizView> practiceQuizzes = new ArrayList<>();
        try {
            materials = studyMaterialService.getMaterialsByLessonId(lesson.id());
        } catch (Exception exception) {
            log.warn("Could not read study materials for lesson {}", lesson.id(), exception);
        }
        try {
            flashcards = flashcardRepository.findByLessonId(lesson.id());
        } catch (Exception exception) {
            log.warn("Could not read flashcards for lesson {}", lesson.id(), exception);
        }
        try {
            for (Exercise exercise : exerciseRepository.findAllByLessonId(lesson.id())) {
                practiceQuizzes.add(new PracticeQuizView(exercise,
                        quizService.getQuestionsForExercise(exercise.getExerciseId())));
            }
        } catch (Exception exception) {
            log.warn("Could not read practice quizzes for lesson {}", lesson.id(), exception);
        }
        SkillTypeEnum skillType = SkillTypeEnum.fromParam(lesson.skillValue());
        List<Map<String, Object>> listeningQuestions = List.of();
        List<Map<String, Object>> readingQuestions = List.of();
        String readingPassage = "";
        if (skillType == SkillTypeEnum.LISTENING) {
            try {
                listeningQuestions = findListeningQuestions(lesson.id());
            } catch (Exception exception) {
                log.warn("Could not read listening questions for lesson {}", lesson.id(), exception);
            }
        } else if (skillType == SkillTypeEnum.READING) {
            try {
                readingQuestions = findReadingQuestions(lesson.id());
                readingPassage = findReadingPassage(lesson.id());
                if ((readingPassage == null || readingPassage.isBlank()) && lesson.content() != null) {
                    readingPassage = lesson.content();
                }
            } catch (Exception exception) {
                log.warn("Could not read reading content for lesson {}", lesson.id(), exception);
            }
        }
        Map<String, Object> kanjiDetail = null;
        Map<String, Object> grammarDetail = null;
        Map<String, Object> vocabDetail = null;
        if (skillType == SkillTypeEnum.KANJI) {
            try {
                kanjiDetail = findKanjiDetail(lesson);
            } catch (Exception exception) {
                log.warn("Could not read kanji detail for lesson {}", lesson.id(), exception);
            }
        } else if (skillType == SkillTypeEnum.GRAMMAR) {
            try {
                grammarDetail = findGrammarDetail(lesson);
            } catch (Exception exception) {
                log.warn("Could not read grammar detail for lesson {}", lesson.id(), exception);
            }
        } else if (skillType == SkillTypeEnum.VOCABULARY) {
            try {
                vocabDetail = findVocabDetail(lesson);
            } catch (Exception exception) {
                log.warn("Could not read vocab detail for lesson {}", lesson.id(), exception);
            }
        }
        return new LessonStudyView(lesson,
                skillType == null ? "Khác" : skillType.getLabel(), materials, flashcards,
                listeningQuestions, readingPassage, readingQuestions, practiceQuizzes,
                kanjiDetail, grammarDetail, vocabDetail);
    }

    /**
     * Kỹ năng có thư viện nội dung không (Ngữ pháp, Từ vựng, Kanji).
     */
    public boolean supportsLibrary(SkillTypeEnum skill) {
        return skill == SkillTypeEnum.GRAMMAR || skill == SkillTypeEnum.VOCABULARY
                || skill == SkillTypeEnum.KANJI;
    }

    /**
     * Tìm mục trong thư viện của kỹ năng theo cấp độ JLPT và từ khóa.
     */
    public List<LibraryItem> findLibrary(SkillTypeEnum skill, String level, String query) {
        return switch (skill) {
            case GRAMMAR -> libraryRepository.findGrammarPoints(level, query);
            case VOCABULARY -> libraryRepository.findVocabularyEntries(level, query);
            case KANJI -> libraryRepository.findKanjiEntries(level, query);
            default -> List.of();
        };
    }

    /**
     * Lấy tiêu đề của một mục thư viện (mẫu câu, từ hoặc chữ Kanji).
     */
    public Optional<String> findLibraryTitle(SkillTypeEnum skill, Long entryId) {
        if (skill == null || entryId == null) return Optional.empty();
        Optional<Map<String, Object>> entry = findEntry(skill, entryId);
        return entry.map(row -> string(row, switch (skill) {
            case GRAMMAR -> "pattern";
            case VOCABULARY -> "word";
            case KANJI -> "character";
            default -> "";
        }));
    }

    /**
     * Lấy dữ liệu chi tiết của bài học.
     */
    public Optional<LessonDetail> findDetail(long lessonId) {
        return detailRepository.findByLessonId(lessonId);
    }

    /**
     * Lấy danh sách câu hỏi nghe của bài học; dữ liệu cũ chỉ có audio_url thì tạo một câu hỏi từ file nghe đó.
     */
    public List<Map<String, Object>> findListeningQuestions(long lessonId) {
        LessonDetail detail = findDetail(lessonId).orElse(null);
        if (detail == null) return List.of();
        List<Map<String, Object>> questions = findQuestionRows(detail);
        if (!questions.isEmpty()) return questions;
        if (detail.audioUrl() == null || detail.audioUrl().isBlank()) return List.of();
        Map<String, Object> legacyQuestion = new LinkedHashMap<>();
        legacyQuestion.put("questionAudioUrl", detail.audioUrl());
        return List.of(legacyQuestion);
    }

    /**
     * Lấy danh sách câu hỏi đọc hiểu của bài học.
     */
    public List<Map<String, Object>> findReadingQuestions(long lessonId) {
        LessonDetail detail = findDetail(lessonId).orElse(null);
        return detail == null ? List.of() : findQuestionRows(detail);
    }

    /**
     * Dựng chi tiết Kanji để hiển thị: lấy từ payload đã lưu, thiếu thì bổ sung từ thư viện Kanji và thư viện từ vựng.
     */
    public Map<String, Object> findKanjiDetail(LessonRow lesson) {
        if (lesson == null) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        LessonDetail detail = detailRepository.findByLessonId(lesson.id()).orElse(null);

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        if (detail != null && detail.payload() != null && !detail.payload().isBlank()) {
            try {
                payloadMap = objectMapper.readValue(detail.payload(), MAP_TYPE);
            } catch (Exception ignored) { }
        }

        String character = string(payloadMap, "character");
        if (character.isBlank()) {
            String title = lesson.title() == null ? "" : lesson.title().trim();
            if (title.startsWith("Hán tự:")) {
                String sub = title.substring(7).trim();
                int dash = sub.indexOf('-');
                int paren = sub.indexOf('(');
                int cut = dash > 0 ? (paren > 0 ? Math.min(dash, paren) : dash) : paren;
                character = (cut > 0 ? sub.substring(0, cut) : sub).trim();
            } else if (!title.isBlank()) {
                character = title.length() <= 2 ? title : title.substring(0, 1);
            }
        }
        result.put("character", character);

        Map<String, Object> kanjiEntry = null;
        if (!character.isBlank()) {
            kanjiEntry = libraryRepository.findKanjiByCharacter(character).orElse(null);
        } else if (detail != null && detail.sourceEntryId() != null) {
            kanjiEntry = libraryRepository.findKanjiEntry(detail.sourceEntryId()).orElse(null);
            if (kanjiEntry != null && character.isBlank()) {
                character = string(kanjiEntry, "character");
                result.put("character", character);
            }
        }

        String hanviet = string(payloadMap, "hanviet");
        if (hanviet.isBlank() && kanjiEntry != null) {
            hanviet = string(kanjiEntry, "hanviet");
            if (hanviet.contains(",")) {
                hanviet = hanviet.split(",")[0].trim();
            }
        }
        result.put("hanviet", hanviet);

        String onReading = string(payloadMap, "onReading");
        if (onReading.isBlank() && kanjiEntry != null) {
            onReading = string(kanjiEntry, "on_reading");
        }
        if (!onReading.isBlank()) {
            onReading = onReading.replace(";", "、").replace("；", "、");
        }
        result.put("onReading", onReading);

        String kunReading = string(payloadMap, "kunReading");
        if (kunReading.isBlank() && kanjiEntry != null) {
            kunReading = string(kanjiEntry, "kun_reading");
        }
        if (!kunReading.isBlank()) {
            kunReading = kunReading.replace(".", "・").replace(";", "、").replace("；", "、");
        }
        result.put("kunReading", kunReading);

        Object strokeCount = payloadMap.get("strokeCount");
        if (strokeCount == null && kanjiEntry != null) {
            strokeCount = kanjiEntry.get("stroke_count");
        }
        result.put("strokeCount", strokeCount);

        String radical = string(payloadMap, "radical");
        if (radical.isBlank() && kanjiEntry != null) {
            radical = string(kanjiEntry, "radical");
        }
        result.put("radical", radical);

        String meaning = string(payloadMap, "kanjiMeaning");
        if (meaning.isBlank() && kanjiEntry != null) {
            meaning = string(kanjiEntry, "meaning");
        }
        result.put("meaning", meaning);

        List<Map<String, String>> compounds = new ArrayList<>();
        Object rawCompounds = payloadMap.get("compounds");
        if (rawCompounds instanceof List<?> list && !list.isEmpty()) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    String word = map.get("compoundWord") != null ? map.get("compoundWord").toString().trim()
                            : (map.get("word") != null ? map.get("word").toString().trim() : "");
                    String reading = map.get("compoundReading") != null ? map.get("compoundReading").toString().trim()
                            : (map.get("reading") != null ? map.get("reading").toString().trim() : "");
                    String compMeaning = map.get("compoundMeaning") != null ? map.get("compoundMeaning").toString().trim()
                            : (map.get("meaning") != null ? map.get("meaning").toString().trim() : "");

                    if (!word.isBlank()) {
                        if (reading.isBlank() || compMeaning.isBlank()) {
                            Map<String, String> vocabInfo = libraryRepository.findVocabularyInfo(word);
                            if (reading.isBlank() && vocabInfo.containsKey("reading")) {
                                reading = vocabInfo.get("reading");
                            }
                            if (compMeaning.isBlank() && vocabInfo.containsKey("meaning")) {
                                compMeaning = vocabInfo.get("meaning");
                            }
                        }
                        Map<String, String> c = new LinkedHashMap<>();
                        c.put("compoundWord", word);
                        c.put("compoundReading", reading);
                        c.put("compoundMeaning", compMeaning);
                        compounds.add(c);
                    }
                }
            }
        }

        if (compounds.isEmpty() && kanjiEntry != null) {
            String wordsStr = string(kanjiEntry, "words");
            if (!wordsStr.isBlank()) {
                String[] words = wordsStr.split(";");
                for (String w : words) {
                    String cleanW = w.trim();
                    if (!cleanW.isEmpty()) {
                        Map<String, String> vocabInfo = libraryRepository.findVocabularyInfo(cleanW);
                        Map<String, String> c = new LinkedHashMap<>();
                        c.put("compoundWord", cleanW);
                        c.put("compoundReading", vocabInfo.getOrDefault("reading", ""));
                        c.put("compoundMeaning", vocabInfo.getOrDefault("meaning", ""));
                        compounds.add(c);
                    }
                }
            }
        }

        result.put("compounds", compounds);
        return result;
    }

    /**
     * Dựng chi tiết Ngữ pháp để hiển thị: mẫu câu, nghĩa, cấu trúc, giải thích, lưu ý và câu ví dụ;
     * thiếu thì bổ sung từ thư viện ngữ pháp.
     */
    public Map<String, Object> findGrammarDetail(LessonRow lesson) {
        if (lesson == null) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        LessonDetail detail = detailRepository.findByLessonId(lesson.id()).orElse(null);

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        if (detail != null && detail.payload() != null && !detail.payload().isBlank()) {
            try {
                payloadMap = objectMapper.readValue(detail.payload(), MAP_TYPE);
            } catch (Exception ignored) { }
        }

        String pattern = string(payloadMap, "pattern");
        if (pattern.isBlank()) {
            String title = lesson.title() == null ? "" : lesson.title().trim();
            if (title.startsWith("Ngữ pháp:")) {
                String sub = title.substring(9).trim();
                int paren = sub.indexOf('(');
                int dash = sub.indexOf('-');
                int cut = dash > 0 ? (paren > 0 ? Math.min(dash, paren) : dash) : paren;
                pattern = (cut > 0 ? sub.substring(0, cut) : sub).trim();
            } else if (!title.isBlank()) {
                pattern = title;
            }
        }

        Map<String, Object> grammarEntry = null;
        if (!pattern.isBlank()) {
            grammarEntry = libraryRepository.findGrammarByPattern(pattern).orElse(null);
        } else if (detail != null && detail.sourceEntryId() != null) {
            grammarEntry = libraryRepository.findGrammarPoint(detail.sourceEntryId()).orElse(null);
            if (grammarEntry != null && pattern.isBlank()) {
                pattern = string(grammarEntry, "pattern");
            }
        }
        result.put("pattern", pattern);

        String meaning = string(payloadMap, "meaning");
        if (meaning.isBlank() && grammarEntry != null) {
            meaning = string(grammarEntry, "meaning");
        }
        // Nghĩa ngữ pháp không được trùng tên bài học hoặc chứa "Bài ", "Ngữ pháp", "Mẫu câu"
        if (meaning != null && !meaning.isBlank()) {
            String lower = meaning.trim().toLowerCase();
            String titleLower = lesson.title() != null ? lesson.title().trim().toLowerCase() : "";
            if (lower.startsWith("bài ") || lower.contains("ngữ pháp") || lower.contains("mẫu câu")
                    || (!titleLower.isEmpty() && (lower.equals(titleLower) || lower.replace("–", "-").equals(titleLower.replace("–", "-"))))) {
                meaning = "";
            }
        }
        result.put("meaning", meaning);

        String formation = string(payloadMap, "formation");
        if (formation.isBlank() && grammarEntry != null) {
            formation = string(grammarEntry, "formation");
        }
        result.put("formation", formation);

        List<Map<String, String>> formationRows = new ArrayList<>();
        if (!formation.isBlank()) {
            String[] lines = formation.split("\\r?\\n");
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts;
                if (trimmed.contains("\t")) {
                    parts = trimmed.split("\t+", 2);
                } else if (trimmed.contains("   ")) {
                    parts = trimmed.split("\\s{3,}", 2);
                } else if (trimmed.contains(" / ")) {
                    parts = trimmed.split(" / ", 2);
                } else {
                    parts = new String[]{trimmed, ""};
                }
                Map<String, String> rowMap = new LinkedHashMap<>();
                rowMap.put("col1", parts[0].trim());
                rowMap.put("col2", parts.length > 1 ? parts[1].trim() : "");
                formationRows.add(rowMap);
            }
        }
        result.put("formationRows", formationRows);

        String description = string(payloadMap, "description");
        if (description.isBlank() && grammarEntry != null) {
            String notesVi = string(grammarEntry, "notes_vi");
            description = !notesVi.isBlank() ? notesVi : string(grammarEntry, "usage_note");
        }
        if (description.isBlank() && lesson.description() != null) {
            description = lesson.description().trim();
        }
        result.put("description", description);

        List<String> usageNotes = new ArrayList<>();
        if (!description.isBlank()) {
            String[] rawBullets = description.split("(?:\\r?\\n|❖|✦|•)+");
            for (String b : rawBullets) {
                String clean = b.trim();
                if (!clean.isEmpty()) {
                    usageNotes.add(clean);
                }
            }
        }
        result.put("usageNotes", usageNotes);

        List<Map<String, String>> examples = new ArrayList<>();
        Object rawExamples = payloadMap.get("examples");
        if (rawExamples instanceof List<?> list) {
            for (Object obj : list) {
                if (obj instanceof Map<?, ?> m) {
                    String jp = m.get("exampleJp") != null ? m.get("exampleJp").toString().trim()
                            : (m.get("jp") != null ? m.get("jp").toString().trim() : "");
                    String vi = m.get("exampleVi") != null ? m.get("exampleVi").toString().trim()
                            : (m.get("vi") != null ? m.get("vi").toString().trim() : "");
                    if (vi.isEmpty() && grammarEntry != null) {
                        vi = string(grammarEntry, "example_vi");
                    }
                    if (!jp.isEmpty() || !vi.isEmpty()) {
                        examples.add(Map.of("jp", jp, "vi", vi));
                    }
                }
            }
        }
        if (examples.isEmpty() && grammarEntry != null) {
            String ejp = string(grammarEntry, "example_jp");
            String evi = string(grammarEntry, "example_vi");
            if (!ejp.isBlank() || !evi.isBlank()) {
                examples.add(Map.of("jp", ejp, "vi", evi));
            }
        }
        result.put("examples", examples);

        return result;
    }

    /**
     * Dựng danh sách từ vựng để hiển thị: lấy từ payload đã lưu, thiếu thì bổ sung từ thư viện từ vựng.
     */
    public Map<String, Object> findVocabDetail(LessonRow lesson) {
        if (lesson == null) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        LessonDetail detail = detailRepository.findByLessonId(lesson.id()).orElse(null);

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        if (detail != null && detail.payload() != null && !detail.payload().isBlank()) {
            try {
                payloadMap = objectMapper.readValue(detail.payload(), MAP_TYPE);
            } catch (Exception ignored) { }
        }

        List<Map<String, Object>> words = new ArrayList<>();
        Object rawWords = payloadMap.get("words");
        if (rawWords instanceof List<?> list && !list.isEmpty()) {
            for (Object obj : list) {
                if (obj instanceof Map<?, ?> m) {
                    String w = m.get("word") != null ? m.get("word").toString().trim() : "";
                    String reading = m.get("wordReading") != null ? m.get("wordReading").toString().trim()
                            : (m.get("reading") != null ? m.get("reading").toString().trim() : "");
                    String meaning = m.get("wordMeaning") != null ? m.get("wordMeaning").toString().trim()
                            : (m.get("meaning") != null ? m.get("meaning").toString().trim() : "");
                    String pos = m.get("partOfSpeech") != null ? m.get("partOfSpeech").toString().trim() : "";
                    String hanviet = m.get("hanviet") != null ? m.get("hanviet").toString().trim() : "";
                    String exJp = m.get("wordExample") != null ? m.get("wordExample").toString().trim()
                            : (m.get("example_sentence") != null ? m.get("example_sentence").toString().trim()
                            : (m.get("example") != null ? m.get("example").toString().trim() : ""));
                    String exVi = m.get("wordExampleVi") != null ? m.get("wordExampleVi").toString().trim()
                            : (m.get("example_vi") != null ? m.get("example_vi").toString().trim()
                            : (m.get("exampleVi") != null ? m.get("exampleVi").toString().trim() : ""));

                    if (!w.isEmpty()) {
                        Map<String, Object> dbEntry = null;
                        if (reading.isEmpty() || meaning.isEmpty() || pos.isEmpty() || exJp.isEmpty() || exVi.isEmpty()) {
                            dbEntry = libraryRepository.findVocabularyByWord(w).orElse(null);
                        }
                        if (reading.isEmpty() && dbEntry != null) reading = string(dbEntry, "reading");
                        if (meaning.isEmpty() && dbEntry != null) meaning = string(dbEntry, "meaning");
                        if (pos.isEmpty()) {
                            pos = dbEntry != null ? formatPartOfSpeech(string(dbEntry, "part_of_speech")) : "(N)";
                        } else {
                            pos = formatPartOfSpeech(pos);
                        }
                        if (hanviet.isEmpty()) hanviet = findHanvietForWord(w);
                        if (exJp.isEmpty() && dbEntry != null) {
                            exJp = string(dbEntry, "example_sentence");
                        }
                        if (exVi.isEmpty() && dbEntry != null) {
                            exVi = string(dbEntry, "example_vi");
                        }

                        Map<String, Object> wordMap = new LinkedHashMap<>();
                        wordMap.put("word", w);
                        wordMap.put("reading", reading);
                        wordMap.put("meaning", meaning);
                        wordMap.put("partOfSpeech", pos);
                        wordMap.put("hanviet", hanviet);

                        List<Map<String, String>> exList = new ArrayList<>();
                        if (!exJp.isEmpty() || !exVi.isEmpty()) {
                            exList.add(Map.of("jp", exJp, "vi", exVi));
                        }
                        wordMap.put("examples", exList);
                        words.add(wordMap);
                    }
                }
            }
        }

        if (words.isEmpty()) {
            Map<String, Object> vocabEntry = null;
            if (detail != null && detail.sourceEntryId() != null) {
                vocabEntry = libraryRepository.findVocabularyEntry(detail.sourceEntryId()).orElse(null);
            }
            if (vocabEntry == null && lesson.title() != null) {
                String title = lesson.title().trim();
                String targetWord = title.startsWith("Từ vựng:") ? title.substring(8).trim() : title;
                int paren = targetWord.indexOf('(');
                int dash = targetWord.indexOf('-');
                int cut = dash > 0 ? (paren > 0 ? Math.min(dash, paren) : dash) : paren;
                targetWord = (cut > 0 ? targetWord.substring(0, cut) : targetWord).trim();
                if (!targetWord.isEmpty()) {
                    vocabEntry = libraryRepository.findVocabularyByWord(targetWord).orElse(null);
                }
            }
            if (vocabEntry != null) {
                String w = string(vocabEntry, "word");
                String reading = string(vocabEntry, "reading");
                String meaning = string(vocabEntry, "meaning");
                String pos = formatPartOfSpeech(string(vocabEntry, "part_of_speech"));
                String hanviet = findHanvietForWord(w);
                String exJp = string(vocabEntry, "example_sentence");
                String exVi = string(vocabEntry, "example_vi");

                Map<String, Object> wordMap = new LinkedHashMap<>();
                wordMap.put("word", w);
                wordMap.put("reading", reading);
                wordMap.put("meaning", meaning);
                wordMap.put("partOfSpeech", pos);
                wordMap.put("hanviet", hanviet);

                List<Map<String, String>> exList = new ArrayList<>();
                if (!exJp.isEmpty() || !exVi.isEmpty()) {
                    exList.add(Map.of("jp", exJp, "vi", exVi));
                }
                wordMap.put("examples", exList);
                words.add(wordMap);
            }
        }

        result.put("words", words);
        return result;
    }

    /**
     * Ghép âm Hán Việt cho từng chữ Kanji trong một từ (mỗi chữ lấy âm đầu tiên).
     */
    public String findHanvietForWord(String word) {
        if (word == null || word.isBlank()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') {
                String hv = libraryRepository.findHanvietByCharacter(String.valueOf(c));
                if (!hv.isBlank()) {
                    if (sb.length() > 0) sb.append(" ");
                    if (hv.contains(",")) hv = hv.split(",")[0].trim();
                    sb.append(hv.toUpperCase());
                }
            }
        }
        return sb.toString();
    }

    /**
     * Chuẩn hóa từ loại về nhãn ngắn như (N), (V), (Adj).
     */
    public String formatPartOfSpeech(String rawPos) {
        return LessonLibraryRepository.formatPartOfSpeech(rawPos);
    }

    /**
     * Lấy đoạn văn đọc hiểu của bài học: ưu tiên body, sau đó là trường passage trong payload.
     */
    public String findReadingPassage(long lessonId) {
        Optional<LessonDetail> detailOpt = findDetail(lessonId);
        if (detailOpt.isPresent()) {
            LessonDetail detail = detailOpt.get();
            if (detail.body() != null && !detail.body().isBlank()) {
                return detail.body();
            }
            if (detail.payload() != null && !detail.payload().isBlank()) {
                try {
                    Map<String, Object> map = objectMapper.readValue(detail.payload(), MAP_TYPE);
                    Object passage = map.get("passage");
                    if (passage != null && !passage.toString().isBlank()) {
                        return passage.toString();
                    }
                } catch (Exception ignored) {}
            }
        }
        return "";
    }

    /**
     * Đọc danh sách câu hỏi trong payload của bài học.
     */
    private List<Map<String, Object>> findQuestionRows(LessonDetail detail) {
        if (detail.payload() != null && !detail.payload().isBlank()) {
            try {
                Map<String, Object> payload = objectMapper.readValue(detail.payload(), MAP_TYPE);
                Object rawQuestions = payload.get("questions");
                if (rawQuestions instanceof List<?> questions) {
                    List<Map<String, Object>> result = new ArrayList<>();
                    for (Object question : questions) {
                        if (question instanceof Map<?, ?> values) {
                            Map<String, Object> row = new LinkedHashMap<>();
                            values.forEach((key, value) -> {
                                if (key instanceof String textKey) row.put(textKey, value);
                            });
                            result.add(row);
                        }
                    }
                    if (!result.isEmpty()) return List.copyOf(result);
                }
            } catch (Exception ignored) { /* Fall back to legacy audio_url/body fields below. */ }
        }
        return List.of();
    }

    /**
     * Dựng dữ liệu cho form thêm/sửa bài học: thông tin chung, dữ liệu kỹ năng đã lưu
     * và dữ liệu từ mục thư viện được chọn (nếu có).
     */
    public Map<String, Object> buildForm(SkillTypeEnum skill, Long entryId,
                                         LessonRow lesson, LessonDetail detail) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("title", lesson == null ? "" : lesson.title());
        form.put("sectionName", lesson == null ? "" : value(lesson.sectionName()));
        form.put("description", lesson == null ? "" : value(lesson.description()));
        form.put("passage", lesson == null ? "" : value(lesson.content()));
        form.put("durationMinutes", lesson == null ? "" : lesson.durationMinutes());
        form.put("freePreview", lesson != null && lesson.freePreview());
        form.put("status", lesson == null ? "ACTIVE" : lesson.status().name());
        form.put("examples", List.of(Map.of("exampleJp", "", "exampleVi", "", "jp", "", "vi", "")));
        Map<String, String> defaultWord = new LinkedHashMap<>();
        defaultWord.put("word", "");
        defaultWord.put("wordReading", "");
        defaultWord.put("reading", "");
        defaultWord.put("wordMeaning", "");
        defaultWord.put("meaning", "");
        defaultWord.put("partOfSpeech", "(N)");
        defaultWord.put("hanviet", "");
        defaultWord.put("wordExample", "");
        defaultWord.put("example", "");
        defaultWord.put("wordExampleVi", "");
        defaultWord.put("exampleVi", "");
        form.put("words", List.of(defaultWord));
        form.put("compounds", List.of(Map.of("compoundWord", "", "compoundMeaning", "")));
        Map<String, String> defaultQuestion = new LinkedHashMap<>();
        defaultQuestion.put("questionText", "");
        defaultQuestion.put("optionA", "");
        defaultQuestion.put("optionB", "");
        defaultQuestion.put("optionC", "");
        defaultQuestion.put("optionD", "");
        defaultQuestion.put("correct", "0");
        defaultQuestion.put("questionAudioUrl", "");
        form.put("questions", List.of(defaultQuestion));

        boolean hasListeningQuestions = false;
        if (detail != null) {
            form.put("audioUrl", value(detail.audioUrl()));
            form.put("body", value(detail.body()));
            if (skill == SkillTypeEnum.READING && detail.body() != null && !detail.body().isBlank()) {
                form.put("passage", detail.body());
            }
            if (detail.payload() != null && !detail.payload().isBlank()) {
                try {
                    Map<String, Object> savedPayload = objectMapper.readValue(detail.payload(), MAP_TYPE);
                    form.putAll(savedPayload);
                    hasListeningQuestions = skill == SkillTypeEnum.LISTENING
                            && savedPayload.get("questions") instanceof List<?> questions && !questions.isEmpty();
                }
                catch (Exception ignored) { /* Keep the safe defaults when old payload JSON is malformed. */ }
            }
            if (skill == SkillTypeEnum.LISTENING && !hasListeningQuestions) {
                Map<String, String> legacyQuestion = new LinkedHashMap<>();
                legacyQuestion.put("questionAudioUrl", value(detail.audioUrl()));
                legacyQuestion.put("questionText", "");
                legacyQuestion.put("optionA", "");
                legacyQuestion.put("optionB", "");
                legacyQuestion.put("optionC", "");
                legacyQuestion.put("optionD", "");
                legacyQuestion.put("correct", "0");
                form.put("questions", List.of(legacyQuestion));
            }
        }

        if (entryId != null) {
            findEntry(skill, entryId).ifPresent(row -> applyEntry(form, skill, row));
        }

        if (skill == SkillTypeEnum.GRAMMAR) {
            Object exObj = form.get("examples");
            List<Map<String, String>> normalizedExamples = new ArrayList<>();
            if (exObj instanceof List<?> list && !list.isEmpty()) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> m) {
                        String jp = string(m, "exampleJp");
                        if (jp.isBlank()) jp = string(m, "jp");
                        String vi = string(m, "exampleVi");
                        if (vi.isBlank()) vi = string(m, "vi");
                        if (!jp.isBlank() || !vi.isBlank()) {
                            Map<String, String> row = new LinkedHashMap<>();
                            row.put("exampleJp", jp);
                            row.put("exampleVi", vi);
                            row.put("jp", jp);
                            row.put("vi", vi);
                            normalizedExamples.add(row);
                        }
                    }
                }
            }
            if (normalizedExamples.isEmpty()) {
                Map<String, Object> gEntry = null;
                if (entryId != null) {
                    gEntry = findEntry(skill, entryId).orElse(null);
                } else if (detail != null && detail.sourceEntryId() != null) {
                    gEntry = libraryRepository.findGrammarPoint(detail.sourceEntryId()).orElse(null);
                }
                if (gEntry == null) {
                    String pat = string(form, "pattern");
                    if (pat.isBlank() && lesson != null && lesson.title() != null) {
                        pat = lesson.title().trim();
                    }
                    if (!pat.isBlank()) {
                        gEntry = libraryRepository.findGrammarByPattern(pat).orElse(null);
                    }
                }
                if (gEntry != null) {
                    String ejp = string(gEntry, "example_jp");
                    String evi = string(gEntry, "example_vi");
                    if (!ejp.isBlank() || !evi.isBlank()) {
                        Map<String, String> row = new LinkedHashMap<>();
                        row.put("exampleJp", ejp);
                        row.put("exampleVi", evi);
                        row.put("jp", ejp);
                        row.put("vi", evi);
                        normalizedExamples.add(row);
                    }
                }
            }
            if (!normalizedExamples.isEmpty()) {
                form.put("examples", normalizedExamples);
            }
        } else if (skill == SkillTypeEnum.VOCABULARY) {
            Object wordsObj = form.get("words");
            List<Map<String, String>> enrichedWords = new ArrayList<>();
            if (wordsObj instanceof List<?> list && !list.isEmpty()) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> m) {
                        String w = string(m, "word");
                        String r = string(m, "wordReading");
                        if (r.isBlank()) r = string(m, "reading");
                        String meaning = string(m, "wordMeaning");
                        if (meaning.isBlank()) meaning = string(m, "meaning");
                        String pos = string(m, "partOfSpeech");
                        String hanviet = string(m, "hanviet");
                        String exJp = string(m, "wordExample");
                        if (exJp.isBlank()) exJp = string(m, "example");
                        if (exJp.isBlank()) exJp = string(m, "example_sentence");
                        String exVi = string(m, "wordExampleVi");
                        if (exVi.isBlank()) exVi = string(m, "exampleVi");
                        if (exVi.isBlank()) exVi = string(m, "example_vi");

                        if (!w.isBlank()) {
                            if (r.isBlank() || meaning.isBlank() || pos.isBlank() || exJp.isBlank() || exVi.isBlank()) {
                                Map<String, Object> dbEntry = libraryRepository.findVocabularyByWord(w).orElse(null);
                                if (dbEntry != null) {
                                    if (r.isBlank()) r = string(dbEntry, "reading");
                                    if (meaning.isBlank()) meaning = string(dbEntry, "meaning");
                                    if (pos.isBlank()) pos = formatPartOfSpeech(string(dbEntry, "part_of_speech"));
                                    if (exJp.isBlank()) exJp = string(dbEntry, "example_sentence");
                                    if (exVi.isBlank()) exVi = string(dbEntry, "example_vi");
                                }
                            }
                            if (hanviet.isBlank()) hanviet = findHanvietForWord(w);
                            if (pos.isBlank()) pos = "(N)";

                            Map<String, String> row = new LinkedHashMap<>();
                            row.put("word", w);
                            row.put("wordReading", r);
                            row.put("reading", r);
                            row.put("wordMeaning", meaning);
                            row.put("meaning", meaning);
                            row.put("partOfSpeech", pos);
                            row.put("hanviet", hanviet);
                            row.put("wordExample", exJp);
                            row.put("example", exJp);
                            row.put("wordExampleVi", exVi);
                            row.put("exampleVi", exVi);
                            enrichedWords.add(row);
                        }
                    }
                }
            }
            if (enrichedWords.isEmpty()) {
                Map<String, Object> dbEntry = null;
                if (entryId != null) {
                    dbEntry = findEntry(skill, entryId).orElse(null);
                } else if (detail != null && detail.sourceEntryId() != null) {
                    dbEntry = libraryRepository.findVocabularyEntry(detail.sourceEntryId()).orElse(null);
                }
                if (dbEntry == null && lesson != null && lesson.title() != null) {
                    String title = lesson.title().trim();
                    String targetWord = title.startsWith("Từ vựng:") ? title.substring(8).trim() : title;
                    int paren = targetWord.indexOf('(');
                    int dash = targetWord.indexOf('-');
                    int cut = dash > 0 ? (paren > 0 ? Math.min(dash, paren) : dash) : paren;
                    targetWord = (cut > 0 ? targetWord.substring(0, cut) : targetWord).trim();
                    if (!targetWord.isEmpty()) {
                        dbEntry = libraryRepository.findVocabularyByWord(targetWord).orElse(null);
                    }
                }
                if (dbEntry != null) {
                    String w = string(dbEntry, "word");
                    String r = string(dbEntry, "reading");
                    String meaning = string(dbEntry, "meaning");
                    String pos = formatPartOfSpeech(string(dbEntry, "part_of_speech"));
                    String hanviet = findHanvietForWord(w);
                    String exJp = string(dbEntry, "example_sentence");
                    String exVi = string(dbEntry, "example_vi");

                    Map<String, String> row = new LinkedHashMap<>();
                    row.put("word", w);
                    row.put("wordReading", r);
                    row.put("reading", r);
                    row.put("wordMeaning", meaning);
                    row.put("meaning", meaning);
                    row.put("partOfSpeech", pos);
                    row.put("hanviet", hanviet);
                    row.put("wordExample", exJp);
                    row.put("example", exJp);
                    row.put("wordExampleVi", exVi);
                    row.put("exampleVi", exVi);
                    enrichedWords.add(row);
                }
            }
            if (!enrichedWords.isEmpty()) {
                form.put("words", enrichedWords);
            }
        }
        if (skill == SkillTypeEnum.READING) {
            Object curPassage = form.get("passage");
            if (curPassage == null || curPassage.toString().isBlank()) {
                if (detail != null && detail.body() != null && !detail.body().isBlank()) {
                    form.put("passage", detail.body());
                } else if (lesson != null && lesson.content() != null && !lesson.content().isBlank()) {
                    form.put("passage", lesson.content());
                }
            }
        }
        return form;
    }

    /**
     * Lưu dữ liệu chi tiết theo kỹ năng của bài học; có thể thêm mới mục vào thư viện.
     * Trả về ID mục thư viện được liên kết (null nếu không liên kết).
     */
    public Long save(long lessonId, SkillTypeEnum skill, Long sourceEntryId,
                     MultiValueMap<String, String> params, boolean saveToLibrary, String level) {
        validateDetail(skill, params);
        Long entryId = sourceEntryId;
        if (saveToLibrary && supportsLibrary(skill)) entryId = createLibraryEntry(skill, params, level);
        entryId = existingEntryOrNull(skill, entryId);
        Map<String, Object> payload = payload(params, skill);
        String json;
        try { json = objectMapper.writeValueAsString(payload); }
        catch (Exception exception) { throw new IllegalArgumentException("Dữ liệu bài học không hợp lệ.", exception); }
        String audio = skill == SkillTypeEnum.LISTENING
                ? first(params, "questionAudioUrl")
                : first(params, "audioUrl");
        String body = skill == SkillTypeEnum.LISTENING ? "" : first(params, "passage");
        detailRepository.save(lessonId, skill.getValue(), entryId, audio, body, json);
        return entryId;
    }

    /**
     * lesson_details có khóa ngoại tới các bảng thư viện, nên chỉ giữ ID thực sự tồn tại trong thư viện của kỹ năng này;
     * các trường hợp khác (kỹ năng khác, mục đã xóa, 0) đều lưu là không liên kết.
     */
    private Long existingEntryOrNull(SkillTypeEnum skill, Long entryId) {
        if (entryId == null || entryId <= 0) return null;
        boolean exists = switch (skill) {
            case KANJI -> libraryRepository.findKanjiEntry(entryId).isPresent();
            case GRAMMAR -> libraryRepository.findGrammarPoint(entryId).isPresent();
            case VOCABULARY -> libraryRepository.findVocabularyEntry(entryId).isPresent();
            default -> false;
        };
        return exists ? entryId : null;
    }

    /**
     * Tạo payload JSON từ dữ liệu form theo các trường của từng kỹ năng, kèm các danh sách dòng (ví dụ, câu hỏi...).
     */
    private Map<String, Object> payload(MultiValueMap<String, String> params, SkillTypeEnum skill) {
        Map<String, Object> result = new LinkedHashMap<>();
        String[] fields = switch (skill) {
            case GRAMMAR -> new String[]{"pattern", "meaning", "description", "formation", "notes", "exampleJp", "exampleVi"};
            case VOCABULARY -> new String[]{"description", "word", "wordReading", "wordMeaning", "partOfSpeech", "hanviet", "wordExample", "wordExampleVi"};
            case KANJI -> new String[]{"character", "hanviet", "onReading", "kunReading", "kanjiMeaning", "strokeCount", "radical", "nanori", "compoundWord", "compoundReading", "compoundMeaning"};
            case LISTENING -> new String[]{"description"};
            case READING -> new String[]{"passage"};
        };
        for (String field : fields) {
            List<String> values = params.get(field);
            if (values != null && values.size() > 1) result.put(field, values);
            else if (values != null) result.put(field, values.get(0));
        }
        if (skill == SkillTypeEnum.READING) {
            String passage = first(params, "passage");
            if (!passage.isBlank()) {
                result.put("passage", passage);
            }
            result.put("questions", rows(params, "questionText", "optionA", "optionB", "optionC", "optionD", "correct"));
        } else if (skill == SkillTypeEnum.LISTENING) {
            result.put("questions", rows(params, "questionAudioUrl", "questionText", "optionA", "optionB", "optionC", "optionD", "correct"));
        } else if (skill == SkillTypeEnum.GRAMMAR) {
            result.put("examples", rows(params, "exampleJp", "exampleVi"));
        } else if (skill == SkillTypeEnum.VOCABULARY) {
            result.put("words", rows(params, "word", "wordReading", "wordMeaning", "partOfSpeech", "hanviet", "wordExample", "wordExampleVi"));
        } else if (skill == SkillTypeEnum.KANJI) {
            result.put("compounds", rows(params, "compoundWord", "compoundReading", "compoundMeaning"));
        }
        return result;
    }

    /**
     * Gom các tham số dạng mảng thành danh sách dòng, bỏ qua dòng trống hoàn toàn.
     */
    private List<Map<String, String>> rows(MultiValueMap<String, String> params, String... keys) {
        int count = keys.length == 0 ? 0 : params.getOrDefault(keys[0], List.of()).size();
        List<Map<String, String>> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            Map<String, String> row = new LinkedHashMap<>();
            boolean hasValue = false;
            for (String key : keys) {
                List<String> values = params.get(key);
                String value = values == null || index >= values.size() ? "" : value(values.get(index));
                row.put(key, value);
                hasValue |= !value.isBlank();
            }
            if (hasValue) result.add(row);
        }
        return result;
    }

    /**
     * Điền dữ liệu của mục thư viện vào form theo kỹ năng.
     */
    private void applyEntry(Map<String, Object> form, SkillTypeEnum skill, Map<String, Object> row) {
        switch (skill) {
            case GRAMMAR -> {
                String pattern = string(row, "pattern");
                String meaning = string(row, "meaning");
                String formation = string(row, "formation");
                String notesVi = string(row, "notes_vi");
                String usageNote = string(row, "usage_note");
                String desc = !notesVi.isBlank() ? notesVi : usageNote;
                form.put("pattern", pattern);
                form.put("meaning", meaning);
                form.put("formation", formation);
                form.put("description", desc);
                if (form.get("title") == null || form.get("title").toString().isBlank()) {
                    form.put("title", "Ngữ pháp: " + pattern + (!meaning.isBlank() ? " (" + meaning + ")" : ""));
                }
                Map<String, String> exMap = new LinkedHashMap<>();
                exMap.put("exampleJp", string(row, "example_jp"));
                exMap.put("exampleVi", string(row, "example_vi"));
                exMap.put("jp", string(row, "example_jp"));
                exMap.put("vi", string(row, "example_vi"));
                form.put("examples", List.of(exMap));
            }
            case VOCABULARY -> {
                String word = string(row, "word");
                String reading = string(row, "reading");
                String meaning = string(row, "meaning");
                String pos = formatPartOfSpeech(string(row, "part_of_speech"));
                String hanviet = findHanvietForWord(word);
                String exJp = string(row, "example_sentence");
                String exVi = string(row, "example_vi");
                if (form.get("title") == null || form.get("title").toString().isBlank()) {
                    form.put("title", "Từ vựng: " + word + (!reading.isBlank() ? " (" + reading + ")" : "") + (!meaning.isBlank() ? " - " + meaning : ""));
                }
                Map<String, String> wordRow = new LinkedHashMap<>();
                wordRow.put("word", word);
                wordRow.put("wordReading", reading);
                wordRow.put("reading", reading);
                wordRow.put("wordMeaning", meaning);
                wordRow.put("meaning", meaning);
                wordRow.put("partOfSpeech", pos);
                wordRow.put("hanviet", hanviet);
                wordRow.put("wordExample", exJp);
                wordRow.put("example", exJp);
                wordRow.put("wordExampleVi", exVi);
                wordRow.put("exampleVi", exVi);
                form.put("words", List.of(wordRow));
            }
            case KANJI -> {
                String character = string(row, "character");
                String kanjiMeaning = string(row, "meaning");
                String hanviet = string(row, "hanviet");
                if (hanviet.contains(",")) {
                    hanviet = hanviet.split(",")[0].trim();
                }
                String onRead = string(row, "on_reading").replace(";", "、").replace("；", "、");
                String kunRead = string(row, "kun_reading").replace(".", "・").replace(";", "、").replace("；", "、");
                form.put("character", character);
                form.put("hanviet", hanviet);
                form.put("onReading", onRead);
                form.put("kunReading", kunRead);
                form.put("kanjiMeaning", kanjiMeaning);
                form.put("strokeCount", row.get("stroke_count"));
                form.put("radical", string(row, "radical"));
                form.put("nanori", string(row, "nanori"));
                if (form.get("title") == null || form.get("title").toString().isBlank()) {
                    form.put("title", "Hán tự: " + character + (!hanviet.isBlank() ? " (" + hanviet + ")" : (!kanjiMeaning.isBlank() ? " - " + kanjiMeaning : "")));
                }

                String wordsStr = string(row, "words");
                List<Map<String, String>> compounds = new ArrayList<>();
                if (!wordsStr.isBlank()) {
                    String[] words = wordsStr.split(";");
                    for (String w : words) {
                        String cleanW = w.trim();
                        if (!cleanW.isEmpty()) {
                            Map<String, String> vocabInfo = libraryRepository.findVocabularyInfo(cleanW);
                            Map<String, String> cMap = new LinkedHashMap<>();
                            cMap.put("compoundWord", cleanW);
                            cMap.put("compoundReading", vocabInfo.getOrDefault("reading", ""));
                            cMap.put("compoundMeaning", vocabInfo.getOrDefault("meaning", ""));
                            compounds.add(cMap);
                        }
                    }
                }
                if (!compounds.isEmpty()) {
                    form.put("compounds", compounds);
                }
            }
            default -> { }
        }
    }

    /**
     * Thêm mục mới vào thư viện của kỹ năng từ dữ liệu form, trả về ID vừa tạo.
     */
    private Long createLibraryEntry(SkillTypeEnum skill, MultiValueMap<String, String> params, String level) {
        return switch (skill) {
            case GRAMMAR -> libraryRepository.insertGrammarPoint(first(params, "pattern"), first(params, "meaning"),
                    first(params, "description"), first(params, "formation"), first(params, "exampleJp"), first(params, "exampleVi"), level);
            case VOCABULARY -> libraryRepository.insertVocabularyEntry(first(params, "word"), first(params, "wordReading"),
                    first(params, "partOfSpeech"), first(params, "wordMeaning"), first(params, "wordExample"), first(params, "wordExampleVi"), level);
            case KANJI -> libraryRepository.insertKanjiEntry(first(params, "character"), first(params, "onReading"),
                    first(params, "kunReading"), first(params, "kanjiMeaning"), integer(first(params, "strokeCount")),
                    first(params, "radical"), level);
            default -> null;
        };
    }

    /**
     * Lấy một mục thư viện theo kỹ năng và ID.
     */
    private Optional<Map<String, Object>> findEntry(SkillTypeEnum skill, long id) {
        return switch (skill) {
            case GRAMMAR -> libraryRepository.findGrammarPoint(id);
            case VOCABULARY -> libraryRepository.findVocabularyEntry(id);
            case KANJI -> libraryRepository.findKanjiEntry(id);
            default -> Optional.empty();
        };
    }

    /**
     * Kiểm tra dữ liệu form theo kỹ năng của bài học.
     */
    public void validateDetail(SkillTypeEnum skill, MultiValueMap<String, String> params) {
        if (skill == null || params == null) return;
        switch (skill) {
            case VOCABULARY -> validateVocabulary(params);
            case KANJI -> validateKanji(params);
            case GRAMMAR -> validateGrammar(params);
            case READING -> validateReading(params);
            case LISTENING -> validateListening(params);
        }
    }

    private static final java.util.regex.Pattern JAPANESE_PATTERN =
            java.util.regex.Pattern.compile("^[\\u3040-\\u309F\\u30A0-\\u30FF\\u4E00-\\u9FAF\\u3400-\\u4DBFー\\s\\u3000-\\u303F]+$");
    private static final java.util.regex.Pattern HIRAGANA_PATTERN =
            java.util.regex.Pattern.compile("^[\\u3040-\\u309Fー\\s]+$");
    private static final java.util.regex.Pattern KANJI_PATTERN =
            java.util.regex.Pattern.compile("^[\\u4E00-\\u9FAF\\u3400-\\u4DBF]+$");
    private static final java.util.regex.Pattern ON_KUN_PATTERN =
            java.util.regex.Pattern.compile("^[\\u3040-\\u309F\\u30A0-\\u30FFー・\\s]+$");

    /**
     * Kiểm tra dữ liệu bài Từ vựng: cần ít nhất một từ, kiểm tra cách đọc, nghĩa, từ loại và câu ví dụ.
     */
    private void validateVocabulary(MultiValueMap<String, String> params) {
        List<String> words = params.get("word");
        List<String> readings = params.get("wordReading") != null ? params.get("wordReading") : params.get("reading");
        List<String> meanings = params.get("wordMeaning") != null ? params.get("wordMeaning") : params.get("meaning");
        List<String> posList = params.get("partOfSpeech");
        List<String> examples = params.get("wordExample") != null ? params.get("wordExample") : params.get("example");
        List<String> exampleVis = params.get("wordExampleVi") != null ? params.get("wordExampleVi") : params.get("exampleVi");

        boolean hasWord = false;
        int count = words == null ? 0 : words.size();
        java.util.Set<String> seenWords = new java.util.HashSet<>();
        for (int i = 0; i < count; i++) {
            String w = words.get(i) == null ? "" : words.get(i).trim();
            if (w.isBlank()) continue;
            hasWord = true;
            if (w.length() > 50) {
                throw new IllegalArgumentException("Từ vựng thứ " + (i + 1) + " tối đa 50 ký tự.");
            }
            if (!JAPANESE_PATTERN.matcher(w).matches()) {
                throw new IllegalArgumentException("Từ vựng “" + w + "” phải được viết bằng tiếng Nhật (Hiragana, Katakana, hoặc Kanji).");
            }
            if (!seenWords.add(w.toLowerCase())) {
                throw new IllegalArgumentException("Từ vựng “" + w + "” bị trùng lặp trong bài học.");
            }
            String reading = readings != null && i < readings.size() ? value(readings.get(i)).trim() : "";
            if (reading.isBlank()) {
                throw new IllegalArgumentException("Vui lòng nhập cách đọc cho từ: “" + w + "”.");
            }
            if (reading.length() > 50) {
                throw new IllegalArgumentException("Cách đọc của từ “" + w + "” tối đa 50 ký tự.");
            }
            if (!HIRAGANA_PATTERN.matcher(reading).matches()) {
                throw new IllegalArgumentException("Cách đọc của từ “" + w + "” phải được viết bằng chữ Hiragana.");
            }
            String pos = posList != null && i < posList.size() ? value(posList.get(i)).trim() : "";
            if (pos.isBlank()) {
                throw new IllegalArgumentException("Vui lòng nhập từ loại cho từ: “" + w + "”.");
            }
            String meaning = meanings != null && i < meanings.size() ? value(meanings.get(i)).trim() : "";
            if (meaning.isBlank()) {
                throw new IllegalArgumentException("Vui lòng nhập ý nghĩa cho từ: “" + w + "”.");
            }
            if (meaning.length() > 255) {
                throw new IllegalArgumentException("Ý nghĩa của từ “" + w + "” tối đa 255 ký tự.");
            }
            String exJp = examples != null && i < examples.size() ? value(examples.get(i)).trim() : "";
            String exVi = exampleVis != null && i < exampleVis.size() ? value(exampleVis.get(i)).trim() : "";
            if (!exJp.isBlank() && !JAPANESE_PATTERN.matcher(exJp).matches()) {
                throw new IllegalArgumentException("Câu ví dụ tiếng Nhật của từ “" + w + "” phải được viết bằng tiếng Nhật.");
            }
            if (!exJp.isBlank() && exVi.isBlank()) {
                throw new IllegalArgumentException("Vui lòng nhập câu dịch tiếng Việt cho ví dụ của từ: “" + w + "”.");
            }
            if (exJp.isBlank() && !exVi.isBlank()) {
                throw new IllegalArgumentException("Vui lòng nhập câu ví dụ tiếng Nhật cho ví dụ của từ: “" + w + "”.");
            }
        }
        if (!hasWord) {
            throw new IllegalArgumentException("Bài học Từ vựng phải có ít nhất 1 từ vựng.");
        }
    }

    /**
     * Kiểm tra dữ liệu bài Kanji: đúng một chữ Hán hợp lệ, âm On/Kun, nghĩa, số nét và các trường liên quan.
     */
    private void validateKanji(MultiValueMap<String, String> params) {
        String character = first(params, "character").trim();
        if (character.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập chữ Hán (Kanji).");
        }
        if (character.codePointCount(0, character.length()) != 1) {
            throw new IllegalArgumentException("Chữ Hán chỉ được nhập đúng 1 ký tự.");
        }
        if (!KANJI_PATTERN.matcher(character).matches()) {
            throw new IllegalArgumentException("Chữ Hán phải là một ký tự Kanji hợp lệ.");
        }

        String radical = first(params, "radical").trim();
        if (!radical.isBlank() && !KANJI_PATTERN.matcher(radical).matches()) {
            throw new IllegalArgumentException("Bộ thủ phải là chữ Kanji hợp lệ.");
        }

        String hanviet = first(params, "hanviet").trim();
        if (hanviet.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập âm Hán Việt cho chữ Hán.");
        }
        if (hanviet.length() > 50) {
            throw new IllegalArgumentException("Âm Hán Việt tối đa 50 ký tự.");
        }

        String strokeStr = first(params, "strokeCount").trim();
        if (strokeStr.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập số nét của chữ Hán.");
        }
        try {
            int strokes = Integer.parseInt(strokeStr);
            if (strokes < 1 || strokes > 40) {
                throw new IllegalArgumentException("Số nét chữ Hán phải là số nguyên dương từ 1 đến 40 nét.");
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Số nét chữ Hán không hợp lệ.");
        }

        String meaning = first(params, "kanjiMeaning").trim();
        if (meaning.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập nghĩa của chữ Hán.");
        }
        if (meaning.length() > 200) {
            throw new IllegalArgumentException("Nghĩa chữ Hán tối đa 200 ký tự.");
        }

        String on = first(params, "onReading").trim();
        String kun = first(params, "kunReading").trim();
        if (on.isBlank() && kun.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập ít nhất một âm On hoặc âm Kun cho chữ Hán.");
        }
        if (!on.isBlank() && !ON_KUN_PATTERN.matcher(on).matches()) {
            throw new IllegalArgumentException("Âm On phải được viết bằng tiếng Nhật (Hiragana hoặc Katakana).");
        }
        if (!kun.isBlank() && !ON_KUN_PATTERN.matcher(kun).matches()) {
            throw new IllegalArgumentException("Âm Kun phải được viết bằng tiếng Nhật (Hiragana hoặc Katakana).");
        }
    }

    /**
     * Kiểm tra dữ liệu bài Ngữ pháp: mẫu câu, nghĩa, cấu trúc và câu ví dụ.
     */
    private void validateGrammar(MultiValueMap<String, String> params) {
        String pattern = first(params, "pattern").trim();
        if (pattern.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập mẫu ngữ pháp (ví dụ: 〜てはいけない).");
        }
        if (pattern.length() > 100) {
            throw new IllegalArgumentException("Mẫu ngữ pháp tối đa 100 ký tự.");
        }

        String meaning = first(params, "meaning").trim();
        if (meaning.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập ý nghĩa của mẫu ngữ pháp.");
        }
        if (meaning.length() > 255) {
            throw new IllegalArgumentException("Ý nghĩa mẫu ngữ pháp tối đa 255 ký tự.");
        }

        String formation = first(params, "formation").trim();
        if (formation.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập cấu trúc kết hợp ngữ pháp.");
        }
        if (formation.length() > 500) {
            throw new IllegalArgumentException("Cấu trúc kết hợp tối đa 500 ký tự.");
        }

        String description = first(params, "description").trim();
        if (description.length() > 1000) {
            throw new IllegalArgumentException("Giải thích cách dùng tối đa 1000 ký tự.");
        }

        List<String> exJpList = params.get("exampleJp");
        List<String> exViList = params.get("exampleVi");
        if (exJpList != null) {
            for (int i = 0; i < exJpList.size(); i++) {
                String jp = exJpList.get(i) == null ? "" : exJpList.get(i).trim();
                String vi = exViList != null && i < exViList.size() && exViList.get(i) != null ? exViList.get(i).trim() : "";
                if (!jp.isBlank() && vi.isBlank()) {
                    throw new IllegalArgumentException("Vui lòng nhập bản dịch tiếng Việt cho câu ví dụ " + (i + 1) + ": “" + jp + "”.");
                }
            }
        }
    }

    /**
     * Kiểm tra dữ liệu bài Đọc hiểu: đoạn văn và các câu hỏi.
     */
    private void validateReading(MultiValueMap<String, String> params) {
        String passage = first(params, "passage");
        String stripped = passage.replaceAll("<[^>]*>", "").replaceAll("&nbsp;", " ").trim();
        if (stripped.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập nội dung đoạn văn cho bài Đọc hiểu.");
        }
        if (passage.length() > 20000) {
            throw new IllegalArgumentException("Nội dung đoạn văn tối đa 20.000 ký tự.");
        }

        List<String> questions = params.get("questionText");
        List<String> optA = params.get("optionA");
        List<String> optB = params.get("optionB");
        List<String> optC = params.get("optionC");
        List<String> optD = params.get("optionD");

        int qCount = questions == null ? 0 : questions.size();
        if (qCount == 0) {
            throw new IllegalArgumentException("Bài Đọc hiểu phải có ít nhất 1 câu hỏi.");
        }
        boolean hasValidQuestion = false;
        for (int i = 0; i < qCount; i++) {
            String qText = questions.get(i) == null ? "" : questions.get(i).trim();
            if (qText.isBlank()) {
                throw new IllegalArgumentException("Vui lòng nhập nội dung cho câu hỏi số " + (i + 1) + ".");
            }
            hasValidQuestion = true;
            int optionCount = 0;
            if (optA != null && i < optA.size() && !optA.get(i).trim().isBlank()) optionCount++;
            if (optB != null && i < optB.size() && !optB.get(i).trim().isBlank()) optionCount++;
            if (optC != null && i < optC.size() && !optC.get(i).trim().isBlank()) optionCount++;
            if (optD != null && i < optD.size() && !optD.get(i).trim().isBlank()) optionCount++;
            if (optionCount < 2) {
                throw new IllegalArgumentException("Mỗi câu hỏi phải có ít nhất 2 đáp án.");
            }
        }
        if (!hasValidQuestion) {
            throw new IllegalArgumentException("Bài Đọc hiểu phải có ít nhất 1 câu hỏi.");
        }
    }

    /**
     * Kiểm tra dữ liệu bài Nghe hiểu: file nghe và các câu hỏi.
     */
    private void validateListening(MultiValueMap<String, String> params) {
        String audioUrl = first(params, "audioUrl").trim();
        String questionAudioUrl = first(params, "questionAudioUrl").trim();
        if (audioUrl.isBlank() && questionAudioUrl.isBlank()) {
            throw new IllegalArgumentException("Vui lòng chọn file nghe hoặc nhập URL file nghe hợp lệ.");
        }

        List<String> questions = params.get("questionText");
        List<String> optA = params.get("optionA");
        List<String> optB = params.get("optionB");
        List<String> optC = params.get("optionC");
        List<String> optD = params.get("optionD");

        int qCount = questions == null ? 0 : questions.size();
        if (qCount == 0) {
            throw new IllegalArgumentException("Bài Nghe hiểu phải có ít nhất 1 câu hỏi.");
        }
        boolean hasValidQuestion = false;
        for (int i = 0; i < qCount; i++) {
            String qText = questions.get(i) == null ? "" : questions.get(i).trim();
            if (qText.isBlank()) {
                throw new IllegalArgumentException("Vui lòng nhập nội dung cho câu hỏi nghe số " + (i + 1) + ".");
            }
            hasValidQuestion = true;
            int optionCount = 0;
            if (optA != null && i < optA.size() && !optA.get(i).trim().isBlank()) optionCount++;
            if (optB != null && i < optB.size() && !optB.get(i).trim().isBlank()) optionCount++;
            if (optC != null && i < optC.size() && !optC.get(i).trim().isBlank()) optionCount++;
            if (optD != null && i < optD.size() && !optD.get(i).trim().isBlank()) optionCount++;
            if (optionCount < 2) {
                throw new IllegalArgumentException("Mỗi câu hỏi nghe phải có ít nhất 2 đáp án.");
            }
        }
        if (!hasValidQuestion) {
            throw new IllegalArgumentException("Bài Nghe hiểu phải có ít nhất 1 câu hỏi.");
        }
    }

    /**
     * Lấy giá trị đầu tiên của tham số, đã cắt khoảng trắng.
     */
    private String first(MultiValueMap<String, String> params, String key) { return value(params.getFirst(key)); }
    /**
     * Cắt khoảng trắng, null thì trả về chuỗi rỗng.
     */
    private String value(String value) { return value == null ? "" : value.trim(); }
    /**
     * Đổi chuỗi sang số nguyên, rỗng hoặc sai định dạng thì trả về null.
     */
    private Integer integer(String value) { try { return value.isBlank() ? null : Integer.valueOf(value); } catch (NumberFormatException e) { return null; } }
    /**
     * Lấy giá trị dạng chuỗi của một khóa trong map, không có thì trả về chuỗi rỗng.
     */
    private String string(Map<?, ?> row, String key) {
        if (row == null) return "";
        Object val = row.get(key);
        return val == null ? "" : value(String.valueOf(val));
    }

    /**
     * Không cho trùng nội dung trong khóa học: chữ Kanji hoặc mẫu ngữ pháp đã có ở bài khác cùng kỹ năng thì báo lỗi.
     */
    public void validateUniqueContent(long courseId, Long excludeLessonId, SkillTypeEnum skill, MultiValueMap<String, String> params) {
        if (skill != SkillTypeEnum.KANJI && skill != SkillTypeEnum.GRAMMAR) {
            return;
        }
        List<Map<String, Object>> existingLessons = detailRepository.findExistingSkillContents(courseId, skill.getValue(), excludeLessonId);
        if (existingLessons.isEmpty()) {
            return;
        }

        if (skill == SkillTypeEnum.KANJI) {
            String targetChar = first(params, "character").trim();
            if (!targetChar.isBlank()) {
                for (Map<String, Object> existing : existingLessons) {
                    String existingChar = extractKanjiCharacter(existing);
                    if (!existingChar.isBlank() && targetChar.equals(existingChar)) {
                        String title = (String) existing.get("title");
                        String titleDisplay = (title != null && !title.isBlank()) ? " “" + title.trim() + "”" : "";
                        throw new IllegalArgumentException("Chữ Hán “" + targetChar + "” đã tồn tại trong bài học" + titleDisplay + " của khóa học này. Vui lòng không tạo bài học trùng nội dung.");
                    }
                }
            }
        } else if (skill == SkillTypeEnum.GRAMMAR) {
            String targetPattern = first(params, "pattern").trim();
            if (!targetPattern.isBlank()) {
                String normalizedTarget = normalizeGrammarPattern(targetPattern);
                for (Map<String, Object> existing : existingLessons) {
                    String existingPattern = extractGrammarPattern(existing);
                    if (!existingPattern.isBlank() && normalizedTarget.equals(normalizeGrammarPattern(existingPattern))) {
                        String title = (String) existing.get("title");
                        String titleDisplay = (title != null && !title.isBlank()) ? " “" + title.trim() + "”" : "";
                        throw new IllegalArgumentException("Mẫu ngữ pháp “" + targetPattern + "” đã tồn tại trong bài học" + titleDisplay + " của khóa học này. Vui lòng không tạo bài học trùng nội dung.");
                    }
                }
            }
        }
    }

    /**
     * Lấy chữ Kanji của một bài đã có: ưu tiên payload, nếu không có thì tìm trong nội dung bài học.
     */
    private String extractKanjiCharacter(Map<String, Object> existing) {
        String payloadJson = (String) existing.get("payload");
        if (payloadJson != null && !payloadJson.isBlank()) {
            try {
                Map<String, Object> map = objectMapper.readValue(payloadJson, MAP_TYPE);
                String ch = string(map, "character").trim();
                if (!ch.isBlank()) return ch;
            } catch (Exception ignored) {}
        }
        String content = (String) existing.get("content");
        if (content != null && content.startsWith("# ")) {
            String firstLine = content.lines().findFirst().orElse("");
            String sub = firstLine.substring(2).trim();
            int cut = sub.indexOf('(');
            int colon = sub.indexOf(':');
            int sp = sub.indexOf(' ');
            if (cut <= 0 || (colon > 0 && colon < cut)) cut = colon;
            if (cut <= 0 || (sp > 0 && sp < cut)) cut = sp;
            String ch = (cut > 0 ? sub.substring(0, cut) : sub).trim();
            if (!ch.isBlank()) return ch;
        }
        String title = (String) existing.get("title");
        if (title != null && !title.isBlank()) {
            String t = title.trim();
            if (t.startsWith("Hán tự:")) {
                String sub = t.substring(7).trim();
                int cut = sub.indexOf('(');
                int dash = sub.indexOf('-');
                if (cut <= 0 || (dash > 0 && dash < cut)) cut = dash;
                String ch = (cut > 0 ? sub.substring(0, cut) : sub).trim();
                if (!ch.isBlank()) return ch;
            } else {
                return t.length() <= 2 ? t : t.substring(0, 1);
            }
        }
        return "";
    }

    /**
     * Lấy mẫu ngữ pháp của một bài đã có: ưu tiên payload, nếu không có thì tìm trong nội dung bài học.
     */
    private String extractGrammarPattern(Map<String, Object> existing) {
        String payloadJson = (String) existing.get("payload");
        if (payloadJson != null && !payloadJson.isBlank()) {
            try {
                Map<String, Object> map = objectMapper.readValue(payloadJson, MAP_TYPE);
                String pat = string(map, "pattern").trim();
                if (!pat.isBlank()) return pat;
            } catch (Exception ignored) {}
        }
        String content = (String) existing.get("content");
        if (content != null && content.startsWith("# ")) {
            String firstLine = content.lines().findFirst().orElse("");
            String sub = firstLine.substring(2).trim();
            int colon = sub.indexOf(':');
            String pat = (colon > 0 ? sub.substring(0, colon) : sub).trim();
            if (!pat.isBlank()) return pat;
        }
        String title = (String) existing.get("title");
        if (title != null && !title.isBlank()) {
            String t = title.trim();
            if (t.startsWith("Ngữ pháp:")) {
                String sub = t.substring(9).trim();
                int colon = sub.indexOf(':');
                int paren = sub.indexOf('(');
                int dash = sub.indexOf('-');
                int cut = colon > 0 ? colon : (paren > 0 ? paren : dash);
                String pat = (cut > 0 ? sub.substring(0, cut) : sub).trim();
                if (!pat.isBlank()) return pat;
            } else {
                return t;
            }
        }
        return "";
    }

    /**
     * Chuẩn hóa mẫu ngữ pháp để so sánh trùng: thống nhất dấu 〜, bỏ khoảng trắng, chữ thường.
     */
    private String normalizeGrammarPattern(String pattern) {
        if (pattern == null) return "";
        return pattern.trim()
                .replace("〜", "~")
                .replace("～", "~")
                .replaceAll("\\s+", "")
                .toLowerCase(java.util.Locale.ROOT);
    }
}
