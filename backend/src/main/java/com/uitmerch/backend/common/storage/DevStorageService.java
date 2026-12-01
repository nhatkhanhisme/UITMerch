package com.uitmerch.backend.common.storage;

import com.uitmerch.backend.common.exception.StorageException;
import com.uitmerch.backend.common.upload.FileUploadResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@Service
@Profile("local | docker | test")
public class DevStorageService implements StorageService {

    @Override
    public FileUploadResponse uploadFile(MultipartFile file, String bucket) {
        return uploadFile(file, bucket, "dev");
    }

    @Override
    public FileUploadResponse uploadFile(MultipartFile file, String bucket, String folderPath) {
        if (file == null || file.isEmpty()) {
            throw new StorageException("File is empty or null");
        }

        String originalFileName = file.getOriginalFilename() != null
                ? file.getOriginalFilename()
                : UUID.randomUUID().toString();
        String safeFileName = UUID.randomUUID() + getExtension(originalFileName);
        String fileUrl = "/dev-storage/" + bucket + "/" + folderPath + "/" + safeFileName;

        return new FileUploadResponse(originalFileName, fileUrl, file.getSize(), file.getContentType());
    }

    @Override
    public void deleteFile(String bucket, String filePath) {
        // no-op in dev
    }

    private String getExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(dot) : "";
    }
}
