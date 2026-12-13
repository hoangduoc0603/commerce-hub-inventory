package io.github.hoangduoc0603.commercehub.inventory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.simple.JdbcClient;

// Đọc kết quả trực tiếp trong PostgreSQL bằng superuser (bỏ qua RLS). Chỉ cho test.
final class InventoryDb {

    private final JdbcClient jdbc;

    InventoryDb(String url, String user, String password) {
        // Pool nhỏ: StockPropertyTests đọc vài chục câu mỗi bước, mở kết nối mới mỗi câu thì chậm gấp nhiều lần.
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(user);
        dataSource.setPassword(password);
        dataSource.setMaximumPoolSize(4);
        this.jdbc = JdbcClient.create(dataSource);
    }

    record StockRow(int onHand, int reserved, boolean declared) {
        int available() {
            return onHand - reserved;
        }
    }

    record ReservationRow(UUID orderLineId, UUID masterSkuId, int quantity, String status) {
    }

    record LedgerRow(String type, int onHandDelta, int reservedDelta, UUID orderId, UUID actorId,
                     boolean causedOversell) {
    }

    record OrderStateRow(long orderVersion, boolean shortOrder) {
    }

    Optional<StockRow> stock(UUID masterSkuId) {
        return jdbc.sql("select on_hand, reserved, declared from stock_item where master_sku_id = ?")
                .param(masterSkuId)
                .query(StockRow.class)
                .optional();
    }

    List<ReservationRow> openReservations(UUID orderId) {
        return reservations(orderId).stream().filter(r -> r.status().equals("Open")).toList();
    }

    List<ReservationRow> reservations(UUID orderId) {
        return jdbc.sql("""
                        select order_line_id, master_sku_id, quantity, status
                        from reservation where order_id = ? order by created_at, id""")
                .param(orderId)
                .query(ReservationRow.class)
                .list();
    }

    // Theo thứ tự ghi.
    List<LedgerRow> ledger(UUID masterSkuId) {
        return jdbc.sql("""
                        select type, on_hand_delta, reserved_delta, order_id, actor_id, caused_oversell
                        from ledger_entry where master_sku_id = ? order by id""")
                .param(masterSkuId)
                .query(LedgerRow.class)
                .list();
    }

    Optional<OrderStateRow> orderState(UUID orderId) {
        return jdbc.sql("select order_version, short_order from order_inventory_state where order_id = ?")
                .param(orderId)
                .query(OrderStateRow.class)
                .optional();
    }

    boolean isShort(UUID orderId) {
        return orderState(orderId).map(OrderStateRow::shortOrder).orElse(false);
    }

    // Chỉ số Oversell (N5) của một SKU.
    long oversells(UUID masterSkuId) {
        return ledger(masterSkuId).stream().filter(LedgerRow::causedOversell).count();
    }

    long shortOrders(UUID workspaceId) {
        return jdbc.sql("select count(*) from order_inventory_state where workspace_id = ? and short_order")
                .param(workspaceId)
                .query(Long.class)
                .single();
    }

    // Số StockItem có số dư khác tổng bút toán, hoặc khác tổng Reservation đang mở (BR-29). Một câu SQL, nên là một
    // snapshot. Viết độc lập với StockAudit để test không dựa vào chính thứ đang được kiểm.
    long mismatches(UUID workspaceId) {
        return jdbc.sql("""
                        select count(*)
                        from stock_item s
                        where s.workspace_id = ?
                          and (s.on_hand <> (select coalesce(sum(l.on_hand_delta), 0) from ledger_entry l
                                             where l.master_sku_id = s.master_sku_id)
                            or s.reserved <> (select coalesce(sum(l.reserved_delta), 0) from ledger_entry l
                                              where l.master_sku_id = s.master_sku_id)
                            or s.reserved <> (select coalesce(sum(r.quantity), 0) from reservation r
                                              where r.master_sku_id = s.master_sku_id and r.status = 'Open'))""")
                .param(workspaceId)
                .query(Long.class)
                .single();
    }

    // Làm hỏng dữ liệu, như một người sửa tay trong psql.
    void tamperOnHand(UUID masterSkuId, int delta) {
        jdbc.sql("update stock_item set on_hand = on_hand + ? where master_sku_id = ?")
                .param(delta).param(masterSkuId).update();
    }

    void tamperReservation(UUID orderId, int delta) {
        jdbc.sql("update reservation set quantity = quantity + ? where order_id = ? and status = 'Open'")
                .param(delta).param(orderId).update();
    }
}
