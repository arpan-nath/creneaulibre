package com.creneaulibre.backend.dto;

import java.util.List;

/** @param size size applied to the page, once capped */
public record AuditLogPageResponse(
        List<AuditLogDto> items, int page, int size, long totalElements, int totalPages) {
}
