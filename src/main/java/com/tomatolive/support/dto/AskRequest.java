package com.tomatolive.support.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record AskRequest(@NotBlank @Size(max = 500) String question, UUID orderId) {
}
