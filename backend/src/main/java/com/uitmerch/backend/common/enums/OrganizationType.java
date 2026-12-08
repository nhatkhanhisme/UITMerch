package com.uitmerch.backend.common.enums;

/**
 * What kind of organization this is (stored as text, so adding a value needs no migration). The Vietnamese labels
 * live in the frontend. OFFICIAL_STORE is handed out by an administrator only.
 */
public enum OrganizationType {
    CLUB,              // Câu lạc bộ
    UNIVERSITY_UNION,  // Đoàn/Hội trường
    FACULTY_UNION,     // Đoàn/Hội khoa
    VOLUNTEER_TEAM,    // Đội/Nhóm tình nguyện
    STUDENT_GROUP,     // Lớp/Nhóm sinh viên
    DEPARTMENT,        // Phòng/Ban/Khoa
    OFFICIAL_STORE,    // Cửa hàng chính thức (admin only)
    OTHER;             // Khác (default)

    /** A user may pick every type except OFFICIAL_STORE. */
    public boolean userAssignable() { return this != OFFICIAL_STORE; }
}
