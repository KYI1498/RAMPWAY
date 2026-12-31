package com.project.rampway.attachments.dto;

// 첨부파일의 공개 메타데이터이며 서버 저장 경로는 포함하지 않는다.
public record AttachmentItem(Long id, String originalName, long fileSize) {}
