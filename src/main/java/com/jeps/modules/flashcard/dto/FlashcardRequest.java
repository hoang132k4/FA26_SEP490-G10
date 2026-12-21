package com.jeps.modules.flashcard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FlashcardRequest {

    /** Các cột vocabulary, reading, custom_deck_name là varchar(255). */
    public static final int MAX_TEXT_LENGTH = 255;

    private Long flashcardId;

    private Long lessonId;
    @Size(max = MAX_TEXT_LENGTH, message = "Tên gói từ vựng không được vượt quá 255 ký tự")
    private String customDeckName;

    private String frontContent;
    private String backContent;

    @NotBlank(message = "Từ vựng / Chữ Hán không được để trống")
    @Size(max = MAX_TEXT_LENGTH, message = "Từ vựng / Chữ Hán không được vượt quá 255 ký tự")
    private String vocabulary;

    @Size(max = MAX_TEXT_LENGTH, message = "Cách đọc không được vượt quá 255 ký tự")
    private String reading;

    @NotBlank(message = "Ý nghĩa từ vựng không được để trống")
    private String meaning;

    private String exampleSentence;

    private String jlptLevel;

    private String reviewStatus;
}
