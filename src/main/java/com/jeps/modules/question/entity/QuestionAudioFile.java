package com.jeps.modules.question.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "question_audio_files")
public class QuestionAudioFile {

    @Id
    @Column(length = 36)
    private String id;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @JdbcTypeCode(SqlTypes.VARBINARY)
    @Column(name = "audio_data", nullable = false, columnDefinition = "bytea")
    private byte[] audioData;

    protected QuestionAudioFile() {}

    public QuestionAudioFile(String id, String contentType, byte[] audioData) {
        this.id = id;
        this.contentType = contentType;
        this.audioData = audioData;
    }

    public String getId() { return id; }
    public String getContentType() { return contentType; }
    public byte[] getAudioData() { return audioData; }
}
