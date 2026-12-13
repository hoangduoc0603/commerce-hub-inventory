package io.github.hoangduoc0603.commercehub.inventory.application.port.out;

import java.util.Collection;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

// Bản nhu cầu đã áp của từng Order (BR-20) và cờ Short order (BR-19).
public interface OrderInventoryStateRepository {

    // Xếp hàng các transaction của CÙNG một Order, kể cả Order chưa có dòng nào (FOR UPDATE không khóa được dòng chưa
    // tồn tại). Khóa tư vấn theo transaction, tự nhả khi commit hoặc rollback, nên chạy được qua PgBouncer transaction.
    void lockOrder(UUID workspaceId, UUID orderId);

    // orderVersion đã áp gần nhất; 0 nếu Order chưa từng tới.
    long appliedVersion(UUID workspaceId, UUID orderId);

    // Ghi version vừa áp. becameShort true thì bật cờ; false thì giữ nguyên cờ cũ (gỡ cờ là việc của clearShortIfCovered).
    void saveApplied(UUID workspaceId, UUID orderId, long orderVersion, boolean becameShort);

    // Bật cờ cho mọi Order đang có Reservation mở trên SKU này (BR-19, khai báo lần đầu mà Available âm).
    void markShortHolding(UUID workspaceId, UUID masterSkuId);

    // Gỡ cờ cho các Order đang có cờ mà không còn SKU đã khai báo nào bị âm. Xét các Order có Reservation mở trên một
    // trong masterSkuIds, thêm alsoOrderId nếu khác null. Phải gọi SAU khi đã ghi số dư.
    void clearShortIfCovered(UUID workspaceId, Collection<UUID> masterSkuIds, @Nullable UUID alsoOrderId);
}
