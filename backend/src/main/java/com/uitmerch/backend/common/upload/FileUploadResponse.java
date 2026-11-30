package com.uitmerch.backend.common.upload;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Response DTO for successful file upload to Supabase Storage.
 * NFR03: Supabase Storage used for images; Base64/BLOB persistence in DB is strictly prohibited.
 */
@Schema(description = "File upload response containing public URL")
public record FileUploadResponse(
    @JsonProperty("fileName")
    @Schema(description = "Original file name", example = "hoodie.jpg")
    String fileName,

    @JsonProperty("fileUrl")
    @Schema(description = "Public URL to access the uploaded file", example = "https://storage.supabase.co/...")
    String fileUrl,

    @JsonProperty("fileSize")
    @Schema(description = "File size in bytes", example = "1048576")
    Long fileSize,

    @JsonProperty("mimeType")
    @Schema(description = "MIME type of the uploaded file", example = "image/jpeg")
    String mimeType
) {}
