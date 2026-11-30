package com.uitmerch.backend.common.constant;

public final class AppConstants {

    private AppConstants() {}

    /** Keys for servlet request attributes set by {@code JwtAuthenticationFilter}. */
    public static final class RequestAttr {
        public static final String USER_ID         = "userId";
        public static final String EMAIL           = "email";
        public static final String ROLE            = "role";
        public static final String SESSION_ID      = "sessionId";
        public static final String AUTH_VERSION    = "authVersion";
        public static final String ACCESS_EXPIRES_AT = "accessExpiresAt";

        private RequestAttr() {}
    }

    /** HTTP authentication header constants. */
    public static final class Http {
        public static final String AUTHORIZATION_HEADER = "Authorization";
        public static final String BEARER_PREFIX        = "Bearer ";

        private Http() {}
    }
}
