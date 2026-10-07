package com.uitmerch.backend.event.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class EventMerchId implements Serializable {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    private UUID eventId;
    private UUID merchId;
}
