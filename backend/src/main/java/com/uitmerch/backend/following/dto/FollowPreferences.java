package com.uitmerch.backend.following.dto;

import lombok.Data;

@Data
public class FollowPreferences {
    private Boolean notifyMerch;
    private Boolean notifyEvents;
    private Boolean emailEnabled;
}
