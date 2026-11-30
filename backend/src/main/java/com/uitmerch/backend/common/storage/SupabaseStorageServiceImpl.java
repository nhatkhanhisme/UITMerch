package com.uitmerch.backend.common.storage;

import com.uitmerch.backend.common.exception.StorageException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.upload.FileUploadResponse;
import com.uitmerch.backend.common.upload.ImageUploadPolicy;
import com.uitmerch.backend.common.upload.SafeImageFile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

import java.io.IOException;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Implementation of StorageService for Supabase Storage uploads.
 * 
 * Features:
 * - Upload MultipartFile to Supabase Storage
 * - Generate unique file names (UUID-based)
 * - Return public URLs for uploaded files
 * - Handle file deletion
 * 
 * NFR03: Supabase Storage used for images; Base64/BLOB persistence in DB is strictly prohibited.
 * 
 * USAGE:
 * storageService.uploadFile(file, "merch-images")
 * → Returns public URL like: https://storage.supabase.co/...
 * 
 * NO BLOB STORAGE IN DATABASE:
 * Database stores only the fileUrl returned here, not the file content.
 */
@Slf4j
@Service
@Profile("!(local | docker | test)")
public class SupabaseStorageServiceImpl implements StorageService {

    @Value("${app.storage.public-url:https://your-project.supabase.co/storage/v1/object/public}")
    private String publicUrlBase;
    
    private final S3Client s3Client;
    
    public SupabaseStorageServiceImpl(S3Client s3Client) {
        this.s3Client = s3Client;
    }
    
    @Override
    public FileUploadResponse uploadFile(MultipartFile file, String bucket) {
        return uploadFile(file, bucket, LocalDate.now().toString());
    }
    
    @Override
    public FileUploadResponse uploadFile(MultipartFile file, String bucket, String folderPath) {
        // Validate file
        file = validateFile(file);
        validatePath(bucket,folderPath);
        
        // Generate unique file name
        String originalFileName = file.getOriginalFilename();
        String uniqueFileName = generateUniqueFileName(originalFileName);
        String filePath = folderPath + "/" + uniqueFileName;
        
        try {
            // Upload to Supabase Storage
            uploadToS3(file, bucket, filePath);
            
            // Build public URL
            String publicUrl = buildPublicUrl(bucket, filePath);
            
            log.info("File uploaded successfully: {} to bucket: {} at path: {}",
                originalFileName, bucket, filePath);
            
            return new FileUploadResponse(originalFileName, publicUrl, file.getSize(), file.getContentType());
                
        } catch (IOException e) {
            log.error("Failed to upload file: {}", originalFileName, e);
            throw new StorageException("Failed to upload file: " + originalFileName, e);
        } catch (Exception e) {
            log.error("Unexpected error during file upload: {}", originalFileName, e);
            throw new StorageException("Unexpected error during file upload", e);
        }
    }
    
    @Async
    @Override
    public void deleteFile(String bucket, String filePath) {
        validatePath(bucket,filePath);
        try {
            DeleteObjectRequest deleteRequest = DeleteObjectRequest.builder()
                .bucket(bucket)
                .key(filePath)
                .build();
            
            s3Client.deleteObject(deleteRequest);
            log.info("File deleted successfully from bucket: {} at path: {}", bucket, filePath);
            
        } catch (Exception e) {
            log.error("Failed to delete file from bucket: {} at path: {}", bucket, filePath, e);
            throw new StorageException("Failed to delete file: " + filePath, e);
        }
    }
    
    /**
     * Upload file to S3 (Supabase Storage).
     */
    private void uploadToS3(MultipartFile file, String bucket, String filePath) throws IOException {
        PutObjectRequest putObjectRequest = PutObjectRequest.builder()
            .bucket(bucket)
            .key(filePath)
            .contentType(file.getContentType())
            .build();
        
        PutObjectResponse response = s3Client.putObject(
            putObjectRequest,
            RequestBody.fromInputStream(file.getInputStream(), file.getSize())
        );
        
        if (response == null) {
            throw new StorageException("Failed to upload file to S3: null response");
        }
    }
    
    /**
     * Validate file before upload.
     */
    private MultipartFile validateFile(MultipartFile file) {
        if (file instanceof SafeImageFile) return file;
        return new SafeImageFile(ImageUploadPolicy.validate(file));
    }

    private void validatePath(String bucket,String path) {
        if(bucket==null || !bucket.matches("[a-z0-9][a-z0-9-]{0,62}") || path==null || path.contains("..") || !path.matches("[A-Za-z0-9][A-Za-z0-9/_.-]{0,199}"))
            throw new ValidationException("Invalid storage path.");
    }

    /**
     * Generate unique file name using UUID to avoid conflicts.
     * Preserves original extension.
     */
    private String generateUniqueFileName(String originalFileName) {
        if (originalFileName == null || originalFileName.isEmpty()) {
            return UUID.randomUUID().toString();
        }
        
        // Extract extension
        int lastDotIndex = originalFileName.lastIndexOf('.');
        String extension = lastDotIndex > 0 ? originalFileName.substring(lastDotIndex) : "";
        
        // Generate UUID-based name with original extension
        return UUID.randomUUID().toString() + extension;
    }
    
    /**
     * Build public URL for the uploaded file.
     */
    private String buildPublicUrl(String bucket, String filePath) {
        String base=publicUrlBase.replaceAll("/+$", "");
        if(!base.endsWith("/storage/v1/object/public")) base += "/storage/v1/object/public";
        return base + "/" + bucket + "/" + filePath;
    }
}
