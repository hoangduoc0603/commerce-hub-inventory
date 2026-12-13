package io.github.hoangduoc0603.commercehub.inventory.application.port.out;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.domain.StockItem;

// Số dư. Mọi đọc để ghi đều đi qua lockAll, không có "đọc thường rồi ghi".
public interface StockItemRepository {

    // Tạo dòng còn thiếu (On hand 0, chưa khai báo) rồi khóa FOR UPDATE mọi dòng bằng một câu SELECT, theo
    // master_sku_id tăng dần (ADR-0007). Mọi luồng khóa cùng một thứ tự nên không có vòng chờ, tức không deadlock.
    Map<UUID, StockItem> lockAll(UUID workspaceId, UUID warehouseId, Collection<UUID> masterSkuIds);

    // Ghi lại số dư của một dòng đang giữ khóa.
    void save(StockItem item);
}
