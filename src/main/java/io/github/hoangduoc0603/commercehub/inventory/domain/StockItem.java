package io.github.hoangduoc0603.commercehub.inventory.domain;

import java.util.UUID;

// Số dư của một (Master SKU, Warehouse) trong lúc transaction đang giữ khóa dòng của nó (BR-17).
// Chỉ đổi qua hai method dưới để mỗi thay đổi số dư đi kèm đúng một bút toán ở nơi gọi.
public final class StockItem {

    private final UUID workspaceId;
    private final UUID masterSkuId;
    private final UUID warehouseId;
    private int onHand;
    private int reserved;
    private boolean declared;

    public StockItem(UUID workspaceId, UUID masterSkuId, UUID warehouseId, int onHand, int reserved,
                     boolean declared) {
        this.workspaceId = workspaceId;
        this.masterSkuId = masterSkuId;
        this.warehouseId = warehouseId;
        this.onHand = onHand;
        this.reserved = reserved;
        this.declared = declared;
    }

    // Giữ thêm (delta > 0) hoặc nhả (delta < 0). Trả true khi lần giữ này gây Oversell: SKU đã khai báo và Available
    // sau khi giữ âm, kể cả khi đã âm từ trước (BR-19). Nhả không bao giờ gây Oversell.
    public boolean changeReserved(int delta) {
        reserved += delta;
        return delta > 0 && isShort();
    }

    // "Đặt số tồn" hoặc "Điều chỉnh" (F4.1b). Trả true nếu đây là lần khai báo đầu tiên (BR-21).
    public boolean changeOnHand(int delta) {
        boolean first = !declared;
        onHand += delta;
        declared = true;
        return first;
    }

    // SKU đã khai báo đang thiếu hàng. SKU chưa khai báo không bao giờ thiếu (BR-21).
    public boolean isShort() {
        return declared && available() < 0;
    }

    public int available() {
        return onHand - reserved;
    }

    public UUID workspaceId() {
        return workspaceId;
    }

    public UUID masterSkuId() {
        return masterSkuId;
    }

    public UUID warehouseId() {
        return warehouseId;
    }

    public int onHand() {
        return onHand;
    }

    public int reserved() {
        return reserved;
    }

    public boolean declared() {
        return declared;
    }
}
