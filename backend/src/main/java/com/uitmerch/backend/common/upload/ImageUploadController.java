package com.uitmerch.backend.common.upload;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.storage.StorageService;
import com.uitmerch.backend.common.service.RateLimiterService;
import com.uitmerch.backend.common.exception.*;
import com.uitmerch.backend.common.upload.FileUploadResponse;
import com.uitmerch.backend.organization.access.OrgAccess;
import com.uitmerch.backend.organization.access.OrganizationPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.time.Duration;
import java.util.*;

@RestController @RequestMapping("/api/v1/uploads") @RequiredArgsConstructor
public class ImageUploadController {
    private final StorageService storage;
    private final OrgAccess access;
    private final RateLimiterService rates;
    private final OrganizationUploadLedger ledger;
    @Value("${app.storage.avatar-bucket:avatars}") private String avatarBucket;
    @Value("${app.storage.organization-bucket:org-assets}") private String orgBucket;
    @PostMapping("/avatar") @PreAuthorize("isAuthenticated()")
    public BaseResponse<FileUploadResponse> avatar(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String actor,@RequestParam MultipartFile file) {
        limit(actor);
        return BaseResponse.success("Image uploaded.",storage.uploadFile(new SafeImageFile(ImageUploadPolicy.validate(file)),avatarBucket,UUID.fromString(actor).toString()));
    }
    @PostMapping("/organizations/{id}/{kind}") @PreAuthorize("isAuthenticated()")
    public BaseResponse<FileUploadResponse> organization(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String actor,@PathVariable UUID id,@PathVariable String kind,@RequestParam MultipartFile file) {
        if(!Set.of("logo","cover","merch","events").contains(kind)) throw new ValidationException("Invalid image purpose.");
        // Profile images need ORG_SETTINGS; catalog images (merch, events) need CATALOG_WRITE.
        access.require(UUID.fromString(actor),id,Set.of("logo","cover").contains(kind)?OrganizationPermission.ORG_SETTINGS:OrganizationPermission.CATALOG_WRITE);
        limit(actor);
        SafeImageFile safe=new SafeImageFile(ImageUploadPolicy.validate(file));
        // An organization that is not ACTIVE has a quota (OrganizationUploadLedger): reserve before the storage call, confirm after it.
        UUID slot=ledger.reserve(id,UUID.fromString(actor),kind,safe.getSize());
        FileUploadResponse uploaded;
        try { uploaded=storage.uploadFile(safe,orgBucket,"organizations/"+id+"/"+kind); }
        catch(RuntimeException failure) { ledger.release(slot); throw failure; }
        ledger.confirm(slot,uploaded.fileUrl());
        return BaseResponse.success("Image uploaded.",uploaded);
    }
    private void limit(String actor) {
        if(!rates.isAllowed("upload:"+actor,20,Duration.ofHours(1))) throw new RateLimitException("Too many uploads. Try again later.",3600);
    }
}
