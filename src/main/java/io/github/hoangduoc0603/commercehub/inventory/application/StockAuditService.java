package io.github.hoangduoc0603.commercehub.inventory.application;

import java.util.List;

import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockAudit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Case 3. Kiểm bất biến BR-29: số dư = tổng sổ cái, reserved = tổng Reservation mở. Chỉ báo, không tự sửa (ADR-0007).
@Service
class StockAuditService implements StockAudit {

    private final JdbcClient jdbc;

    StockAuditService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // MỘT câu lệnh, nên cả ba nguồn được đọc từ cùng một snapshot: hoặc thấy trọn một transaction giữ tồn, hoặc không
    // thấy gì của nó. Tách làm ba câu ở READ COMMITTED thì giữa hai câu có thể có transaction commit, và kết quả lệch
    // dù dữ liệu đúng (báo động giả). Không khóa gì: đọc snapshot không cản luồng ghi.
    @Override
    @Transactional(readOnly = true)
    public List<Violation> findViolations() {
        return jdbc.sql("""
                        with ledger as (
                            select master_sku_id, warehouse_id,
                                   sum(on_hand_delta) as on_hand, sum(reserved_delta) as reserved
                            from ledger_entry
                            group by master_sku_id, warehouse_id),
                        open_reservation as (
                            select master_sku_id, warehouse_id, sum(quantity) as quantity
                            from reservation
                            where status = 'Open'
                            group by master_sku_id, warehouse_id)
                        select s.master_sku_id, s.warehouse_id, s.on_hand, s.reserved,
                               coalesce(l.on_hand, 0) as ledger_on_hand,
                               coalesce(l.reserved, 0) as ledger_reserved,
                               coalesce(r.quantity, 0) as open_reservations
                        from stock_item s
                        left join ledger l using (master_sku_id, warehouse_id)
                        left join open_reservation r using (master_sku_id, warehouse_id)
                        where s.on_hand <> coalesce(l.on_hand, 0)
                           or s.reserved <> coalesce(l.reserved, 0)
                           or s.reserved <> coalesce(r.quantity, 0)
                        order by s.master_sku_id""")
                .query(Violation.class)
                .list();
    }
}
