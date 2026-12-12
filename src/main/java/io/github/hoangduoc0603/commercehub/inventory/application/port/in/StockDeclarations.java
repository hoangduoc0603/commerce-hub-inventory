package io.github.hoangduoc0603.commercehub.inventory.application.port.in;

import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.domain.StockReason;

// Cổng vào của REST khai báo tồn (F4.1b; REST và Idempotency-Key làm khi kết case). Nơi gọi đã gắn Workspace.
public interface StockDeclarations {

    // "Đặt số tồn". expectedOnHand là số người dùng thấy lúc mở form (0 nếu SKU chưa có StockItem). Không khớp On hand
    // hiện tại thì ném StaleOnHandException và không đổi gì.
    void setOnHand(UUID masterSkuId, int expectedOnHand, int onHand, StockReason reason, UUID actorId);

    // "Điều chỉnh": cộng hoặc trừ một lượng.
    void adjust(UUID masterSkuId, int delta, StockReason reason, UUID actorId);
}
