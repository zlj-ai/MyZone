package com.myzone.dto;

import java.util.List;

public record UploadInitResponse(
        String uploadId,
        long chunkSize,
        int totalChunks,
        List<Integer> uploadedIndexes) {
}
