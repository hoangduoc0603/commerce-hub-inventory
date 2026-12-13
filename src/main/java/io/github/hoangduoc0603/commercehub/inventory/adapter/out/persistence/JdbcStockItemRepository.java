package io.github.hoangduoc0603.commercehub.inventory.adapter.out.persistence;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.application.port.out.StockItemRepository;
import io.github.hoangduoc0603.commercehub.inventory.domain.StockItem;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcStockItemRepository implements StockItemRepository {

    private final JdbcClient jdbc;

    JdbcStockItemRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, StockItem> lockAll(UUID workspaceId, UUID warehouseId, Collection<UUID> masterSkuIds) {
        Map<UUID, StockItem> items = new LinkedHashMap<>();
        if (masterSkuIds.isEmpty()) {
            return items;
        }
        UUID[] skus = masterSkuIds.toArray(UUID[]::new);

        // 1. FOR UPDATE chỉ khóa được dòng đã có. SKU mới gặp lần đầu (BR-18) thì tạo dòng trước. Hai transaction cùng
        //    chèn một khóa chính thì bên sau chờ bên trước commit rồi bỏ qua (DO NOTHING). Chèn theo thứ tự khóa để hai
        //    lần chèn nhiều SKU không chờ vòng nhau.
        jdbc.sql("""
                        insert into stock_item (workspace_id, master_sku_id, warehouse_id)
                        select ?, sku, ? from unnest(?::uuid[]) as sku
                        order by sku
                        on conflict do nothing""")
                .param(workspaceId)
                .param(warehouseId)
                .param(skus)
                .update();

        // 2. Khóa mọi dòng trong một câu, theo thứ tự PostgreSQL sắp UUID (không theo UUID.compareTo của Java, vốn so
        //    có dấu). Câu này chờ nếu dòng đang bị khóa, rồi đọc bản MỚI NHẤT đã commit (READ COMMITTED), nên số dư đọc
        //    ở đây là số để ghi, không bao giờ cũ.
        jdbc.sql("""
                        select master_sku_id, on_hand, reserved, declared
                        from stock_item
                        where workspace_id = ? and warehouse_id = ? and master_sku_id = any(?)
                        order by master_sku_id
                        for update""")
                .param(workspaceId)
                .param(warehouseId)
                .param(skus)
                .query((rs, row) -> new StockItem(workspaceId, rs.getObject("master_sku_id", UUID.class), warehouseId,
                        rs.getInt("on_hand"), rs.getInt("reserved"), rs.getBoolean("declared")))
                .list()
                .forEach(item -> items.put(item.masterSkuId(), item));
        return items;
    }

    @Override
    public void save(StockItem item) {
        jdbc.sql("""
                        update stock_item set on_hand = ?, reserved = ?, declared = ?
                        where workspace_id = ? and master_sku_id = ? and warehouse_id = ?""")
                .param(item.onHand())
                .param(item.reserved())
                .param(item.declared())
                .param(item.workspaceId())
                .param(item.masterSkuId())
                .param(item.warehouseId())
                .update();
    }
}
