package io.github.hoangduoc0603.commercehub.inventory.application.port.in;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

// Event order → inventory (spec G1, "Danh mục event"). Mang trạng thái ĐÍCH của cả Order, không mang số chênh lệch.
// Dòng không còn trong lines nghĩa là Order không còn cần tồn cho dòng đó.
public record OrderStockDemandChanged(UUID workspaceId, UUID orderId, long orderVersion, List<Line> lines) {

    // masterSkuId null: dòng chưa ghép (Unmapped line). quantity = đặt − đã hủy; 0 khi Order Cancelled.
    // Hai dòng của một Order có thể cùng masterSkuId (hai Listing ghép với một Master SKU, BR-15).
    public record Line(UUID orderLineId, @Nullable UUID masterSkuId, int quantity) {
    }
}
