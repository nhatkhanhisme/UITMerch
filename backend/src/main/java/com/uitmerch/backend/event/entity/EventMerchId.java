package com.uitmerch.backend.event.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;
import java.io.Serial;

@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class EventMerchId implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private UUID eventId;
    private UUID merchId;
}
