package io.github.hoangduoc0603.commercehub.inventory.adapter.out.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.application.port.out.OrderInventoryStateRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrderInventoryStateRepository implements OrderInventoryStateRepository {

    private final JdbcClient jdbc;

    JdbcOrderInventoryStateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lockOrder(UUID workspaceId, UUID orderId) {
        // Khóa tư vấn 64 bit theo (Workspace, Order). Hai Order khác nhau trùng hash chỉ phải chờ nhau thêm, không sai.
        // Không dùng FOR UPDATE trên order_inventory_state: dòng có thể chưa có, và luồng khai báo khóa dòng đó SAU
        // stock_item; khóa nó TRƯỚC stock_item ở đây sẽ ngược thứ tự và sinh deadlock. Không ai khác lấy khóa tư vấn này.
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param("order:" + workspaceId + ":" + orderId)
                .query((rs, row) -> 1)
                .single();
    }

    @Override
    public long appliedVersion(UUID workspaceId, UUID orderId) {
        return jdbc.sql("select order_version from order_inventory_state where workspace_id = ? and order_id = ?")
                .param(workspaceId)
                .param(orderId)
                .query(Long.class)
                .optional()
                .orElse(0L);
    }

    @Override
    public void saveApplied(UUID workspaceId, UUID orderId, long orderVersion, boolean becameShort) {
        jdbc.sql("""
                        insert into order_inventory_state (workspace_id, order_id, order_version, short_order)
                        values (?, ?, ?, ?)
                        on conflict (workspace_id, order_id) do update
                            set order_version = excluded.order_version,
                                short_order = order_inventory_state.short_order or excluded.short_order""")
                .param(workspaceId)
                .param(orderId)
                .param(orderVersion)
                .param(becameShort)
                .update();
    }

    @Override
    public void markShortHolding(UUID workspaceId, UUID masterSkuId) {
        // Khóa theo order_id tăng dần rồi mới sửa: nhiều luồng cùng sửa một nhóm Order thì cùng một thứ tự.
        List<UUID> orders = jdbc.sql("""
                        select s.order_id
                        from order_inventory_state s
                        where s.workspace_id = ?
                          and exists (select 1 from reservation r
                                      where r.workspace_id = s.workspace_id and r.order_id = s.order_id
                                        and r.status = 'Open' and r.master_sku_id = ?)
                        order by s.order_id
                        for update of s""")
                .param(workspaceId)
                .param(masterSkuId)
                .query(UUID.class)
                .list();
        if (orders.isEmpty()) {
            return;
        }
        jdbc.sql("update order_inventory_state set short_order = true where workspace_id = ? and order_id = any(?)")
                .param(workspaceId)
                .param(orders.toArray(UUID[]::new))
                .update();
    }

    @Override
    public void clearShortIfCovered(UUID workspaceId, Collection<UUID> masterSkuIds, @Nullable UUID alsoOrderId) {
        // 1. Tìm ứng viên: Order đang có cờ, liên quan tới các SKU vừa đổi.
        List<UUID> candidates = jdbc.sql("""
                        select s.order_id
                        from order_inventory_state s
                        where s.workspace_id = ? and s.short_order
                          and (s.order_id = ?
                               or exists (select 1 from reservation r
                                          where r.workspace_id = s.workspace_id and r.order_id = s.order_id
                                            and r.status = 'Open' and r.master_sku_id = any(?)))""")
                .param(workspaceId)
                .param(alsoOrderId)
                .param(masterSkuIds.toArray(UUID[]::new))
                .query(UUID.class)
                .list();
        if (candidates.isEmpty()) {
            return;
        }
        UUID[] orders = candidates.toArray(UUID[]::new);

        // 2. Khóa các Order đó, theo order_id tăng dần. Đây là chỗ chặn write skew: hai người cùng nhập bù hai SKU khác
        //    nhau của một Order phải lần lượt đi qua khóa này.
        jdbc.sql("""
                        select order_id from order_inventory_state
                        where workspace_id = ? and order_id = any(?)
                        order by order_id
                        for update""")
                .param(workspaceId)
                .param(orders)
                .query(UUID.class)
                .list();

        // 3. Xét lại trong một câu lệnh MỚI. Ở READ COMMITTED mỗi câu lệnh lấy snapshot mới, nên người đi sau (vừa chờ
        //    xong ở bước 2) thấy số dư người đi trước vừa commit. Bỏ bước 2, chỉ chạy câu UPDATE này, thì sai: UPDATE chỉ
        //    khóa dòng nó thực sự sửa. Mỗi người thấy SKU của người kia còn âm, không sửa, không khóa, không chờ ai, và
        //    cờ nằm lại mãi (write skew).
        jdbc.sql("""
                        update order_inventory_state s set short_order = false
                        where s.workspace_id = ? and s.order_id = any(?) and s.short_order
                          and not exists (select 1
                                          from reservation r
                                          join stock_item i using (workspace_id, master_sku_id, warehouse_id)
                                          where r.workspace_id = s.workspace_id and r.order_id = s.order_id
                                            and r.status = 'Open' and i.declared and i.on_hand < i.reserved)""")
                .param(workspaceId)
                .param(orders)
                .update();
    }
}
