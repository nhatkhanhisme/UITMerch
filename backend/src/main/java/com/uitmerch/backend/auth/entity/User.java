package com.uitmerch.backend.auth.entity;

import com.uitmerch.backend.common.entity.AuditableEntity;
import com.uitmerch.backend.common.enums.UserRole;
import jakarta.persistence.*;
import lombok.*;
import lombok.Builder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User extends AuditableEntity {

    @Column(unique = true, nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    private String phone;

    private String address;

    @Column(name = "avatar_url")
    private String avatarUrl;

    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserRole role;

    @Builder.Default
    @Column(name = "is_verified", nullable = false)
    private boolean isVerified = false;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private boolean isActive = true;

    /** Identifies the registration that owns the pending OTP; null once verified and for pre-P3 accounts. */
    @Column(name = "registration_id")
    private java.util.UUID registrationId;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    @Version
    @Column(name = "record_version", nullable = false)
    private long recordVersion;
}
