package io.github.hoangduoc0603.commercehub.inventory.domain;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

// Một bút toán (BR-28). actorId null: hệ thống.
public record LedgerEntry(UUID workspaceId, UUID masterSkuId, UUID warehouseId, LedgerEntryType type,
                          int onHandDelta, int reservedDelta,
                          @Nullable UUID orderId, @Nullable UUID orderLineId,
                          @Nullable StockReason reason, @Nullable UUID actorId,
                          boolean causedOversell) {
}
