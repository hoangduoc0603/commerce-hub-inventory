package io.github.hoangduoc0603.commercehub.inventory.domain;

import java.util.UUID;

// Một Reservation đang mở của một dòng đơn.
public record Reservation(UUID id, UUID workspaceId, UUID orderId, UUID orderLineId,
                          UUID masterSkuId, UUID warehouseId, int quantity) {
}
