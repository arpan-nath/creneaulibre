package com.creneaulibre.backend.dto;

import java.util.List;

/** @param slots the created slots, in the order of the file */
public record ImportIcsResponse(int importedCount, int skippedDuplicates, int skippedPast, List<SlotDto> slots) {
}
